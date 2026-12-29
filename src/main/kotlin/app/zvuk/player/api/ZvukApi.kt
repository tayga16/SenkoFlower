package app.zvuk.player.api

import androidx.compose.ui.graphics.Color
import app.zvuk.player.model.ArtistPage
import app.zvuk.player.model.ArtistProfile
import app.zvuk.player.model.ArtistSummary
import app.zvuk.player.model.FavoritePage
import app.zvuk.player.model.ListeningItem
import app.zvuk.player.model.ListeningKind
import app.zvuk.player.model.LyricLine
import app.zvuk.player.model.SearchResults
import app.zvuk.player.model.Track
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.net.CookieManager
import java.net.CookiePolicy
import java.net.HttpCookie
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.time.Duration
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class ZvukApiError(message: String, cause: Throwable? = null) : Exception(message, cause)

internal class DeviceLimitExceeded : Exception(
    "Звук достиг лимита устройств для воспроизведения. Обратитесь в поддержку Звука.",
)

internal class UnconfirmedSession : Exception("Звук пока не подтвердил аккаунт. Завершите вход в браузере.")

class ZvukCaptchaRequired(message: String) : Exception(message)

data class ZvukStream(
    val url: String,
    val isPreview: Boolean,
    val quality: String,
)

data class LoginImportResult(
    val cookieCount: Int,
    val tokenPresent: Boolean,
)

data class SessionCookie(
    val name: String,
    val value: String,
    val domain: String? = null,
    val path: String = "/",
    val secure: Boolean = true,
    val httpOnly: Boolean = true,
)

data class BrowserSession(
    val token: String? = null,
    val cookies: List<SessionCookie> = emptyList(),
    val browserTokenOnly: Boolean = false,
)

class ZvukApi {
    private val cookieManager = CookieManager(null, CookiePolicy.ACCEPT_ORIGINAL_SERVER)
    private val http = clientFor(cookieManager)
    private var savedSession = SessionStore.load()
    private val operations: Map<String, String> by lazy(::loadOperations)
    private val deviceId by lazy { SessionStore.deviceId }
    private val appInstance = UUID.randomUUID().toString()
    private val streamCache = ConcurrentHashMap<String, CachedStream>()

    @Volatile
    private var authToken: String? = null

    @Volatile
    private var sessionReady = false

    @Volatile
    var accountSession: Boolean = false
        private set

    @Synchronized
    fun bootstrap() {
        refreshSession()
    }

    @Synchronized
    fun restoreSession(): Boolean {
        val stored = savedSession ?: return false
        return try {
            importBrowserSession(stored)
            true
        } catch (_: UnconfirmedSession) {
            savedSession = null
            runCatching { SessionStore.save(null) }
            false
        } catch (_: Exception) {
            false
        }
    }

    @Synchronized
    fun signOut() {
        SessionStore.save(null)
        savedSession = null
        cookieManager.cookieStore.removeAll()
        authToken = null
        accountSession = false
        sessionReady = false
        streamCache.clear()
    }

    fun searchTracks(query: String, limit: Int = 30): List<Track> =
        search(query, limit, includeArtists = false).tracks

    fun search(query: String, limit: Int = 30, includeArtists: Boolean = true): SearchResults {
        if (query.isBlank()) return SearchResults()
        val variables = JsonObject().apply {
            addProperty("query", query.trim())
            addProperty("limit", limit.coerceIn(1, 50))
            addProperty("tracks", true)
            addProperty("artists", includeArtists)
            addProperty("releases", false)
            addProperty("playlists", false)
            addProperty("books", false)
            addProperty("bookAuthors", false)
            addProperty("episodes", false)
            addProperty("podcasts", false)
        }
        val search = execute("getSearchAll", variables).obj("search")
        return SearchResults(
            tracks = tracks(search?.obj("tracks")?.array("items")),
            artists = search?.obj("artists")?.array("items").objects()
                .mapNotNull(::artistSummary).distinctBy { it.id },
        )
    }

