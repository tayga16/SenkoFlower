package app.zvuk.player.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.zvuk.player.api.ZvukApi
import app.zvuk.player.model.ListeningItem
import app.zvuk.player.model.LyricLine
import app.zvuk.player.model.Track
import app.zvuk.player.player.PlayerController
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun MediaCard(
    title: String,
    subtitle: String?,
    imageUrl: String?,
    modifier: Modifier = Modifier.width(150.dp),
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier,
    ) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Artwork(
                accent = MaterialTheme.colorScheme.primaryContainer,
                label = title,
                modifier = Modifier.fillMaxWidth().aspectRatio(1f),
                corner = 12.dp,
                coverUrl = imageUrl,
            )
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            subtitle?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
fun ListeningDialog(
    api: ZvukApi,
    entry: ListeningItem,
    onDismiss: () -> Unit,
    onPlay: (Track, List<Track>) -> Unit,
) {
    var result by remember(entry) { mutableStateOf<Result<List<Track>>?>(null) }
    LaunchedEffect(entry) { result = loadMusic { api.listeningTracks(entry) } }
    val tracks = result?.getOrNull().orEmpty()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(entry.title) },
        text = {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 400.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    result == null -> item { Text("Загружаю треки…") }
                    result?.isFailure == true -> item { Text("Не удалось загрузить треки.") }
                    tracks.isEmpty() -> item { Text("Треки недоступны.") }
                    else -> items(tracks, key = { it.id }) { track ->
                        TrackRow(track, onClick = { onPlay(track, tracks) })
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Закрыть") } },
    )
}

@Composable
internal fun ScrollingLyrics(api: ZvukApi, player: PlayerController, modifier: Modifier = Modifier) {
    val trackId = player.current.id
    var result by remember(trackId) { mutableStateOf<Result<List<LyricLine>>?>(null) }
    LaunchedEffect(trackId) { result = loadMusic { api.lyrics(trackId) } }
    val lyrics = result?.getOrNull().orEmpty()
    val lines = remember(lyrics) {
        val words = lyrics.filter { it.text.isNotBlank() }
        if (words.all { it.startMs != null }) words.sortedBy { it.startMs } else lyrics
    }
    val timedLines = remember(lines) {
        lines.withIndex().filter { it.value.startMs != null && it.value.text.isNotBlank() }
            .sortedBy { it.value.startMs }
    }
    val active by remember(timedLines, player) {
        derivedStateOf {
            val position = player.positionMs
            timedLines.lastOrNull { it.value.startMs!! <= position }?.index
        }
    }
    val style = MaterialTheme.typography.headlineSmall.copy(
        shadow = Shadow(Color.Black.copy(alpha = 0.8f), Offset(0f, 2f), blurRadius = 8f),
    )
    BoxWithConstraints(modifier) {
        val synced = timedLines.isNotEmpty()
        val listState = key(trackId) { rememberLazyListState() }
        LaunchedEffect(trackId, synced, active) {
            if (synced) listState.animateScrollToItem(active ?: 0)
        }
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = if (synced) maxHeight * 0.38f else 16.dp,
                bottom = if (synced) maxHeight * 0.62f else 16.dp,
            ),
        ) {
            val message = when {
                result == null -> "Загружаю текст песни…"
                result?.isFailure == true -> "Не удалось загрузить текст песни."
                lines.isEmpty() -> "У этой песни нет текста в Звуке."
                else -> null
            }
            when {
                message != null -> item { Text(message, style = style, color = Color.White.copy(alpha = 0.8f)) }
                else -> itemsIndexed(lines) { index, line ->
                    val isActive = index == active
                    Text(
                        text = line.text.ifBlank { " " },
                        modifier = Modifier.padding(end = 16.dp, top = 5.dp, bottom = 5.dp),
                        style = style,
                        fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal,
                        color = Color.White.copy(alpha = when {
                            isActive -> 0.94f
                            synced -> 0.54f
                            else -> 0.8f
                        }),
                    )
                }
            }
        }
    }
}

internal suspend fun <T> loadMusic(block: () -> T): Result<T> = try {
    Result.success(withContext(Dispatchers.IO) { block() })
} catch (error: CancellationException) {
    throw error
} catch (error: Exception) {
    Result.failure(error)
}
