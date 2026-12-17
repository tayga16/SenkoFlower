package app.zvuk.player.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import kotlin.math.abs

internal fun accentColor(rgb: Int): Color = Color(0xFF000000.toInt() or rgb)

private class TonalPalette(private val hue: Float, private val chroma: Float) {
    fun tone(tone: Int): Color {
        val lightness = (tone / 100f).coerceIn(0f, 1f)
        val falloff = 1f - abs(lightness - 0.5f) * 0.7f
        val saturation = (chroma * falloff).coerceIn(0f, 0.92f)
        val h = ((hue % 360f) + 360f) % 360f
        if (saturation == 0f || lightness == 0f || lightness == 1f) {
            return Color.hsl(h, saturation, lightness)
        }

        // Give every hue the same luminance at a given tone to preserve text contrast.
        val target = Color.hsl(0f, 0f, lightness).luminance()
        var lower = 0f
        var upper = 1f
        repeat(12) {
            val middle = (lower + upper) / 2f
            if (Color.hsl(h, saturation, middle).luminance() < target) lower = middle
            else upper = middle
        }
        return Color.hsl(h, saturation, (lower + upper) / 2f)
    }
}

private fun hsb(seed: Color): FloatArray {
    val argb = seed.toArgb()
    return java.awt.Color.RGBtoHSB(
        (argb shr 16) and 0xFF,
        (argb shr 8) and 0xFF,
        argb and 0xFF,
        null,
    )
}

private class Families(seed: Color) {
    private val seedHsb = hsb(seed)
    private val hue = seedHsb[0] * 360f
    private val chroma = seedHsb[1].coerceAtMost(0.85f)
    private val neutralTint = (chroma / 0.35f).coerceAtMost(1f)

    val primary = TonalPalette(hue, chroma * 0.85f)
    val secondary = TonalPalette(hue, chroma * 0.32f)
    val tertiary = TonalPalette(hue + 62f, chroma * 0.55f)
    val neutral = TonalPalette(hue, 0.025f * neutralTint)
    val neutralVariant = TonalPalette(hue, 0.07f * neutralTint)
    val error = TonalPalette(4f, 0.65f)
}

fun darkScheme(seed: Color): ColorScheme {
    val f = Families(seed)
    return darkColorScheme(
        primary = f.primary.tone(80),
        onPrimary = f.primary.tone(20),
        primaryContainer = f.primary.tone(30),
        onPrimaryContainer = f.primary.tone(90),
        inversePrimary = f.primary.tone(40),
        secondary = f.secondary.tone(80),
        onSecondary = f.secondary.tone(20),
        secondaryContainer = f.secondary.tone(30),
        onSecondaryContainer = f.secondary.tone(90),
        tertiary = f.tertiary.tone(80),
        onTertiary = f.tertiary.tone(20),
        tertiaryContainer = f.tertiary.tone(30),
        onTertiaryContainer = f.tertiary.tone(90),
        background = f.neutral.tone(6),
        onBackground = f.neutral.tone(90),
        surface = f.neutral.tone(6),
        onSurface = f.neutral.tone(90),
        surfaceVariant = f.neutralVariant.tone(30),
        onSurfaceVariant = f.neutralVariant.tone(80),
        surfaceTint = f.primary.tone(80),
        inverseSurface = f.neutral.tone(90),
        inverseOnSurface = f.neutral.tone(20),
        error = f.error.tone(80),
        onError = f.error.tone(20),
        errorContainer = f.error.tone(30),
        onErrorContainer = f.error.tone(90),
        outline = f.neutralVariant.tone(60),
        outlineVariant = f.neutralVariant.tone(30),
        scrim = Color.Black,
        surfaceBright = f.neutral.tone(24),
        surfaceDim = f.neutral.tone(6),
        surfaceContainerLowest = f.neutral.tone(4),
        surfaceContainerLow = f.neutral.tone(10),
        surfaceContainer = f.neutral.tone(12),
        surfaceContainerHigh = f.neutral.tone(17),
        surfaceContainerHighest = f.neutral.tone(22),
    )
}

fun lightScheme(seed: Color): ColorScheme {
    val f = Families(seed)
    return lightColorScheme(
        primary = f.primary.tone(40),
        onPrimary = f.primary.tone(100),
        primaryContainer = f.primary.tone(90),
        onPrimaryContainer = f.primary.tone(10),
        inversePrimary = f.primary.tone(80),
        secondary = f.secondary.tone(40),
        onSecondary = f.secondary.tone(100),
        secondaryContainer = f.secondary.tone(90),
        onSecondaryContainer = f.secondary.tone(10),
        tertiary = f.tertiary.tone(40),
        onTertiary = f.tertiary.tone(100),
        tertiaryContainer = f.tertiary.tone(90),
        onTertiaryContainer = f.tertiary.tone(10),
        background = f.neutral.tone(98),
        onBackground = f.neutral.tone(10),
        surface = f.neutral.tone(98),
        onSurface = f.neutral.tone(10),
        surfaceVariant = f.neutralVariant.tone(90),
        onSurfaceVariant = f.neutralVariant.tone(30),
        surfaceTint = f.primary.tone(40),
        inverseSurface = f.neutral.tone(20),
        inverseOnSurface = f.neutral.tone(95),
        error = f.error.tone(40),
        onError = f.error.tone(100),
        errorContainer = f.error.tone(90),
        onErrorContainer = f.error.tone(10),
        outline = f.neutralVariant.tone(50),
        outlineVariant = f.neutralVariant.tone(80),
        scrim = Color.Black,
        surfaceBright = f.neutral.tone(98),
        surfaceDim = f.neutral.tone(87),
        surfaceContainerLowest = f.neutral.tone(100),
        surfaceContainerLow = f.neutral.tone(96),
        surfaceContainer = f.neutral.tone(94),
        surfaceContainerHigh = f.neutral.tone(92),
        surfaceContainerHighest = f.neutral.tone(90),
    )
}