    fun personalWave(): List<Track> = tracks(
        execute("getPersonalWave", JsonObject().apply { addProperty("first", 24) })
            .array("personalWaveContent"),
    )

    fun favorites(after: String? = null): FavoritePage {
        val pageSize = 30
        val page = execute("getPaginatedCollection", JsonObject().apply {
            addProperty("limit", pageSize)
            after?.let { addProperty("after", it) }
        }).obj("paginatedCollection")?.obj("tracks")
            ?: throw ZvukApiError("Звук не вернул любимые треки")
        val items = page.array("items")
        val cursor = page.obj("page")?.string("endCursor")
            ?.takeIf { it != after && (items?.size() ?: 0) >= pageSize }
        return FavoritePage(tracks(items), cursor)
    }

    fun favoriteIds(): Set<String> {
        val tracks = execute("getCollectionIds", JsonObject()).obj("collection")?.array("tracks")
            ?: throw ZvukApiError("Звук не вернул список любимых треков")
        return tracks.objects().mapNotNull { it.string("id") }.toSet()
    }

    @Synchronized
    fun setFavorite(id: String, favorite: Boolean): Set<String> {
        if (!accountSession) throw ZvukApiError("Войдите в Звук, чтобы изменить любимое")
        val operation = if (favorite) "addItemToCollection" else "removeItemFromCollection"
        execute(operation, JsonObject().apply {
            addProperty("id", id)
            addProperty("type", "track")
        })
        val updated = favoriteIds()
        if ((id in updated) != favorite) {
            throw ZvukApiError(
                if (favorite) "После запроса Звук не вернул трек в списке любимых"
                else "После запроса трек остался в списке любимых",
            )
        }
        return updated
    }

    fun recent(): List<ListeningItem> =
        execute("getListeningRecent", JsonObject().apply { addProperty("limit", 30) })
            .array("listeningRecentV1").objects().mapNotNull { row ->
                val content = row.obj("mediaContent") ?: return@mapNotNull null
                when (content.string("__typename")) {
                    "Artist" -> listeningItem(content, ListeningKind.Artist)
                    "Release" -> listeningItem(content, ListeningKind.Release)
                    "Playlist" -> listeningItem(content, ListeningKind.Playlist)
                    "RadioArtist" -> content.obj("artist")?.let { listeningItem(it, ListeningKind.Artist) }
                    "RadioTrack" -> content.obj("track")?.let { listeningItem(it, ListeningKind.Track) }
                    "PersonalWave" -> ListeningItem("wave", "Мой поток", null, ListeningKind.Wave)
                    "FavoriteTracks" -> ListeningItem("favorites", "Любимое", null, ListeningKind.Favorites)
                    else -> null
                }
            }.distinctBy { it.kind to it.id }

    fun artistProfile(id: String): ArtistProfile {
        val artist = getArtist("artist", ids(id).apply { addProperty("withPopularTracks", true) })
        return ArtistProfile(
            artist = artistSummary(artist) ?: throw ZvukApiError("Карточка артиста недоступна"),
            description = artist.string("description")?.takeIf { it.isNotBlank() },
            genres = artist.array("genres").objects().mapNotNull { it.string("name") },
            tracks = tracks(artist.array("popularTracks")),
            releases = artist.obj("releasesPage")?.array("releases").objects()
                .mapNotNull { listeningItem(it, ListeningKind.Release) }.distinctBy { it.id },
        )
    }

    fun artistPopularTracks(id: String, cursor: String? = null): ArtistPage<Track> {
        val page = getArtist("getArtistCursorPopularTracks", artistPageVariables(id, cursor))
            .obj("getCursorPopularTracks") ?: throw ZvukApiError("Не удалось загрузить популярные треки")
        return ArtistPage(tracks(page.array("tracks")), nextArtistCursor(page.obj("page_info"), cursor))
    }

