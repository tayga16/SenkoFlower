package app.zvuk.player.api

import com.google.gson.Gson
import com.sun.jna.platform.win32.Crypt32Util
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.util.Base64
import java.util.UUID
import java.util.prefs.Preferences

internal object SessionStore {
    private const val LEGACY_KEY = "authToken"
    private val preferences = Preferences.userNodeForPackage(SessionStore::class.java)
    private val file = Path.of(
        System.getenv("LOCALAPPDATA") ?: System.getProperty("user.home"),
        "ZvukPlayer", "session.dpapi",
    )
    private val gson = Gson()

    val deviceId: String by lazy {
        val directory = Files.createDirectories(file.parent)
        val target = directory.resolve("device-id")
        FileChannel.open(directory.resolve("device-id.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE)
            .use { channel ->
                channel.lock().use {
                    val stored = if (Files.exists(target)) Files.readString(target).trim() else ""
                    runCatching { UUID.fromString(stored).toString() }.getOrElse {
                        val id = UUID.randomUUID().toString()
                        val temp = Files.createTempFile(directory, "device-id-", ".tmp")
                        try {
                            Files.writeString(temp, id)
                            Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                        } finally {
                            Files.deleteIfExists(temp)
                        }
                        id
                    }
                }
            }
    }

    fun load(): BrowserSession? = runCatching {
        if (Files.exists(file)) {
            val decoded = Crypt32Util.cryptUnprotectData(Files.readAllBytes(file))
            gson.fromJson(decoded.toString(Charsets.UTF_8), BrowserSession::class.java)
        } else {
            preferences.get(LEGACY_KEY, null)?.let { encoded ->
                val token = Crypt32Util.cryptUnprotectData(Base64.getDecoder().decode(encoded))
                    .toString(Charsets.UTF_8)
                BrowserSession(token = token)
            }
        }
    }.getOrNull()

    fun save(session: BrowserSession?) {
        if (session == null) {
            preferences.remove(LEGACY_KEY)
            preferences.flush()
            Files.deleteIfExists(file)
            return
        }
        val encrypted = Crypt32Util.cryptProtectData(gson.toJson(session).toByteArray(Charsets.UTF_8))
        Files.createDirectories(file.parent)
        val temp = Files.createTempFile(file.parent, "session-", ".tmp")
        try {
            Files.write(temp, encrypted)
            Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(temp)
        }
        preferences.remove(LEGACY_KEY)
        preferences.flush()
    }
}
