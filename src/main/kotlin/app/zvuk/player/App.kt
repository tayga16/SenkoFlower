package app.zvuk.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import app.zvuk.player.api.ZvukApi
import app.zvuk.player.model.ArtistSummary
import app.zvuk.player.model.FavoritePage
import app.zvuk.player.model.ListeningItem
import app.zvuk.player.model.ListeningKind
import app.zvuk.player.model.Track
import app.zvuk.player.player.PlayerController
import app.zvuk.player.player.WindowsAudio
import app.zvuk.player.theme.WindowsAccent
import app.zvuk.player.theme.ZvukTheme
import app.zvuk.player.theme.accentColor
import app.zvuk.player.ui.CustomBackgroundStore
import app.zvuk.player.ui.ArtistScreen
import app.zvuk.player.ui.HomeScreen
import app.zvuk.player.ui.ListeningDialog
import app.zvuk.player.ui.LibraryScreen
import app.zvuk.player.ui.LoginOverlay
import app.zvuk.player.ui.MiniPlayer
import app.zvuk.player.ui.NowPlayingScreen
import app.zvuk.player.ui.QueuePanel
import app.zvuk.player.ui.ReleaseScreen
import app.zvuk.player.ui.SearchScreen
import app.zvuk.player.ui.SettingsScreen
import app.zvuk.player.ui.chooseBackgroundImage
import app.zvuk.player.ui.loadMusic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class Tab(val label: String) {
    Home("Главная"),
    Search("Поиск"),
    Library("Любимое"),
    Settings("Настройки"),
}