    fun artistReleases(id: String, cursor: String? = null): ArtistPage<ListeningItem> {
        val page = getArtist("getArtistReleases", artistPageVariables(id, cursor))
            .obj("releasesPage") ?: throw ZvukApiError("Не удалось загрузить релизы")
        val items = page.array("releases").objects()
            .mapNotNull { listeningItem(it, ListeningKind.Release) }.distinctBy { it.id }
        return ArtistPage(items, nextArtistCursor(page.obj("pageInfo"), cursor))
    }

    private fun artistPageVariables(id: String, cursor: String?) = ids(id).apply {
        addProperty("limit", 24)
        cursor?.let { addProperty("cursor", it) }
    }

    private fun getArtist(operation: String, variables: JsonObject): JsonObject =
        execute(operation, variables).array("getArtists").objects().firstOrNull()
            ?: throw ZvukApiError("Карточка артиста недоступна")

    private fun nextArtistCursor(info: JsonObject?, cursor: String?): String? =
        info?.takeIf { it.boolean("hasNextPage") == true }?.string("endCursor")
            ?.takeIf { it.isNotBlank() && it != cursor }

    fun listeningTracks(item: ListeningItem): List<Track> = when (item.kind) {
        ListeningKind.Release -> tracks(execute("getReleasesTracks", ids(item.id))
            .array("getReleases").objects().firstOrNull()?.array("tracks"))
        ListeningKind.Playlist -> tracks(execute("getPlaylistTracks", JsonObject().apply {
            addProperty("id", item.id)
            addProperty("limit", 100)
        }).array("playlistTracks"))
        ListeningKind.Track -> tracks(execute("getShortsTracksInfo", ids(item.id)).array("getTracks"))
        else -> emptyList()
    }

    @Synchronized
    fun lyrics(id: String): List<LyricLine> {
        if (!sessionReady) refreshSession()
        val url = URI("https://zvuk.com/api/tiny/musixmatch/lyrics?track_id=${encode(id)}")
        val response = siteGet(url, authToken, http)
        if (response.statusCode() == 404 || response.statusCode() == 204) return emptyList()
        if (response.statusCode() !in 200..299) {
            throw ZvukApiError("Не удалось загрузить текст (HTTP ${response.statusCode()})")
        }
        val body = parseJsonObject(response.body()) ?: throw ZvukApiError("Некорректный ответ с текстом песни")
        return parseLyrics(body.obj("result")?.string("lyrics").orEmpty())
    }

    private fun ids(id: String) = JsonObject().apply { add("ids", JsonArray().apply { add(id) }) }

    private fun tracks(items: JsonArray?): List<Track> = items.objects().mapNotNull { track ->
        val id = track.string("id") ?: return@mapNotNull null
        val title = track.string("title") ?: return@mapNotNull null
        val artistObjects = track.array("artists").objects()
        val release = track.obj("release")
        Track(
            id = id,
            title = title,
            artist = artistObjects.mapNotNull { it.string("title") }.joinToString(", ")
                .ifBlank { "Неизвестный исполнитель" },
            album = release?.string("title").orEmpty(),
            durationMs = (track.long("duration") ?: 0L) * 1000L,
            accent = accentFor(id),
            coverUrl = release?.obj("image")?.string("src"),
            artists = artistObjects.mapNotNull(::artistSummary).distinctBy { it.id },
        )
    }.distinctBy { it.id }

    private fun artistSummary(artist: JsonObject): ArtistSummary? {
        val item = listeningItem(artist, ListeningKind.Artist) ?: return null
        return ArtistSummary(item.id, item.title, item.imageUrl)
    }

