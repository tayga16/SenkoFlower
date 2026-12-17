package app.zvuk.player.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import app.zvuk.player.theme.WindowsAccent
import app.zvuk.player.theme.ZvukTheme
import app.zvuk.player.theme.accentColor
import app.zvuk.player.theme.darkScheme
import app.zvuk.player.theme.lightScheme
import kotlin.math.roundToInt

private val accentPresets = listOf(
    "Розовый" to 0xD85890,
    "Красный" to 0xE11937,
    "Оранжевый" to 0xEF8936,
    "Зелёный" to 0x49A96B,
    "Синий" to 0x4D82E7,
    "Фиолетовый" to 0x8B5CF6,
)

@Composable
internal fun AccentColorPicker(darkTheme: Boolean, accentRgb: Int?, onAccentChange: (Int?) -> Unit) {
    var editorOpen by remember { mutableStateOf(false) }
    val activeName = when (accentRgb) {
        null -> "Цвет Windows"
        else -> accentPresets.firstOrNull { it.second == accentRgb }?.first ?: hexColor(accentRgb)
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Акцентный цвет", style = MaterialTheme.typography.titleLarge)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = { editorOpen = true }) { Text("Палитра цветов") }
            PaletteMark(MaterialTheme.colorScheme, Modifier.size(24.dp))
            Text(activeName, style = MaterialTheme.typography.labelLarge)
        }
    }

    if (editorOpen) {
        AccentPaletteDialog(
            darkTheme = darkTheme,
            accentRgb = accentRgb,
            onDismiss = { editorOpen = false },
            onApply = {
                onAccentChange(it)
                editorOpen = false
            },
        )
    }
}

@Composable
private fun AccentPaletteDialog(
    darkTheme: Boolean,
    accentRgb: Int?,
    onDismiss: () -> Unit,
    onApply: (Int?) -> Unit,
) {
    val windowsSeed = remember { WindowsAccent.currentSeed() }
    val windowsRgb = windowsSeed.toArgb() and 0xFFFFFF
    var draft by remember { mutableStateOf(accentRgb) }
    var custom by remember { mutableStateOf(accentRgb != null && accentPresets.none { it.second == accentRgb }) }
    var hex by remember { mutableStateOf(hexColor(accentRgb ?: windowsRgb)) }
    var hsv by remember { mutableStateOf(AccentHsv.fromRgb(accentRgb ?: windowsRgb)) }

    fun selectPreset(rgb: Int?) {
        draft = rgb
        hsv = AccentHsv.fromRgb(rgb ?: windowsRgb)
        hex = hexColor(rgb ?: windowsRgb)
    }

    fun editColor(color: AccentHsv) {
        val rgb = color.rgb()
        draft = rgb
        hsv = color
        hex = hexColor(rgb)
    }

    val invalidHex = custom && parseHex(hex) == null
    ZvukTheme(darkTheme = darkTheme, seed = draft?.let(::accentColor) ?: windowsSeed) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Палитра цветов") },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    PalettePreview(MaterialTheme.colorScheme)
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        SegmentedButton(
                            selected = !custom,
                            onClick = { custom = false },
                            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                        ) { Text("Готовые цвета") }
                        SegmentedButton(
                            selected = custom,
                            onClick = { custom = true },
                            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                        ) { Text("Свой цвет") }
                    }
                    if (custom) {
                        ColorPlane(hsv) { saturation, brightness ->
                            editColor(hsv.copy(saturation = saturation, brightness = brightness))
                        }
                        HueSlider(hsv.hue) { editColor(hsv.copy(hue = it)) }
                        OutlinedTextField(
                            value = hex,
                            onValueChange = {
                                hex = it
                                parseHex(it)?.let { rgb ->
                                    draft = rgb
                                    hsv = AccentHsv.fromRgb(rgb, neutralHue = hsv.hue)
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("HEX-код") },
                            singleLine = true,
                            isError = invalidHex && hex.isNotBlank(),
                        )
                    } else {
                        AccentPresets(darkTheme, windowsSeed, draft, ::selectPreset)
                    }
                }
            },
            confirmButton = {
                Button(enabled = !invalidHex, onClick = { onApply(draft) }) { Text("Применить") }
            },
            dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
        )
    }
}

