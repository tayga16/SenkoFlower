package app.zvuk.player.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.IconToggleButtonColors
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.zvuk.player.player.PlayerController

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MiniPlayer(
    player: PlayerController,
    onExpand: () -> Unit,
    onQueue: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val track = player.current
    val canSeek = player.canSeek
    val duration = player.durationMs.coerceAtLeast(1L)
    var seekPosition by remember(track.id, canSeek) { mutableStateOf<Long?>(null) }
    val position = seekPosition ?: player.positionMs
    val progress = (position.toFloat() / duration).coerceIn(0f, 1f)

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 3.dp,
    ) {
        Column {
            key(track.id, canSeek) {
                val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                Slider(
                    value = progress,
                    onValueChange = { seekPosition = (it * duration).toLong() },
                    onValueChangeFinished = {
                        seekPosition?.let(player::seekTo)
                        seekPosition = null
                    },
                    enabled = canSeek,
                    modifier = Modifier.fillMaxWidth().height(22.dp).semantics {
                        contentDescription = "Перемотка трека"
                    },
                    thumb = {
                        val color = if (canSeek) MaterialTheme.colorScheme.primary else Color.Transparent
                        Box(Modifier.size(width = 4.dp, height = 16.dp).background(color, RoundedCornerShape(2.dp)))
                    },
                    track = { state ->
                        SliderDefaults.Track(
                            sliderState = state,
                            modifier = Modifier.height(3.dp),
                            enabled = canSeek,
                            colors = SliderDefaults.colors(
                                inactiveTrackColor = trackColor,
                                disabledInactiveTrackColor = trackColor,
                            ),
                            thumbTrackGapSize = 0.dp,
                            drawStopIndicator = null,
                        )
                    },
                )
            }
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    onClick = onExpand,
                    color = Color.Transparent,
                    modifier = Modifier.weight(1f),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Artwork(track.accent, track.title, Modifier.size(52.dp), corner = 14.dp, coverUrl = track.coverUrl)
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(
                                text = track.title,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = player.error ?: player.statusMessage ?: "${track.artist} · ${track.album}",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (player.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                ShuffleButton(player)
                IconButton(onClick = { player.previous() }) {
                    Icon(Icons.Rounded.SkipPrevious, contentDescription = "Предыдущий трек")
                }
                FilledIconButton(onClick = { player.toggle() }, modifier = Modifier.size(44.dp)) {
                    Icon(
                        imageVector = if (player.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (player.isPlaying) "Пауза" else "Играть",
                    )
                }
                IconButton(onClick = { player.next() }) {
                    Icon(Icons.Rounded.SkipNext, contentDescription = "Следующий трек")
                }
                Spacer(Modifier.width(14.dp))
                Text(
                    text = "${formatTime(position)} / ${formatTime(player.durationMs)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(8.dp))
                IconButton(onClick = onQueue) {
                    Icon(Icons.Rounded.QueueMusic, contentDescription = "Очередь")
                }
            }
        }
    }
}

@Composable
internal fun ShuffleButton(
    player: PlayerController,
    colors: IconToggleButtonColors = IconButtonDefaults.iconToggleButtonColors(
        checkedContainerColor = MaterialTheme.colorScheme.primaryContainer,
        checkedContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
    ),
) {
    IconToggleButton(checked = player.shuffleEnabled, onCheckedChange = player::setShuffle, colors = colors) {
        Icon(Icons.Rounded.Shuffle, contentDescription = "Перемешать очередь")
    }
}
