package app.zvuk.player

import java.io.File
import java.time.Instant

internal object PlayerLog {
    val file = File(System.getenv("LOCALAPPDATA") ?: System.getProperty("user.home"), "ZvukPlayer/player.log")

    @Synchronized
    fun event(stage: String) {
        runCatching {
            file.parentFile.mkdirs()
            val line = "${Instant.now()} $stage\n"
            if (file.length() > 256_000) file.writeText(line) else file.appendText(line)
        }
    }
}
