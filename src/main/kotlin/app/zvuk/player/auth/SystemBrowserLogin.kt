package app.zvuk.player.auth

import app.zvuk.player.PlayerLog
import app.zvuk.player.api.LoginImportResult
import app.zvuk.player.api.SessionCookie
import app.zvuk.player.api.UnconfirmedSession
import app.zvuk.player.api.ZvukApi
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive
import com.sun.jna.platform.win32.Advapi32Util
import com.sun.jna.platform.win32.WinReg
import javafx.application.Platform
import javafx.geometry.Insets
import javafx.scene.Scene
import javafx.scene.control.Button
import javafx.scene.control.Label
import javafx.scene.layout.VBox
import javafx.stage.Stage
import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.net.http.WebSocket
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

object SystemBrowserLogin {
    private var stage: Stage? = null
    private const val LOGIN_URL = "https://zvuk.com/"

    fun open(importSession: (String?, List<SessionCookie>) -> LoginImportResult, onResult: (Result<LoginImportResult>) -> Unit) {
        if (!Platform.isFxApplicationThread()) {
            Platform.runLater { open(importSession, onResult) }
            return
        }
        stage?.let {
            it.toFront()
            return
        }

        val status = Label("Открываю браузер…").apply {
            isWrapText = true
            style = "-fx-text-fill: #e6e1e5;"
        }
        val cancel = Button("Отмена")
        val root = VBox(12.0, status, cancel).apply {
            padding = Insets(16.0)
            style = "-fx-background-color: #1b1b1f;"
        }
        val loginStage = Stage().apply {
            title = "Вход в Звук"
            scene = Scene(root, 450.0, 140.0)
        }
        stage = loginStage
        loginStage.show()
        val worker = thread(name = "zvuk-browser-login", isDaemon = true) {
            fun update(message: String) = Platform.runLater {
                if (stage === loginStage) status.text = message
            }
            val result = runCatching {
                awaitLogin(importSession, ::update)
            }
            Platform.runLater {
                if (stage !== loginStage) return@runLater
                result.onSuccess {
                    PlayerLog.event("login.browser.verified")
                    loginStage.close()
                    onResult(result)
                }.onFailure {
                    PlayerLog.event("login.browser.failed")
                    status.text = it.message ?: "Не удалось подключить аккаунт."
                    cancel.text = "Закрыть"
                }
            }
        }
        cancel.setOnAction { loginStage.close() }
        loginStage.setOnHidden {
            stage = null
            worker.interrupt()
        }
    }

    fun close() {
        if (Platform.isFxApplicationThread()) stage?.close() else Platform.runLater { close() }
    }

    private fun awaitLogin(
        importSession: (String?, List<SessionCookie>) -> LoginImportResult,
        update: (String) -> Unit,
    ): LoginImportResult {
        val executable = findBrowser()
            ?: error("Для входа нужен Microsoft Edge или Google Chrome.")
        val dir = Files.createTempDirectory("zvuk-browser-")
        var process: Process? = null
        try {
            process = ProcessBuilder(
                executable.absolutePath,
                "--remote-debugging-port=0",
                "--user-data-dir=${dir.toAbsolutePath()}",
                "--no-first-run",
                "--no-default-browser-check",
                "--new-window",
                LOGIN_URL,
            ).redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start()
            val port = waitForDebugging(dir, process)
            PlayerLog.event("login.browser.ready")
            val waitingMessage = "Нажмите «Войти» на сайте Звука в открытом окне. Дождитесь возврата на сайт после ввода кода."
            val client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build()
            var lastState: String? = null
            fun report(state: String, message: String) {
                if (state != lastState) {
                    PlayerLog.event("login.browser.$state")
                    update(message)
                    lastState = state
                }
            }
            report("waiting_for_site", waitingMessage)
            while (process.isAlive) {
                try {
                    val target = fetchTargets(client, port).firstOrNull {
                        val url = URI(it.stringValue("url").orEmpty())
                        url.scheme == "https" && url.rawAuthority == "zvuk.com" && it.stringValue("type") == "page"
                    }
                    if (target == null) {
                        report("waiting_for_site", waitingMessage)
                    } else {
                        val token = readProfileToken(client, target)
                        if (token == null) {
                            report("site_guest", "Звук в Edge пока показывает гостевой профиль. Завершите вход на сайте.")
                        } else {
                            if (lastState != "import_unconfirmed") {
                                report("site_signed_in", "Звук в Edge подтвердил вход. Подключаю аккаунт к плееру…")
                            }
                            val cookies = readCookies(client, target)
                            return importSession(token, cookies)
                        }
                    }
                } catch (error: InterruptedException) {
                    throw error
                } catch (_: UnconfirmedSession) {
                    report("import_unconfirmed", "Звук подтвердил вход в Edge, но плеер пока не смог подключить аккаунт.")
                    Thread.sleep(7000)
                } catch (_: Exception) {
                    report("check_failed", "Не удалось проверить профиль Звука. Повторяю проверку…")
                }
                Thread.sleep(3000)
            }
            error("Окно браузера закрылось до подтверждения аккаунта.")
        } finally {
            process?.let {
                it.toHandle().descendants().forEach { child -> child.destroyForcibly() }
                it.destroyForcibly()
                val interrupted = Thread.interrupted()
                try {
                    it.waitFor(3, TimeUnit.SECONDS)
                } finally {
                    if (interrupted) Thread.currentThread().interrupt()
                }
            }
            runCatching { dir.toFile().deleteRecursively() }
        }
    }

