package app.zvuk.player.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.zvuk.player.model.ListeningItem
import app.zvuk.player.model.Track

@Composable
fun HomeScreen(
    connected: Boolean?,
    wave: Result<List<Track>>?,
    recent: Result<List<ListeningItem>>?,
    played: List<Track>,
    catalog: List<Track>,
    catalogMessage: String,
    onConnect: () -> Unit,
    onRefresh: () -> Unit,
    onPlay: (Track, List<Track>) -> Unit,
    onOpen: (ListeningItem) -> Unit,
) {
    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 32.dp, vertical = 22.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Главная", Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium)
                if (connected == true) OutlinedButton(onClick = onRefresh) { Text("Обновить") }
            }
        }
        if (connected == true) {
            val tracks = wave?.getOrNull().orEmpty()
            item {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    shape = RoundedCornerShape(26.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Мой поток", style = MaterialTheme.typography.headlineMedium)
                        when {
                            wave == null -> Text("Загружаю персональный поток…")
                            wave.isFailure -> Text("Не удалось загрузить персональный поток.")
                            tracks.isEmpty() -> Text("Звук пока не подобрал треки для потока.")
                            else -> Button(onClick = { onPlay(tracks.first(), tracks) }) { Text("Слушать") }
                        }
                    }
                }
            }
            if (tracks.isNotEmpty()) item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(tracks.take(6), key = { it.id }) { track ->
                        MediaCard(track.title, track.artist, track.coverUrl) { onPlay(track, tracks) }
                    }
                }
            }
            val history = recent?.getOrNull().orEmpty()
            item {
                Text("Недавнее", style = MaterialTheme.typography.titleLarge)
            }
            if (played.isNotEmpty()) {
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(played, key = { it.id }) { track ->
                            MediaCard(
                                title = track.title,
                                subtitle = track.artist,
                                imageUrl = track.coverUrl,
                                onClick = { onPlay(track, played) },
                            )
                        }
                    }
                }
            }
            if (history.isNotEmpty()) {
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(history, key = { "${it.kind}-${it.id}" }) { entry ->
                            MediaCard(entry.title, entry.kind.label, entry.imageUrl) { onOpen(entry) }
                        }
                    }
                }
            } else if (recent == null || recent.isFailure || played.isEmpty()) {
                item {
                    Text(
                        when {
                            recent == null -> "Загружаю историю Звука…"
                            recent.isFailure -> "Не удалось загрузить историю Звука."
                            else -> "Здесь появится история прослушивания."
                        },
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else if (connected == null) {
            item { Text("Проверяю вход в Звук…") }
        } else {
            item {
                Text("Войдите в Звук, чтобы увидеть свой поток и историю.")
                Button(onClick = onConnect, modifier = Modifier.padding(top = 10.dp)) { Text("Войти") }
            }
            item { Text("Подборка треков", style = MaterialTheme.typography.titleLarge) }
            if (catalog.isEmpty()) item { Text(catalogMessage) }
            items(catalog, key = { it.id }) { track ->
                TrackRow(track, onClick = { onPlay(track, catalog) })
            }
        }
    }
}
