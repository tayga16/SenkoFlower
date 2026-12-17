package app.zvuk.player

import app.zvuk.player.player.EqualizerSettings
import app.zvuk.player.player.equalizerFrequencies
import app.zvuk.player.player.equalizerGainRange
import app.zvuk.player.player.flatEqualizerGains
import java.util.prefs.Preferences

internal enum class ThemeMode(val label: String) {
    System("Как в Windows"),
    Light("Светлая"),
    Dark("Тёмная"),
}

internal object PlayerSettings {
    private val preferences = Preferences.userNodeForPackage(PlayerSettings::class.java)

    var theme: ThemeMode
        get() {
            val saved = preferences.get("theme", null)
            return ThemeMode.entries.firstOrNull { it.name == saved } ?: ThemeMode.Dark
        }
        set(value) { preferences.put("theme", value.name) }

    var accentRgb: Int?
        get() = preferences.getInt("accentRgb", -1).takeIf { it in 0..0xFFFFFF }
        set(value) {
            if (value == null) preferences.remove("accentRgb")
            else preferences.putInt("accentRgb", value)
        }

    var volume: Float
        get() = preferences.getFloat("volume", 0.8f).takeIf(Float::isFinite)?.coerceIn(0f, 1f) ?: 0.8f
        set(value) { preferences.putFloat("volume", value) }

    var equalizer: EqualizerSettings
        get() {
            val saved = preferences.get("equalizer", "").split(',')
            val gains = saved.drop(1).mapNotNull { it.toIntOrNull()?.coerceIn(equalizerGainRange) }
            return EqualizerSettings(
                enabled = saved.first() == "1",
                gains = gains.takeIf { saved.size == equalizerFrequencies.size + 1 && it.size == equalizerFrequencies.size }
                    ?: flatEqualizerGains,
            )
        }
        set(value) {
            val enabled = if (value.enabled) "1" else "0"
            preferences.put("equalizer", (listOf(enabled) + value.gains).joinToString(","))
        }
}