    private fun listeningItem(content: JsonObject, kind: ListeningKind): ListeningItem? {
        val id = content.string("id") ?: return null
        val title = content.string("title") ?: return null
        val image = content.obj("image")?.string("src") ?: content.obj("coverV1")?.string("src")
            ?: content.obj("release")?.obj("image")?.string("src")
        val year = if (kind == ListeningKind.Release) {
            content.string("date")?.take(4)?.takeIf { it.length == 4 && it.all(Char::isDigit) }
        } else null
        val releaseType = if (kind == ListeningKind.Release) content.string("type") else null
        return ListeningItem(id, title, image, kind, year, releaseType)
    }

    @Synchronized
    fun streamFor(trackId: String): ZvukStream {
        val signedIn = accountSession
        val cached = streamCache[trackId]
        if (cached != null && cached.signedIn == signedIn && cached.expiresAt > System.currentTimeMillis()) {
            return cached.stream
        }

        val variables = JsonObject().apply {
            add("ids", JsonArray().apply { add(trackId) })
            addProperty("quality", "sq")
            addProperty("encodeType", "fp")
            addProperty("useHLSv2", true)
        }
        val media = execute("getStream", variables)
            .array("mediaContents")
            ?.firstOrNull()
            ?.takeIf { it.isJsonObject }
            ?.asJsonObject
            ?: throw ZvukApiError("Звук не вернул данные потока")

        val stream = media.obj("stream")
        val preview = stream?.streamUrl("preview")
        val high = stream?.streamUrl("high")?.takeUnless { it == preview }
        val mid = stream?.streamUrl("mid")?.takeUnless { it == preview }
        val hls = media.obj("streamV3")?.streamUrl("hls")
        val result = when {
            high != null -> ZvukStream(high, false, "high")
            mid != null -> ZvukStream(mid, false, "mid")
            signedIn && hls != null -> ZvukStream(hls, false, "hls")
            preview != null -> ZvukStream(preview, true, "preview")
            else -> throw ZvukApiError("Звук не предоставил поток для этого трека")
        }
        // Signed media links can expire before the next time the track is selected.
        if (signedIn == accountSession) {
            streamCache[trackId] = CachedStream(result, System.currentTimeMillis() + 60_000L, signedIn)
        }
        return result
    }

    fun importWebViewSession(token: String?): LoginImportResult =
        importBrowserSession(BrowserSession(token = token))

    @Synchronized
    fun requestSmsCode(phone: String, captchaToken: String? = null) {
        val normalized = normalizePhone(phone)
            ?: throw ZvukApiError("Введите российский номер в формате +7 999 123-45-67")
        runCatching { if (!sessionReady) refreshSession() }
        val url = "$OTP_REQUEST_URL?phone=${encode(normalized)}&type=login"
        val builder = requestBuilder(url)
            .header("Accept", "application/json")
            .header("Content-Type", "application/x-www-form-urlencoded")
            .header("X-Requested-With", "XMLHttpRequest")
            .POST(HttpRequest.BodyPublishers.noBody())
        captchaToken?.trim()?.takeIf { it.isNotBlank() }?.let { builder.header("X-Recaptcha-Token", it) }

        val response = send(builder.build())
        val body = response.body()
        val payload = parseJsonObject(body)
        val errorCode = payload?.string("code") ?: payload?.string("error") ?: detectAuthError(body)
        if (errorCode == null && response.statusCode() in 200..299) return
        throw authError(errorCode, payload?.string("message"), response.statusCode())
    }

