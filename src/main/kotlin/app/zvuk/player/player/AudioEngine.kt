package app.zvuk.player.player

import javafx.application.Platform
import javafx.scene.media.Media
import javafx.scene.media.MediaPlayer
import javafx.scene.media.MediaException
import app.zvuk.player.PlayerLog
import java.util.concurrent.atomic.AtomicLong
import javax.swing.SwingUtilities

class AudioEngine(
    private val onPosition: (Long) -> Unit,
    private val onDuration: (Long) -> Unit,
    private val onPlayingChanged: (Boolean) -> Unit,
    private val onEnded: () -> Unit,
    private val onError: (String) -> Unit,
) {
    private var mediaPlayer: MediaPlayer? = null
    private val generation = AtomicLong()
    @Volatile
    private var volumeValue = 0.8
    @Volatile
    private var equalizerSettings = EqualizerSettings()

    init {
        try {
            Platform.startup { Platform.setImplicitExit(false) }
        } catch (_: IllegalStateException) {
            onFx { Platform.setImplicitExit(false) }
        }
    }

    fun load(url: String, autoPlay: Boolean) {
        val request = generation.incrementAndGet()
        onFx {
            if (generation.get() != request) return@onFx
            disposeCurrent()
            val player = try {
                MediaPlayer(Media(url))
            } catch (error: Exception) {
                reportFailure(request, error)
                return@onFx
            }
            mediaPlayer = player
            player.volume = volumeValue
            if (equalizerSettings.enabled) applyEqualizer(player)
            val reportDuration = Runnable {
                val duration = player.totalDuration.toMillis()
                if (duration.isFinite() && duration >= 1.0) {
                    publish(request) { onDuration(duration.toLong()) }
                }
            }
            player.setOnReady(reportDuration)
            player.setOnPlaying {
                PlayerLog.event("audio.playing")
                publish(request) { onPlayingChanged(true) }
            }
            player.setOnPaused { publish(request) { onPlayingChanged(false) } }
            player.setOnStopped { publish(request) { onPlayingChanged(false) } }
            player.setOnEndOfMedia {
                publish(request) {
                    onPlayingChanged(false)
                    onEnded()
                }
            }
            var reportedError = false
            val reportError: (Exception?) -> Unit = { error ->
                if (!reportedError) {
                    reportedError = true
                    reportFailure(request, error)
                }
            }
            player.setOnError { reportError(player.error) }
            player.media.setOnError { reportError(player.media.error) }
            (player.error ?: player.media.error)?.let(reportError)
            player.currentTimeProperty().addListener { _, _, value ->
                val position = value.toMillis().toLong()
                publish(request) { onPosition(position) }
            }
            if (player.status == MediaPlayer.Status.READY) reportDuration.run()
            player.isAutoPlay = autoPlay
        }
    }

    fun play() {
        onFx { mediaPlayer?.play() }
    }

    private fun reportFailure(request: Long, error: Exception?) {
        val reason = (error as? MediaException)?.type?.name ?: "UNKNOWN"
        publish(request) {
            PlayerLog.event("audio.failed.$reason")
            onPlayingChanged(false)
            onError("Не удалось воспроизвести аудио ($reason).")
        }
    }

    private fun publish(request: Long, callback: () -> Unit) {
        SwingUtilities.invokeLater {
            if (generation.get() == request) callback()
        }
    }

    fun pause() {
        onFx { mediaPlayer?.pause() }
    }

    fun clear() {
        val request = generation.incrementAndGet()
        onFx {
            if (generation.get() == request) disposeCurrent()
        }
    }

    fun seekTo(ms: Long) {
        val request = generation.get()
        onFx {
            if (generation.get() == request) mediaPlayer?.seek(javafx.util.Duration.millis(ms.toDouble()))
        }
    }

    fun setVolume(value: Float) {
        volumeValue = value.coerceIn(0f, 1f).toDouble()
        onFx { mediaPlayer?.volume = volumeValue }
    }

    internal fun setEqualizer(settings: EqualizerSettings) {
        equalizerSettings = settings
        onFx { mediaPlayer?.let(::applyEqualizer) }
    }

    private fun applyEqualizer(player: MediaPlayer) {
        val settings = equalizerSettings
        val equalizer = player.audioEqualizer ?: return
        if (settings.enabled) {
            equalizer.bands.forEach { band ->
                val index = equalizerFrequencies.indexOf(band.centerFrequency.toInt())
                band.gain = settings.gains.getOrNull(index)?.toDouble() ?: 0.0
            }
        }
        equalizer.isEnabled = settings.enabled
    }

    private fun disposeCurrent() {
        mediaPlayer?.let { player ->
            player.setOnEndOfMedia(null)
            player.setOnError(null)
            player.media.setOnError(null)
            player.stop()
            player.dispose()
        }
        mediaPlayer = null
    }

    private fun onFx(block: () -> Unit) {
        if (Platform.isFxApplicationThread()) block() else Platform.runLater(block)
    }
}
