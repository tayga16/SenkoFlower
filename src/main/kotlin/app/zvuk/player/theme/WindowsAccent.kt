package app.zvuk.player.theme

import androidx.compose.ui.graphics.Color
import com.sun.jna.platform.win32.Advapi32Util
import com.sun.jna.platform.win32.WinReg

object WindowsAccent {
    private const val DWM_KEY = "Software\\Microsoft\\Windows\\DWM"
    private const val DWM_VALUE = "ColorizationColor"
    private val fallback = Color(0xFF3D5AFE)

    fun currentSeed(): Color {
        val argb = runCatching {
            Advapi32Util.registryGetIntValue(WinReg.HKEY_CURRENT_USER, DWM_KEY, DWM_VALUE)
        }.getOrNull() ?: return fallback

        val rgb = argb and 0xFFFFFF
        val hsb = java.awt.Color.RGBtoHSB(
            (rgb shr 16) and 0xFF,
            (rgb shr 8) and 0xFF,
            rgb and 0xFF,
            null,
        )
        val isTooGray = hsb[1] < 0.12f
        val isTooDark = hsb[2] < 0.10f
        if (isTooGray || isTooDark) return fallback
        return Color(0xFF000000.toInt() or rgb)
    }
}