    @Synchronized
    fun loginWithSmsCode(phone: String, code: String): LoginImportResult {
        val normalized = normalizePhone(phone)
            ?: throw ZvukApiError("Введите российский номер в формате +7 999 123-45-67")
        val normalizedCode = code.filter(Char::isDigit)
        if (normalizedCode.length !in 4..8) {
            throw ZvukApiError("Введите код из СМС")
        }
        val form = "phone=${encode(normalized)}&code=${encode(normalizedCode)}&register=true"
        val request = requestBuilder(OTP_LOGIN_URL)
            .header("Accept", "application/json")
            .header("Content-Type", "application/x-www-form-urlencoded")
            .header("X-Requested-With", "XMLHttpRequest")
            .POST(HttpRequest.BodyPublishers.ofString(form))
            .build()

        val response = send(request)
        val body = response.body()
        val payload = parseJsonObject(body)
        val errorCode = payload?.string("code") ?: payload?.string("error") ?: detectAuthError(body)
        if (errorCode != null) {
            throw authError(errorCode, payload?.string("message"), response.statusCode())
        }
        if (response.statusCode() !in 200..299) {
            throw ZvukApiError("Звук отклонил код (HTTP ${response.statusCode()})")
        }

        val result = payload?.obj("result")
            ?: throw ZvukApiError("Звук не вернул сессию после входа")
        val token = normalizeToken(result.string("token"))
            ?: normalizeToken(result.obj("auth")?.string("value"))
            ?: normalizeToken(result.string("access_token"))
            ?: throw ZvukApiError("Звук не вернул токен входа")

        return importBrowserSession(BrowserSession(token, sessionCookies(cookieManager)))
    }

    fun importBrowserToken(value: String): LoginImportResult {
        val token = value.trim().trim('"')
        if (token.isEmpty() || token.any { !it.isLetterOrDigit() && it !in "-_.~+/=" } || token.any { it > '\u007f' }) {
            throw ZvukApiError("Скопируйте значение поля token из профиля Звука.")
        }
        return importBrowserSession(BrowserSession(token = token, browserTokenOnly = true))
    }

    @Synchronized
    fun importBrowserSession(session: BrowserSession, allowRefresh: Boolean = true): LoginImportResult {
        val trialCookies = CookieManager(null, CookiePolicy.ACCEPT_ORIGINAL_SERVER)
        installCookies(trialCookies, session.cookies)
        if (session.browserTokenOnly) {
            session.token?.let { installBrowserToken(trialCookies, it) }
        }
        val trialHttp = clientFor(trialCookies)
        val tokens = listOfNotNull(normalizeToken(session.token), cookieToken(trialCookies)).distinct()
        val confirmedToken = tokens.firstOrNull { validateSession(it, trialHttp) }
        val verifiedToken = if (confirmedToken != null) {
            confirmedToken
        } else {
            if (!allowRefresh || session.browserTokenOnly) throw UnconfirmedSession()
            refreshSession(trialHttp, tokens.firstOrNull())
            cookieToken(trialCookies)?.takeIf { validateSession(it, trialHttp) }
                ?: throw UnconfirmedSession()
        }
        if (Thread.currentThread().isInterrupted) throw InterruptedException()

        val verified = if (session.browserTokenOnly) {
            BrowserSession(token = verifiedToken, browserTokenOnly = true)
        } else {
            BrowserSession(verifiedToken, sessionCookies(trialCookies))
        }
        try {
            SessionStore.save(verified)
        } catch (error: Exception) {
            throw ZvukApiError("Не удалось сохранить вход в Windows.", error)
        }
        savedSession = verified
        cookieManager.cookieStore.removeAll()
        installCookies(cookieManager, verified.cookies)
        if (verified.browserTokenOnly) installBrowserToken(cookieManager, verifiedToken)
        authToken = verifiedToken
        accountSession = true
        sessionReady = true
        streamCache.clear()
        return LoginImportResult(verified.cookies.size, tokenPresent = true)
    }

    private fun clientFor(cookies: CookieManager): HttpClient = HttpClient.newBuilder()
        .cookieHandler(cookies)
        .connectTimeout(Duration.ofSeconds(15))
        .followRedirects(HttpClient.Redirect.NEVER)
        .build()

    private fun installBrowserToken(manager: CookieManager, token: String) {
        manager.cookieStore.add(URI("https://zvuk.com/"), HttpCookie("AT", token).apply {
            path = "/"
            secure = true
            version = 0
        })
    }

