package app.zvuk.player.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.zvuk.player.ThemeMode
import app.zvuk.player.player.PlayerController
import app.zvuk.player.player.AudioOutputs
import app.zvuk.player.player.WindowsAudio
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

@Composable
internal fun SettingsScreen(
    theme: ThemeMode,
    onThemeChange: (ThemeMode) -> Unit,
    darkTheme: Boolean,
    accentRgb: Int?,
    onAccentChange: (Int?) -> Unit,
    backgroundImagePath: String?,
    onChooseBackground: () -> Unit,
    onClearBackground: () -> Unit,
    player: PlayerController,
    onOpenAudioOutput: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        Text("Настройки", style = MaterialTheme.typography.headlineMedium)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Тема", style = MaterialTheme.typography.titleLarge)
            Row(
                modifier = Modifier.selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ThemeMode.entries.forEach { mode ->
                    ThemeChip(
                        label = mode.label,
                        selected = theme == mode,
                        onClick = { onThemeChange(mode) },
                    )
                }
            }
        }
        AccentColorPicker(darkTheme, accentRgb, onAccentChange)
        Column(
            modifier = Modifier.widthIn(max = 520.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Фон полноэкранного плеера", style = MaterialTheme.typography.titleLarge)
            if (backgroundImagePath != null) {
                Text(
                    text = File(backgroundImagePath).name,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onChooseBackground) {
                    Text(if (backgroundImagePath == null) "Выбрать картинку" else "Сменить картинку")
                }
                if (backgroundImagePath != null) {
                    TextButton(onClick = onClearBackground) { Text("Сбросить фон") }
                }
            }
        }
        Column(
            modifier = Modifier.widthIn(max = 520.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Звук", style = MaterialTheme.typography.titleLarge)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Громкость плеера")
                Text("${(player.volume * 100).roundToInt()}%")
            }
            Slider(value = player.volume, onValueChange = player::changeVolume)
            AudioOutputPicker(onOpenAudioOutput)
            EqualizerSettingsButton(player)
        }
        CreditsSection()
    }
}

@Composable
private fun CreditsSection() {
    val uriHandler = LocalUriHandler.current
    val gitHubProfile = "github.com/tayga16"

    Column(
        modifier = Modifier.widthIn(max = 520.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("Авторы", style = MaterialTheme.typography.titleLarge)
        Surface(
            onClick = { uriHandler.openUri("https://$gitHubProfile") },
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surfaceContainer,
        ) {
            Row(
                modifier = Modifier.padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Image(
                    painter = painterResource("tayga16-avatar.png"),
                    contentDescription = null,
                    modifier = Modifier.size(64.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text("tayga16", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = gitHubProfile,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null)
            }
        }
    }
}

@Composable
private fun ThemeChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.small
    val keyboardMode = LocalInputModeManager.current.inputMode == InputMode.Keyboard
    var focused by remember { mutableStateOf(false) }
    val background = if (selected) colors.primary else Color.Transparent
    val borderColor = when {
        focused && keyboardMode -> if (selected) colors.onPrimary else colors.primary
        selected -> Color.Transparent
        else -> colors.outline
    }

    Box(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .heightIn(min = 32.dp)
            .background(background, shape)
            .border(1.dp, borderColor, shape)
            .onFocusChanged { focused = it.isFocused }
            .selectable(
                selected = selected,
                interactionSource = null,
                indication = null,
                role = Role.RadioButton,
                onClick = onClick,
            )
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (selected) colors.onPrimary else colors.onSurfaceVariant,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
        )
    }
}

@Composable
private fun AudioOutputPicker(onOpenAudioOutput: () -> Unit) {
    val scope = rememberCoroutineScope()
    var outputs by remember { mutableStateOf<AudioOutputs?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    suspend fun refreshOutputs() {
        runCatching { withContext(Dispatchers.IO) { WindowsAudio.outputs() } }
            .onSuccess { outputs = it }
            .onFailure { error = "Не удалось получить устройства вывода Windows." }
    }

    fun choose(id: String?) {
        menuOpen = false
        if (outputs?.selectedId.equals(id, ignoreCase = true)) return
        error = null
        busy = true
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { WindowsAudio.selectOutput(id) } }
                .onFailure { error = "Не удалось переключить устройство вывода в Windows." }
            refreshOutputs()
            busy = false
        }
    }

    LaunchedEffect(Unit) { refreshOutputs() }

    val current = outputs
    val selectedName = when {
        current == null -> "Выбрать устройство"
        current.selectedId == null -> "По умолчанию в Windows"
        else -> current.devices.firstOrNull { it.id.equals(current.selectedId, ignoreCase = true) }?.name
            ?: "Устройство отключено"
    }
    Text("Устройство вывода")
    Box {
        OutlinedButton(
            onClick = {
                error = null
                busy = true
                scope.launch {
                    refreshOutputs()
                    busy = false
                    menuOpen = error == null
                }
            },
            enabled = !busy,
        ) { Text("$selectedName ▾") }
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            DropdownMenuItem(text = { Text("По умолчанию в Windows") }, onClick = { choose(null) })
            current?.devices.orEmpty().forEach { device ->
                DropdownMenuItem(text = { Text(device.name) }, onClick = { choose(device.id) })
            }
        }
    }
    error?.let {
        Text(it, color = MaterialTheme.colorScheme.error)
        OutlinedButton(onClick = onOpenAudioOutput) { Text("Открыть микшер Windows") }
    }
}
