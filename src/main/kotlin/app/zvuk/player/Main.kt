package app.zvuk.player

import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import java.awt.Dimension

internal const val APP_NAME = "Project: Senko Flower"
internal const val APP_LOGO = "senko-flower.svg"

fun main() = application {
    val state = rememberWindowState(width = 1280.dp, height = 820.dp)
    Window(
        onCloseRequest = ::exitApplication,
        title = APP_NAME,
        icon = painterResource(APP_LOGO),
        state = state,
    ) {
        window.minimumSize = Dimension(1000, 640)
        App()
    }
}