    private fun installCookies(manager: CookieManager, cookies: List<SessionCookie>) {
        for (cookie in cookies) {
            val domain = cookie.domain?.removePrefix(".") ?: continue
            if (domain !in SESSION_HOSTS || cookie.value.isBlank()) continue
            val path = cookie.path.takeIf { it.startsWith("/") } ?: "/"
            manager.cookieStore.add(URI("https://$domain"), HttpCookie(cookie.name, cookie.value).apply {
                this.domain = cookie.domain
                this.path = path
                isHttpOnly = cookie.httpOnly
                secure = cookie.secure
                version = 0
            })
        }
    }

    private fun sessionCookies(manager: CookieManager): List<SessionCookie> =
        manager.cookieStore.cookies.mapNotNull { cookie ->
            val domain = cookie.domain ?: return@mapNotNull null
            if (domain.removePrefix(".") !in SESSION_HOSTS) return@mapNotNull null
            SessionCookie(cookie.name, cookie.value, domain, cookie.path ?: "/", cookie.secure, cookie.isHttpOnly)
        }

    private fun cookieToken(manager: CookieManager): String? =
        listOf("https://zvuk.com/", "https://id.zvuk.com/web-api/v2/token/refresh")
            .flatMap { manager.cookieStore.get(URI(it)) }
            .filter { it.name == "AT" || it.name == "access_token" }
            .sortedBy { it.name != "AT" }
            .firstNotNullOfOrNull { normalizeToken(it.value) }

    private fun normalizeToken(raw: String?): String? {
        val value = raw?.trim()?.trim('"')?.takeIf { it.isNotBlank() } ?: return null
        if (!value.startsWith("{")) return value
        return runCatching {
            val objectValue = JsonParser.parseString(value).asJsonObject
            listOf("token", "access_token", "accessToken", "AT")
                .firstNotNullOfOrNull { key -> objectValue.string(key)?.takeIf { it.isNotBlank() } }
        }.getOrNull()
    }

    private fun normalizePhone(raw: String): String? {
        val digits = raw.filter(Char::isDigit)
        return when {
            digits.length == 11 && digits.startsWith("7") -> digits
            digits.length == 11 && digits.startsWith("8") -> "7" + digits.drop(1)
            digits.length == 10 -> "7$digits"
            else -> null
        }
    }

    private fun encode(value: String): String =
        URLEncoder.encode(value, StandardCharsets.UTF_8)

    private fun parseJsonObject(body: String): JsonObject? = runCatching {
        JsonParser.parseString(body).asJsonObject
    }.getOrNull()

    private fun detectAuthError(body: String): String? = when {
        body.contains("captcha_required") -> "captcha_required"
        body.contains("sms-limit") -> "sms-limit"
        body.contains("code-sent") -> "code-sent"
        body.contains("invalid-code") -> "invalid-code"
        else -> null
    }

    private fun authError(code: String?, message: String?, status: Int): Exception = when (code) {
        "captcha_required" -> ZvukCaptchaRequired(
            "Звук просит пройти капчу в отдельном окне входа."
        )
        "sms-limit" -> ZvukApiError("Слишком много попыток. Попробуйте позже.")
        "code-sent" -> ZvukApiError("Код уже отправлен. Подождите немного перед повтором.")
        "invalid-code" -> ZvukApiError("Неверный код из СМС. Проверьте цифры и попробуйте снова.")
        "invalid-credentials" -> ZvukApiError("Звук не принял данные входа.")
        else -> ZvukApiError(message ?: "Звук отклонил запрос (HTTP $status)")
    }

    private fun siteGet(url: URI, token: String?, client: HttpClient): HttpResponse<String> {
        fun request(url: URI) = requestBuilder(url.toString(), token)
            .header("Accept", "application/json")
            .GET()
            .build()

        var response = send(request(url), client)
        // Zvuk can set cookies and redirect back to the same origin.
        for (redirect in 1..3) {
            if (response.statusCode() !in setOf(307, 308)) break
            val location = response.headers().firstValue("Location").orElse(null)
                ?: throw ZvukApiError("Звук не указал адрес перенаправления.")
            val next = runCatching { response.uri().resolve(location) }.getOrNull()
                ?: throw ZvukApiError("Звук вернул неверный адрес перенаправления.")
            if (next.scheme != url.scheme || next.rawAuthority != url.rawAuthority) {
                throw ZvukApiError("Звук перенаправил запрос на другой адрес.")
            }
            response = send(request(next), client)
        }
        return response
    }