@Composable
private fun AccentPresets(darkTheme: Boolean, windowsSeed: Color, selectedRgb: Int?, onSelect: (Int?) -> Unit) {
    val windowsPalette = remember(darkTheme, windowsSeed) { paletteFor(darkTheme, windowsSeed) }
    val palettes = remember(darkTheme) {
        accentPresets.map { (_, rgb) -> paletteFor(darkTheme, accentColor(rgb)) }
    }
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PaletteOption(
            selected = selectedRgb == null,
            onClick = { onSelect(null) },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                PaletteMark(windowsPalette, Modifier.size(30.dp))
                Text("Цвет Windows")
            }
        }
        accentPresets.zip(palettes).chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { (preset, palette) ->
                    val (name, rgb) = preset
                    PaletteOption(
                        selected = rgb == selectedRgb,
                        onClick = { onSelect(rgb) },
                        modifier = Modifier.weight(1f),
                    ) {
                        Column(
                            Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            PaletteMark(palette, Modifier.size(32.dp))
                            Text(name, maxLines = 1, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PaletteOption(
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier,
    content: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        selected = selected,
        onClick = onClick,
        modifier = modifier.semantics { role = Role.RadioButton },
        shape = MaterialTheme.shapes.medium,
        color = if (selected) colors.secondaryContainer else colors.surfaceContainerHigh,
        contentColor = if (selected) colors.onSecondaryContainer else colors.onSurface,
        content = content,
    )
}

@Composable
private fun PaletteMark(colors: ColorScheme, modifier: Modifier) {
    Row(modifier.clip(CircleShape)) {
        Box(Modifier.weight(1f).fillMaxHeight().background(colors.primary))
        Column(Modifier.weight(1f).fillMaxHeight()) {
            Box(Modifier.weight(1f).fillMaxWidth().background(colors.secondaryContainer))
            Box(Modifier.weight(1f).fillMaxWidth().background(colors.tertiary))
        }
    }
}

@Composable
private fun PalettePreview(colors: ColorScheme) {
    Row(Modifier.fillMaxWidth().height(28.dp).clip(CircleShape)) {
        listOf(colors.primary, colors.primaryContainer, colors.secondary, colors.tertiary).forEach { color ->
            Box(Modifier.weight(1f).fillMaxHeight().background(color))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HueSlider(hue: Float, onChange: (Float) -> Unit) {
    Slider(
        value = hue,
        onValueChange = onChange,
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Оттенок" },
        valueRange = 0f..360f,
        track = {
            Box(
                Modifier.fillMaxWidth().height(8.dp).background(
                    Brush.horizontalGradient((0..6).map { Color.hsv(it * 60f, 1f, 1f) }),
                    CircleShape,
                ),
            )
        },
    )
}

@Composable
private fun ColorPlane(hsv: AccentHsv, onChange: (saturation: Float, brightness: Float) -> Unit) {
    val updateColor by rememberUpdatedState(onChange)
    var focused by remember { mutableStateOf(false) }
    val focusColor = MaterialTheme.colorScheme.primary
    Canvas(
        Modifier.fillMaxWidth().height(124.dp)
            .onFocusChanged { focused = it.isFocused }
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                val (ds, dv) = when (event.key) {
                    Key.DirectionLeft -> -0.02f to 0f
                    Key.DirectionRight -> 0.02f to 0f
                    Key.DirectionUp -> 0f to 0.02f
                    Key.DirectionDown -> 0f to -0.02f
                    else -> return@onKeyEvent false
                }
                updateColor((hsv.saturation + ds).coerceIn(0f, 1f), (hsv.brightness + dv).coerceIn(0f, 1f))
                true
            }
            .focusable()
            .semantics {
                contentDescription = "Насыщенность и яркость"
                stateDescription = "${(hsv.saturation * 100).roundToInt()}% и ${(hsv.brightness * 100).roundToInt()}%"
            }
            .pointerInput(Unit) {
                fun choose(point: Offset) {
                    val saturation = (point.x / size.width).coerceIn(0f, 1f)
                    val brightness = 1f - (point.y / size.height).coerceIn(0f, 1f)
                    updateColor(saturation, brightness)
                }
                awaitEachGesture {
                    val down = awaitFirstDown()
                    choose(down.position)
                    down.consume()
                    drag(down.id) { change ->
                        choose(change.position)
                        change.consume()
                    }
                }
            },
    ) {
        val corner = CornerRadius(14.dp.toPx())
        val hueColor = Color.hsv(hsv.hue, 1f, 1f)
        drawRoundRect(Brush.horizontalGradient(listOf(Color.White, hueColor)), cornerRadius = corner)
        drawRoundRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)), cornerRadius = corner)
        if (focused) drawRoundRect(focusColor, cornerRadius = corner, style = Stroke(2.dp.toPx()))
        val radius = 7.dp.toPx()
        val mark = Offset(
            (size.width * hsv.saturation).coerceIn(radius, size.width - radius),
            (size.height * (1f - hsv.brightness)).coerceIn(radius, size.height - radius),
        )
        drawCircle(Color.Black, radius, mark, style = Stroke(3.dp.toPx()))
        drawCircle(Color.White, radius, mark, style = Stroke(1.5.dp.toPx()))
    }
}

private data class AccentHsv(val hue: Float, val saturation: Float, val brightness: Float) {
    fun rgb(): Int = Color.hsv(hue, saturation, brightness).toArgb() and 0xFFFFFF

    companion object {
        fun fromRgb(rgb: Int, neutralHue: Float = 0f): AccentHsv {
            val components = java.awt.Color.RGBtoHSB((rgb shr 16) and 255, (rgb shr 8) and 255, rgb and 255, null)
            val hue = if (components[1] == 0f) neutralHue else components[0] * 360f
            return AccentHsv(hue, components[1], components[2])
        }
    }
}

private fun paletteFor(darkTheme: Boolean, seed: Color): ColorScheme =
    if (darkTheme) darkScheme(seed) else lightScheme(seed)

private val HexDigits = Regex("[0-9A-Fa-f]{6}")

private fun parseHex(value: String): Int? =
    value.trim().removePrefix("#").takeIf { it.matches(HexDigits) }?.toInt(16)

private fun hexColor(rgb: Int): String = "#" + rgb.toString(16).padStart(6, '0').uppercase()
