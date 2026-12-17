package app.zvuk.player.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import app.zvuk.player.api.DeviceLimitExceeded
import app.zvuk.player.api.ZvukApi
import app.zvuk.player.PlayerLog
import app.zvuk.player.PlayerSettings
import app.zvuk.player.model.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class PlayerController(
    initialQueue: List<Track>,
    private val api: ZvukApi,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var requestId = 0L
    private var loadedTrackId: String? = null
    private var originalQueue = initialQueue.ifEmpty { listOf(PLACEHOLDER) }
    private var shuffledOrder: List<Int>? = null

    var queue by mutableStateOf(originalQueue)
        private set

    var shuffleEnabled by mutableStateOf(false)
        private set

    var recentlyPlayed by mutableStateOf(emptyList<Track>())
        private set

    var index by mutableStateOf(0)
        private set
    var isPlaying by mutableStateOf(false)
        private set
    var isLoading by mutableStateOf(false)
        private set
    var positionMs by mutableStateOf(0L)
        private set
    var durationMs by mutableStateOf(initialQueue.firstOrNull()?.durationMs ?: 1L)
        private set
    var canSeek by mutableStateOf(false)
        private set
    var volume by mutableStateOf(PlayerSettings.volume)
        private set
    internal var equalizer by mutableStateOf(PlayerSettings.equalizer)
        private set
    var isPreview by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var statusMessage by mutableStateOf<String?>(null)
        private set

    val current: Track
        get() = queue[index.coerceIn(0, queue.lastIndex)]

    val hasTrack: Boolean
        get() = current != PLACEHOLDER

    private var engine: AudioEngine? = null

    private fun createAudioEngine() = AudioEngine(
        onPosition = { positionMs = it },
        onDuration = {
            durationMs = it
            canSeek = true
        },
        onPlayingChanged = { playing ->
            isPlaying = playing
            if (playing) {
                isLoading = false
                scope.launch(Dispatchers.IO) {
                    runCatching(WindowsAudio::reapplyOutput).onFailure { PlayerLog.event("audio.output.failed") }
                }
                if (recentlyPlayed.firstOrNull()?.id != current.id) {
                    recentlyPlayed = (listOf(current) + recentlyPlayed.filterNot { it.id == current.id }).take(16)
                }
            }
        },
        onEnded = { handleEnded() },
        onError = { message ->
            loadedTrackId = null
            isLoading = false
            isPlaying = false
            canSeek = false
            error = message
        },
    )

    fun setInitialQueue(tracks: List<Track>) {
        if (current == PLACEHOLDER && tracks.isNotEmpty()) {
            replaceQueue(tracks, selected = 0)
            durationMs = current.durationMs.coerceAtLeast(1L)
        }
    }

    fun play(track: Track, tracks: List<Track> = originalQueue) {
        val selected = tracks.indexOfFirst { it.id == track.id }
        replaceQueue(if (selected >= 0) tracks else listOf(track), selected.coerceAtLeast(0))
        loadCurrent()
    }

    fun setShuffle(enabled: Boolean) {
        if (enabled == shuffleEnabled) return
        val selected = shuffledOrder?.get(index) ?: index
        shuffleEnabled = enabled
        updateQueueOrder(selected)
    }

    private fun replaceQueue(tracks: List<Track>, selected: Int) {
        originalQueue = tracks
        updateQueueOrder(selected)
    }

    private fun updateQueueOrder(selected: Int) {
        val order = if (shuffleEnabled && originalQueue.size > 1) {
            listOf(selected) + originalQueue.indices.filter { it != selected }.shuffled()
        } else {
            null
        }
        shuffledOrder = order
        queue = order?.map(originalQueue::get) ?: originalQueue
        index = if (order != null) 0 else selected
    }

    fun playAt(position: Int) {
        index = position.coerceIn(0, queue.lastIndex)
        loadCurrent()
    }

    fun toggle() {
        if (isLoading) return
        if (isPlaying) {
            engine?.pause()
            return
        }
        if (loadedTrackId != current.id) {
            loadCurrent()
        } else {
            error = null
            if (positionMs >= durationMs) seekTo(0L)
            engine?.play()
        }
    }

    fun next() {
        if (queue.size > 1) playAt((index + 1) % queue.size)
    }

    fun previous() {
        if (queue.size > 1) playAt((index - 1 + queue.size) % queue.size)
    }

    fun seekTo(ms: Long) {
        if (!canSeek) return
        positionMs = ms.coerceIn(0L, durationMs)
        engine?.seekTo(positionMs)
    }

    fun changeVolume(value: Float) {
        volume = value.coerceIn(0f, 1f)
        engine?.setVolume(volume)
        PlayerSettings.volume = volume
    }

    internal fun changeEqualizer(settings: EqualizerSettings) {
        if (settings == equalizer) return
        equalizer = settings
        engine?.setEqualizer(settings)
        PlayerSettings.equalizer = settings
    }

    fun onAccountConnected() {
        if (requestId > 0 && (isPreview || isLoading || error != null)) loadCurrent()
    }

    fun onAccountDisconnected() {
        replaceQueue(listOf(PLACEHOLDER), selected = 0)
        recentlyPlayed = emptyList()
        resetPlayback()
    }

    private fun loadCurrent() {
        if (current == PLACEHOLDER) {
            error = "Выберите трек в поиске."
            return
        }
        if (current.id.startsWith("demo-")) {
            error = "Это демо-карточка. Открой поиск и выбери реальный трек Звука."
            isPlaying = false
            return
        }
        val track = current
        resetPlayback()
        val request = requestId
        isLoading = true

        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) { api.streamFor(track.id) }
            }.onSuccess { stream ->
                if (request != requestId) return@onSuccess
                isPreview = stream.isPreview
                PlayerLog.event(if (stream.isPreview) "stream.preview" else "stream.full")
                statusMessage = if (stream.isPreview) "Доступно 30-секундное превью" else null
                loadedTrackId = track.id
                val playback = engine ?: createAudioEngine().also {
                    it.setEqualizer(equalizer)
                    engine = it
                }
                playback.setVolume(volume)
                playback.load(stream.url, autoPlay = true)
            }.onFailure { throwable ->
                if (request != requestId) return@onFailure
                PlayerLog.event(if (throwable is DeviceLimitExceeded) "stream.device_limit" else "stream.failed")
                isLoading = false
                isPlaying = false
                error = throwable.message ?: "Не удалось получить поток"
            }
        }
    }

    private fun resetPlayback() {
        requestId++
        engine?.clear()
        loadedTrackId = null
        error = null
        statusMessage = null
        isPreview = false
        isLoading = false
        isPlaying = false
        canSeek = false
        positionMs = 0L
        durationMs = current.durationMs.coerceAtLeast(1L)
    }

    private fun handleEnded() {
        if (queue.size <= 1) {
            isPlaying = false
            positionMs = durationMs
        } else {
            next()
        }
    }

    private companion object {
        val PLACEHOLDER = Track(
            id = "placeholder",
            title = "Ничего не играет",
            artist = "Открой поиск",
            album = "",
            durationMs = 1L,
            accent = Color(0xFF4C6FFF),
        )
    }
}