    private fun findBrowser(): File? {
        val edge = listOfNotNull(
            System.getenv("ProgramFiles(x86)")?.let { File(it, "Microsoft/Edge/Application/msedge.exe") },
            System.getenv("ProgramFiles")?.let { File(it, "Microsoft/Edge/Application/msedge.exe") },
        )
        val chrome = listOfNotNull(
            System.getenv("ProgramFiles")?.let { File(it, "Google/Chrome/Application/chrome.exe") },
            System.getenv("ProgramFiles(x86)")?.let { File(it, "Google/Chrome/Application/chrome.exe") },
            System.getenv("LOCALAPPDATA")?.let { File(it, "Google/Chrome/Application/chrome.exe") },
        )
        val defaultBrowser = runCatching {
            Advapi32Util.registryGetStringValue(
                WinReg.HKEY_CURRENT_USER,
                "Software\\Microsoft\\Windows\\Shell\\Associations\\UrlAssociations\\https\\UserChoice",
                "ProgId",
            )
        }.getOrNull()
        val candidates = if (defaultBrowser?.startsWith("ChromeHTML", ignoreCase = true) == true) {
            chrome + edge
        } else {
            edge + chrome
        }
        return candidates.firstOrNull { it.isFile }
    }

    private fun waitForDebugging(dir: Path, process: Process): Int {
        val portFile = dir.resolve("DevToolsActivePort")
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20)
        while (process.isAlive && System.nanoTime() < deadline) {
            val port = runCatching { Files.readAllLines(portFile).firstOrNull()?.toIntOrNull() }.getOrNull()
            if (port != null && port in 1..65535) return port
            Thread.sleep(200)
        }
        error("Не удалось открыть окно входа Edge или Chrome.")
    }

    private fun readProfileToken(client: HttpClient, target: JsonObject): String? {
        val profileUrl = JsonPrimitive(ZvukApi.PROFILE_URL)
        val params = JsonObject().apply {
            addProperty("expression", """
                (async () => {
                  if (location.origin !== 'https://zvuk.com') return null;
                  const response = await fetch($profileUrl, {
                    mode: 'same-origin',
                    credentials: 'same-origin',
                    cache: 'no-store',
                    headers: { Accept: 'application/json' },
                    signal: AbortSignal.timeout(5000)
                  });
                  if (!response.ok) return null;
                  const { result } = await response.json();
                  if (result?.is_anonymous === true) return { anonymous: true };
                  if (result?.is_anonymous !== false && result?.is_registered !== true) return null;
                  if (typeof result.token !== 'string') return null;
                  return { anonymous: false, token: result.token };
                })()
            """.trimIndent())
            addProperty("awaitPromise", true)
            addProperty("returnByValue", true)
        }
        val profile = cdpCommand(client, target, "Runtime.evaluate", params)
            .getAsJsonObject("result")?.getAsJsonObject("result")?.get("value")
            ?.takeIf { it.isJsonObject }?.asJsonObject
            ?: error("Не удалось получить профиль Звука в браузере.")
        if (profile.booleanValue("anonymous") == true) return null
        return profile.stringValue("token")?.takeIf { it.isNotBlank() }
            ?: error("Звук не вернул данные для подключения аккаунта.")
    }

    private fun fetchTargets(client: HttpClient, port: Int): List<JsonObject> {
        val request = HttpRequest.newBuilder(URI("http://127.0.0.1:$port/json"))
            .timeout(Duration.ofSeconds(5))
            .GET()
            .build()
        val response = client.send(request, HttpResponse.BodyHandlers.ofString())
        if (response.statusCode() !in 200..299) {
            throw IllegalStateException("Браузер вернул HTTP ${response.statusCode()} для списка вкладок.")
        }
        val array = runCatching { JsonParser.parseString(response.body()).asJsonArray }.getOrElse {
            throw IllegalStateException("Браузер вернул некорректный список вкладок.")
        }
        return array.mapNotNull { element ->
            element.takeIf { it.isJsonObject }?.asJsonObject?.takeIf { target ->
                val type = target.get("type")?.asString
                val ws = target.get("webSocketDebuggerUrl")?.asString
                (type == "page" || type == "iframe") && !ws.isNullOrBlank()
            }
        }
    }

    private fun readCookies(client: HttpClient, target: JsonObject): List<SessionCookie> {
        val params = JsonObject().apply {
            add("urls", JsonArray().apply {
                add("https://zvuk.com/")
                add(ZvukApi.PROFILE_URL)
                add("https://id.zvuk.com/")
                add(ZvukApi.AUTH_REFRESH_URL)
            })
        }
        val response = cdpCommand(client, target, "Network.getCookies", params)
        val cookies = response.getAsJsonObject("result")?.getAsJsonArray("cookies") ?: return emptyList()
        return cookies.mapNotNull { element ->
            val item = element.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
            val name = item.stringValue("name") ?: return@mapNotNull null
            val value = item.stringValue("value") ?: return@mapNotNull null
            if (name.isBlank() || value.isBlank()) return@mapNotNull null
            SessionCookie(
                name = name,
                value = value,
                domain = item.stringValue("domain"),
                path = item.stringValue("path") ?: "/",
                secure = item.booleanValue("secure") ?: true,
                httpOnly = item.booleanValue("httpOnly") ?: true,
            )
        }
    }

    private fun cdpCommand(
        client: HttpClient,
        target: JsonObject,
        method: String,
        params: JsonObject,
    ): JsonObject {
        val wsUrl = target.get("webSocketDebuggerUrl")?.asString
            ?: throw IllegalStateException("У вкладки нет отладочного WebSocket.")
        val result = CompletableFuture<JsonObject>()
        val buffer = StringBuilder()
        val ws = client.newWebSocketBuilder()
            .connectTimeout(Duration.ofSeconds(8))
            .buildAsync(URI(wsUrl), object : WebSocket.Listener {
                override fun onOpen(webSocket: WebSocket) {
                    webSocket.request(1)
                }

                override fun onText(webSocket: WebSocket, data: CharSequence, last: Boolean): CompletionStage<*>? {
                    buffer.append(data)
                    if (last) {
                        val text = buffer.toString()
                        buffer.setLength(0)
                        val root = runCatching { JsonParser.parseString(text).asJsonObject }.getOrNull()
                        if (root?.get("id")?.asInt == 1) {
                            result.complete(root)
                        }
                    }
                    webSocket.request(1)
                    return null
                }

                override fun onError(webSocket: WebSocket, error: Throwable) {
                    result.completeExceptionally(error)
                }
            })
            .get(8, TimeUnit.SECONDS)

        try {
            val payload = JsonObject().apply {
                addProperty("id", 1)
                addProperty("method", method)
                add("params", params)
            }
            ws.sendText(payload.toString(), true).get(5, TimeUnit.SECONDS)
            return result.get(8, TimeUnit.SECONDS)
        } finally {
            runCatching { ws.sendClose(WebSocket.NORMAL_CLOSURE, "done").get(2, TimeUnit.SECONDS) }
        }
    }

    private fun JsonObject.stringValue(name: String): String? =
        get(name)?.takeIf { !it.isJsonNull }?.asString

    private fun JsonObject.booleanValue(name: String): Boolean? =
        get(name)?.takeIf { !it.isJsonNull }?.asBoolean

}
