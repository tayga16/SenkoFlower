package app.zvuk.player.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import app.zvuk.player.player.EqualizerSettings
import app.zvuk.player.player.PlayerController
import app.zvuk.player.player.equalizerFrequencies
import app.zvuk.player.player.equalizerGainRange
import app.zvuk.player.player.flatEqualizerGains
import kotlin.math.roundToInt

private val equalizerPresets = listOf(
    "Ровный" to flatEqualizerGains,
    "Бас" to listOf(5, 5, 4, 2, 0, 0, 0, 0, 0, 0),
    "Вокал" to listOf(-3, -2, -1, 0, 2, 3, 4, 2, 0, -1),
    "Высокие" to listOf(0, 0, 0, 0, 0, 0, 1, 3, 4, 4),
)

@Composable
internal fun EqualizerSettingsButton(player: PlayerController) {
    var open by remember { mutableStateOf(false) }
    val settings = player.equalizer
    val preset = equalizerPresets.firstOrNull { it.second == settings.gains }?.first ?: "Вручную"
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedButton(onClick = { open = true }) { Text("Эквалайзер") }
        Text(if (settings.enabled) preset else "Выключен", style = MaterialTheme.typography.labelLarge)
    }
    if (open) EqualizerDialog(player, preset) { open = false }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EqualizerDialog(player: PlayerController, preset: String, onClose: () -> Unit) {
    val settings = player.equalizer
    var presetsOpen by remember { mutableStateOf(false) }
    BasicAlertDialog(
        onDismissRequest = onClose,
        modifier = Modifier.widthIn(max = 780.dp).fillMaxWidth(0.94f),
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text("Эквалайзер", style = MaterialTheme.typography.headlineSmall)
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Пресет", style = MaterialTheme.typography.labelLarge)
                        Box {
                            OutlinedButton(onClick = { presetsOpen = true }) { Text("$preset ▾") }
                            DropdownMenu(expanded = presetsOpen, onDismissRequest = { presetsOpen = false }) {
                                equalizerPresets.forEach { (name, gains) ->
                                    DropdownMenuItem(
                                        text = { Text(name) },
                                        onClick = {
                                            player.changeEqualizer(settings.copy(enabled = true, gains = gains))
                                            presetsOpen = false
                                        },
                                    )
                                }
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (settings.enabled) "Включён" else "Выключен", style = MaterialTheme.typography.labelLarge)
                        Switch(
                            checked = settings.enabled,
                            onCheckedChange = { player.changeEqualizer(settings.copy(enabled = it)) },
                            modifier = Modifier.semantics { contentDescription = "Эквалайзер" },
                        )
                    }
                }
                EqualizerBands(settings) { index, gain ->
                    val current = player.equalizer
                    val gains = current.gains.toMutableList()
                    gains[index] = gain
                    player.changeEqualizer(current.copy(gains = gains))
                }
                TextButton(onClick = onClose, modifier = Modifier.align(Alignment.End)) { Text("Готово") }
            }
        }
    }
}

@Composable
private fun EqualizerBands(settings: EqualizerSettings, onGainChange: (Int, Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val axisWidth = 34.dp
    val lineColor = colors.outlineVariant
    val zeroColor = colors.outline
    val caption = MaterialTheme.typography.labelMedium
    Column(
        modifier = Modifier.fillMaxWidth().background(colors.surfaceContainerLow, MaterialTheme.shapes.large)
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("дБ", Modifier.width(axisWidth), color = colors.onSurfaceVariant, style = caption)
            settings.gains.forEach { gain ->
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Text(if (gain > 0) "+$gain" else "$gain", color = colors.onSurfaceVariant, style = caption)
                }
            }
        }
        Row(Modifier.fillMaxWidth().height(184.dp)) {
            Box(Modifier.width(axisWidth).fillMaxHeight()) {
                Text("+${equalizerGainRange.last}", Modifier.align(Alignment.TopStart), style = caption)
                Text("0", Modifier.align(Alignment.CenterStart), style = caption)
                Text("${equalizerGainRange.first}", Modifier.align(Alignment.BottomStart), style = caption)
            }
            Row(
                Modifier.weight(1f).fillMaxHeight().drawBehind {
                    val inset = 8.dp.toPx()
                    drawLine(lineColor, Offset(0f, inset), Offset(size.width, inset))
                    drawLine(zeroColor, Offset(0f, center.y), Offset(size.width, center.y))
                    drawLine(lineColor, Offset(0f, size.height - inset), Offset(size.width, size.height - inset))
                },
            ) {
                equalizerFrequencies.forEachIndexed { index, frequency ->
                    val label = if (frequency < 1000) "$frequency Гц" else "${frequency / 1000} кГц"
                    Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                        VerticalGainSlider(settings.gains[index], settings.enabled, label) { onGainChange(index, it) }
                    }
                }
            }
        }
        Row {
            Text("Гц", Modifier.width(axisWidth), color = colors.onSurfaceVariant, style = caption)
            equalizerFrequencies.forEach { frequency ->
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Text(if (frequency < 1000) "$frequency" else "${frequency / 1000}к", style = caption)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VerticalGainSlider(gain: Int, enabled: Boolean, label: String, onChange: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Slider(
        value = gain.toFloat(),
        onValueChange = { onChange(it.roundToInt().coerceIn(equalizerGainRange)) },
        enabled = enabled,
        valueRange = equalizerGainRange.first.toFloat()..equalizerGainRange.last.toFloat(),
        modifier = Modifier.width(44.dp).fillMaxHeight()
            .layout { measurable, constraints ->
                // This Material slider is horizontal. Swap its dimensions before rotating it.
                val slider = measurable.measure(Constraints.fixed(constraints.maxHeight, constraints.maxWidth))
                val shift = (slider.width - slider.height) / 2
                layout(slider.height, slider.width) { slider.place(-shift, shift) }
            }
            .rotate(-90f)
            .semantics { contentDescription = label },
        track = {
            Canvas(Modifier.fillMaxWidth().height(4.dp)) {
                drawLine(colors.outlineVariant, Offset(0f, center.y), Offset(size.width, center.y), size.height, StrokeCap.Round)
                if (enabled && gain != 0) {
                    val fraction = (gain - equalizerGainRange.first).toFloat() /
                        (equalizerGainRange.last - equalizerGainRange.first)
                    drawLine(colors.primary, center, Offset(size.width * fraction, center.y), size.height, StrokeCap.Round)
                }
            }
        },
    )
}