    private fun validateSession(token: String, client: HttpClient): Boolean {
        val response = siteGet(URI(PROFILE_URL), token, client)
        if (response.statusCode() in setOf(401, 403)) return false
        if (response.statusCode() !in 200..299) {
            throw ZvukApiError("Не удалось проверить профиль Звука (HTTP ${response.statusCode()})")
        }
        val profile = parseJsonObject(response.body())?.obj("result")
            ?: throw ZvukApiError("Звук не вернул данные профиля")
        val anonymous = profile.boolean("is_anonymous")
        return anonymous == false || (anonymous == null && profile.boolean("is_registered") == true)
    }

    private fun refreshSession(client: HttpClient, token: String?) {
        val request = requestBuilder(AUTH_REFRESH_URL, token)
            .header("Accept", "application/json")
            .POST(HttpRequest.BodyPublishers.noBody())
            .build()
        val response = send(request, client)
        if (response.statusCode() in setOf(401, 403) && client !== http) throw UnconfirmedSession()
        if (response.statusCode() !in 200..299) {
            throw ZvukApiError("Не удалось открыть сессию Звука (HTTP ${response.statusCode()})")
        }
    }

    private fun refreshSession() {
        if (savedSession?.browserTokenOnly == true) {
            throw ZvukApiError("Звук больше не принимает токен. Подключите аккаунт снова через основной браузер.")
        }
        refreshSession(http, authToken)
        if (accountSession) {
            val refreshed = cookieToken(cookieManager)
            if (refreshed != null && refreshed != authToken && validateSession(refreshed, http)) {
                val verified = BrowserSession(refreshed, sessionCookies(cookieManager))
                SessionStore.save(verified)
                savedSession = verified
                authToken = refreshed
                streamCache.clear()
            }
        }
        sessionReady = true
    }

    @Synchronized
    private fun execute(operationName: String, variables: JsonObject): JsonObject {
        val document = operations[operationName]
            ?: throw ZvukApiError("В клиенте нет операции $operationName")
        val body = JsonObject().apply {
            addProperty("query", document)
            add("variables", variables)
            addProperty("operationName", operationName)
        }.toString()

        var retry = false
        while (true) {
            if (!sessionReady) refreshSession()
            val request = requestBuilder(GRAPHQL_URL)
                .header("Content-Type", "application/json")
                .header("Accept", "application/graphql-response+json")
                .header("x-request-id", UUID.randomUUID().toString())
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build()
            val response = send(request)
            if (response.statusCode() == 401 && !retry) {
                retry = true
                sessionReady = false
                continue
            }
            if (response.statusCode() !in 200..299) {
                throw ZvukApiError("Звук ответил HTTP ${response.statusCode()}")
            }
            val root = runCatching { JsonParser.parseString(response.body()).asJsonObject }
                .getOrElse { throw ZvukApiError("Звук вернул некорректный ответ", it) }
            val errors = root.getAsJsonArray("errors")
            if (errors != null && errors.size() > 0) {
                val messages = errors.mapNotNull { error ->
                    error.takeIf { it.isJsonObject }?.asJsonObject?.string("message")
                }
                if (messages.any { it.trim().equals("Device id limit exceeded", ignoreCase = true) }) {
                    throw DeviceLimitExceeded()
                }
                throw ZvukApiError(messages.joinToString("; ").ifBlank { "Ошибка API Звука" })
            }
            return root.getAsJsonObject("data") ?: JsonObject()
        }
    }