@Composable
fun App() {
    var theme by remember { mutableStateOf(PlayerSettings.theme) }
    var accentRgb by remember { mutableStateOf(PlayerSettings.accentRgb) }
    val dark = when (theme) {
        ThemeMode.System -> isSystemInDarkTheme()
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }
    val seed = remember(accentRgb) { accentRgb?.let(::accentColor) ?: WindowsAccent.currentSeed() }

    ZvukTheme(darkTheme = dark, seed = seed) {
        val api = remember { ZvukApi() }
        val player = remember { PlayerController(emptyList(), api) }
        val scope = rememberCoroutineScope()
        val snackbar = remember { SnackbarHostState() }
        val tabStateHolder = rememberSaveableStateHolder()

        var tab by remember { mutableStateOf(Tab.Home) }
        var nowPlaying by remember { mutableStateOf(false) }
        var queueOpen by remember { mutableStateOf(false) }
        var loginOpen by remember { mutableStateOf(false) }
        var accountSession by remember { mutableStateOf<Boolean?>(null) }
        var signingOut by remember { mutableStateOf(false) }
        var wave by remember { mutableStateOf<Result<List<Track>>?>(null) }
        var recent by remember { mutableStateOf<Result<List<ListeningItem>>?>(null) }
        var refreshHome by remember { mutableStateOf(0) }
        var favorites by remember { mutableStateOf<FavoritePage?>(null) }
        var favoritesLoading by remember { mutableStateOf(false) }
        var favoritesFailed by remember { mutableStateOf(false) }
        var favoriteIds by remember { mutableStateOf<Set<String>?>(null) }
        var favoriteChanging by remember { mutableStateOf(false) }
        var favoritesJob by remember { mutableStateOf<Job?>(null) }
        var favoriteChangeJob by remember { mutableStateOf<Job?>(null) }
        var artist by remember { mutableStateOf<ArtistSummary?>(null) }
        var artistFromNowPlaying by remember { mutableStateOf(false) }
        var listeningItem by remember { mutableStateOf<ListeningItem?>(null) }
        var picks by remember { mutableStateOf(emptyList<Track>()) }
        var catalogMessage by remember { mutableStateOf("Загружаю треки из Звука…") }
        var backgroundImagePath by remember { mutableStateOf(CustomBackgroundStore.load()) }

        fun selectBackgroundImage() {
            val path = chooseBackgroundImage() ?: return
            CustomBackgroundStore.save(path)
            backgroundImagePath = path
        }

        fun clearBackgroundImage() {
            CustomBackgroundStore.save(null)
            backgroundImagePath = null
        }

        fun completeLogin() {
            accountSession = true
            loginOpen = false
            player.onAccountConnected()
            scope.launch { snackbar.showSnackbar("Аккаунт Звука подключён.") }
        }

        fun loadFavorites() {
            if (favoritesLoading || accountSession != true || signingOut) return
            val previous = favorites
            val cursor = previous?.nextCursor
            favoritesLoading = true
            favoritesFailed = false
            favoritesJob = scope.launch {
                try {
                    loadMusic { api.favorites(cursor) }.onSuccess { page ->
                        val tracks = if (cursor == null) page.tracks else previous?.tracks.orEmpty() + page.tracks
                        favorites = FavoritePage(tracks.distinctBy { it.id }, page.nextCursor)
                    }.onFailure { favoritesFailed = true }
                } finally {
                    favoritesLoading = false
                }
            }
        }

        fun toggleFavorite(track: Track) {
            val currentIds = favoriteIds ?: return
            if (favoriteChanging || favoritesLoading || signingOut) return
            val add = track.id !in currentIds
            favoriteChanging = true
            favoriteChangeJob = scope.launch {
                val result = try {
                    loadMusic { api.setFavorite(track.id, add) }
                } finally {
                    favoriteChanging = false
                }
                result.onSuccess { updated ->
                    favoriteIds = updated
                    if (favorites != null) {
                        favorites = null
                        loadFavorites()
                    }
                }.onFailure { error ->
                    snackbar.showSnackbar(error.message ?: "Не удалось обновить любимые треки.")
                }
            }
        }

        fun signOut() {
            if (accountSession != true || signingOut) return
            signingOut = true
            scope.launch {
                val result = try {
                    loadMusic(api::signOut)
                } finally {
                    signingOut = false
                }
                result.onSuccess {
                    favoritesJob?.cancel()
                    favoriteChangeJob?.cancel()
                    favorites = null
                    favoritesLoading = false
                    favoritesFailed = false
                    favoriteIds = null
                    favoriteChanging = false
                    wave = null
                    recent = null
                    artist = null
                    artistFromNowPlaying = false
                    listeningItem = null
                    nowPlaying = false
                    player.onAccountDisconnected()
                    accountSession = false
                    PlayerLog.event("account.signed_out")
                    snackbar.showSnackbar("Вы вышли из аккаунта Звука.")
                }.onFailure {
                    PlayerLog.event("account.sign_out_failed")
                    snackbar.showSnackbar("Не удалось выйти из аккаунта Звука.")
                }
            }
        }

        fun openRecent(item: ListeningItem) {
            when (item.kind) {
                ListeningKind.Artist -> artist = ArtistSummary(item.id, item.title, item.imageUrl)
                ListeningKind.Favorites -> tab = Tab.Library
                ListeningKind.Wave -> {
                    val tracks = wave?.getOrNull().orEmpty()
                    tracks.firstOrNull()?.let { player.play(it, tracks) }
                }
                else -> listeningItem = item
            }
        }

        LaunchedEffect(Unit) {
            PlayerLog.event("player.started")
            val restored = withContext(Dispatchers.IO) { api.restoreSession() }
            accountSession = restored
            if (restored) player.onAccountConnected()
            PlayerLog.event(if (restored) "account.restored" else "account.unconfirmed")
        }

        LaunchedEffect(accountSession) {
            if (accountSession != false) return@LaunchedEffect
            loadMusic { api.searchTracks("Кино", limit = 10) }
                .onSuccess {
                    picks = it
                    catalogMessage = "Звук не вернул треки. Попробуйте поиск."
                    if (it.isNotEmpty()) player.setInitialQueue(it)
                }.onFailure {
                    catalogMessage = it.message ?: "Не удалось загрузить подборку. Попробуйте поиск."
                    PlayerLog.event("catalog.failed")
                }
        }

        LaunchedEffect(accountSession, refreshHome) {
            if (accountSession != true) return@LaunchedEffect
            wave = null
            wave = loadMusic(api::personalWave).onSuccess { player.setInitialQueue(it) }
        }
        LaunchedEffect(accountSession, refreshHome) {
            if (accountSession != true) return@LaunchedEffect
            recent = null
            recent = loadMusic(api::recent)
        }
        LaunchedEffect(accountSession, nowPlaying) {
            if (accountSession == true && favoriteIds == null) {
                favoriteIds = loadMusic(api::favoriteIds).getOrNull()
            }
        }
        LaunchedEffect(accountSession, tab) {
            if (tab == Tab.Library && favorites == null) loadFavorites()
        }

        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            Row(Modifier.fillMaxSize()) {
                AppRail(
                    selected = tab,
                    onSelect = {
                        artist = null
                        artistFromNowPlaying = false
                        listeningItem = null
                        tab = it
                    },
                    accountSession = accountSession,
                    signingOut = signingOut,
                    onAccountClick = {
                        when (accountSession) {
                            true -> signOut()
                            false -> loginOpen = true
                            null -> Unit
                        }
                    },
                )
                Column(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        val selectedArtist = artist
                        val selectedRelease = listeningItem?.takeIf { it.kind == ListeningKind.Release }
                        if (selectedArtist != null) {
                            key(selectedArtist.id) {
                                ArtistScreen(
                                    api, selectedArtist,
                                    onBack = {
                                        artist = null
                                        nowPlaying = artistFromNowPlaying
                                        artistFromNowPlaying = false
                                    },
                                    onPlay = player::play,
                                )
                            }
                        } else if (selectedRelease != null) {
                            key(selectedRelease.id) {
                                ReleaseScreen(api, selectedRelease, onBack = { listeningItem = null }, onPlay = player::play)
                            }
                        } else {
                            tabStateHolder.SaveableStateProvider(tab.name) {
                                when (tab) {
                                    Tab.Home -> HomeScreen(
                                        accountSession, wave, recent, player.recentlyPlayed, picks, catalogMessage,
                                        onConnect = { loginOpen = true },
                                        onRefresh = { refreshHome++ },
                                        onPlay = player::play,
                                        onOpen = ::openRecent,
                                    )
                                    Tab.Search -> SearchScreen(api, player::play) { artist = it }
                                    Tab.Library -> LibraryScreen(
                                        accountSession, favorites, favoritesLoading, favoritesFailed,
                                        onConnect = { loginOpen = true },
                                        onLoad = ::loadFavorites,
                                        onPlay = player::play,
                                    )
                                    Tab.Settings -> SettingsScreen(
                                        theme = theme,
                                        onThemeChange = {
                                            theme = it
                                            PlayerSettings.theme = it
                                        },
                                        darkTheme = dark,
                                        accentRgb = accentRgb,
                                        onAccentChange = {
                                            accentRgb = it
                                            PlayerSettings.accentRgb = it
                                        },
                                        backgroundImagePath = backgroundImagePath,
                                        onChooseBackground = ::selectBackgroundImage,
                                        onClearBackground = ::clearBackgroundImage,
                                        player = player,
                                        onOpenAudioOutput = {
                                            scope.launch {
                                                val opened = withContext(Dispatchers.IO) { WindowsAudio.openVolumeMixer() }
                                                if (!opened) snackbar.showSnackbar("Не удалось открыть микшер громкости Windows.")
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                    MiniPlayer(
                        player = player,
                        onExpand = { nowPlaying = true },
                        onQueue = { queueOpen = true },
                    )
                }
            }

            if (loginOpen) {
                LoginOverlay(
                    api = api,
                    onClose = { loginOpen = false },
                    onSuccess = ::completeLogin,
                )
            }

            AnimatedVisibility(
                visible = nowPlaying,
                enter = fadeIn() + slideInVertically(initialOffsetY = { it }),
                exit = fadeOut() + slideOutVertically(targetOffsetY = { it }),
                modifier = Modifier.fillMaxSize(),
            ) {
                NowPlayingScreen(
                    api = api,
                    player = player,
                    onClose = { nowPlaying = false },
                    onQueue = { queueOpen = true },
                    onArtist = {
                        artistFromNowPlaying = true
                        artist = it
                        nowPlaying = false
                    },
                    favorite = if (player.hasTrack) favoriteIds?.contains(player.current.id) else null,
                    onFavorite = if (favoriteChanging || favoritesLoading) null else ({ toggleFavorite(player.current) }),
                    backgroundImagePath = backgroundImagePath,
                )
            }

            AnimatedVisibility(
                visible = queueOpen,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.fillMaxSize(),
            ) {
                QueuePanel(player = player, onClose = { queueOpen = false })
            }

            SnackbarHost(
                hostState = snackbar,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 104.dp),
            )

            val entry = listeningItem
            when {
                entry != null && entry.kind != ListeningKind.Release -> ListeningDialog(
                    api, entry, onDismiss = { listeningItem = null },
                    onPlay = { track, tracks ->
                        player.play(track, tracks)
                        listeningItem = null
                    },
                )
            }
        }
    }
}

@Composable
private fun AppRail(
    selected: Tab,
    onSelect: (Tab) -> Unit,
    accountSession: Boolean?,
    signingOut: Boolean,
    onAccountClick: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxHeight().width(104.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxHeight().padding(vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Image(
                painter = painterResource(APP_LOGO),
                contentDescription = APP_NAME,
                modifier = Modifier.size(48.dp),
            )
            Spacer(Modifier.height(28.dp))
            RailItem(Tab.Home, Icons.Rounded.Home, selected, onSelect)
            Spacer(Modifier.height(6.dp))
            RailItem(Tab.Search, Icons.Rounded.Search, selected, onSelect)
            Spacer(Modifier.height(6.dp))
            RailItem(Tab.Library, Icons.Rounded.LibraryMusic, selected, onSelect)
            Spacer(Modifier.height(6.dp))
            RailItem(Tab.Settings, Icons.Rounded.Settings, selected, onSelect)
            Spacer(Modifier.weight(1f))
            val signedIn = accountSession == true
            IconButton(onClick = onAccountClick, enabled = accountSession != null && !signingOut) {
                Icon(
                    imageVector = if (signedIn) Icons.AutoMirrored.Rounded.Logout else Icons.AutoMirrored.Rounded.Login,
                    contentDescription = if (signedIn) "Выйти из аккаунта Звука" else "Войти в Звук",
                )
            }
            Text(
                text = when {
                    signingOut -> "Выходим…"
                    signedIn -> "Выйти"
                    else -> "Войти"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun RailItem(
    tab: Tab,
    icon: ImageVector,
    selected: Tab,
    onSelect: (Tab) -> Unit,
) {
    val active = tab == selected
    Surface(
        onClick = { onSelect(tab) },
        color = if (active) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp),
    ) {
        Column(
            modifier = Modifier.padding(vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = tab.label,
                tint = if (active) {
                    MaterialTheme.colorScheme.onSecondaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = tab.label,
                style = MaterialTheme.typography.labelSmall,
                color = if (active) {
                    MaterialTheme.colorScheme.onSecondaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }
    }
}
