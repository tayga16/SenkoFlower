package app.zvuk.player.player

internal val equalizerFrequencies = listOf(32, 64, 125, 250, 500, 1000, 2000, 4000, 8000, 16000)
internal val equalizerGainRange = -12..12
internal val flatEqualizerGains = List(equalizerFrequencies.size) { 0 }

internal data class EqualizerSettings(
    val enabled: Boolean = false,
    val gains: List<Int> = flatEqualizerGains,
)