    private fun requestBuilder(url: String, token: String? = authToken): HttpRequest.Builder {
        val builder = HttpRequest.newBuilder(URI(url))
            .timeout(Duration.ofSeconds(25))
            .header("User-Agent", USER_AGENT)
            .header("Accept-Language", "ru-RU,ru;q=0.9,en;q=0.7")
            .header("Origin", "https://zvuk.com")
            .header("Referer", "https://zvuk.com/")
            .header("X-Device-Id", deviceId)
            .header("X-App-Instance", appInstance)
        token?.takeIf { it.isNotBlank() }?.let { builder.header("X-Auth-Token", it) }
        return builder
    }

    private fun send(request: HttpRequest, client: HttpClient = http): HttpResponse<String> = try {
        client.send(request, HttpResponse.BodyHandlers.ofString(Charsets.UTF_8))
    } catch (error: Exception) {
        throw ZvukApiError("Нет связи с Звуком: ${error.message ?: "сетевая ошибка"}", error)
    }

    private fun loadOperations(): Map<String, String> {
        val text = ZvukApi::class.java.getResourceAsStream("/zvuk-operations.json")
            ?.bufferedReader(Charsets.UTF_8)
            ?.use { it.readText() }
            ?: throw ZvukApiError("Не найден zvuk-operations.json")
        val operations = JsonParser.parseString(text).asJsonObject.getAsJsonArray("operations")
        return operations.mapNotNull { element ->
            val item = element.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
            val name = item.string("name") ?: return@mapNotNull null
            val document = item.string("document") ?: return@mapNotNull null
            name to document
        }.toMap()
    }

    private fun accentFor(id: String): Color = ACCENTS[(id.hashCode() and Int.MAX_VALUE) % ACCENTS.size]

    private data class CachedStream(val stream: ZvukStream, val expiresAt: Long, val signedIn: Boolean)

    companion object {
        const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/142.0.0.0 Safari/537.36 Edg/142.0.0.0"

        private val SESSION_HOSTS = setOf("zvuk.com", "id.zvuk.com")
        internal const val PROFILE_URL = "https://zvuk.com/api/tiny/profile"
        private const val OTP_REQUEST_URL = "https://zvuk.com/api/tiny/get-otp"
        private const val OTP_LOGIN_URL = "https://zvuk.com/api/tiny/login/otp"
        const val GRAPHQL_URL = "https://zvuk.com/api/v1/graphql"
        const val AUTH_REFRESH_URL = "https://id.zvuk.com/web-api/v2/token/refresh"
        private val ACCENTS = listOf(
            Color(0xFF4C6FFF), Color(0xFF26A69A), Color(0xFF7E57C2), Color(0xFFFF7043),
            Color(0xFFEC407A), Color(0xFF42A5F5), Color(0xFF9CCC65), Color(0xFF26C6DA),
        )
    }
}

private fun JsonArray?.objects(): List<JsonObject> =
    this?.mapNotNull { it.takeIf { element -> element.isJsonObject }?.asJsonObject }.orEmpty()

private fun JsonObject.obj(name: String): JsonObject? =
    get(name)?.takeIf { it.isJsonObject }?.asJsonObject

private fun JsonObject.array(name: String): JsonArray? =
    get(name)?.takeIf { it.isJsonArray }?.asJsonArray

private fun JsonObject.string(name: String): String? =
    get(name)?.takeIf { !it.isJsonNull }?.asString

private fun JsonObject.boolean(name: String): Boolean? =
    get(name)?.takeIf { !it.isJsonNull }?.asBoolean

private fun JsonObject.long(name: String): Long? = runCatching {
    get(name)?.takeIf { !it.isJsonNull }?.asLong
}.getOrNull()

private fun JsonObject.streamUrl(name: String): String? = string(name)?.takeIf { value ->
    runCatching {
        val uri = URI(value)
        uri.scheme in setOf("http", "https") && uri.host != null
    }.getOrDefault(false)
}
