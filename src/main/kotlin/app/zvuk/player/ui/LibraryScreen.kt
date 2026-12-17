package app.zvuk.player.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.zvuk.player.model.FavoritePage
import app.zvuk.player.model.Track

@Composable
fun LibraryScreen(
    connected: Boolean?,
    page: FavoritePage?,
    loading: Boolean,
    failed: Boolean,
    onConnect: () -> Unit,
    onLoad: () -> Unit,
    onPlay: (Track, List<Track>) -> Unit,
) {
    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 32.dp, vertical = 22.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item { Text("Любимое", style = MaterialTheme.typography.headlineMedium) }
        when (connected) {
            null -> item { Text("Проверяю вход в Звук…") }
            false -> item {
                Text("Войдите в Звук, чтобы увидеть любимые треки.")
                Button(onClick = onConnect, modifier = Modifier.padding(top = 10.dp)) { Text("Войти") }
            }
            true -> {
                val tracks = page?.tracks.orEmpty()
                items(tracks, key = { it.id }) { track ->
                    TrackRow(track, onClick = { onPlay(track, tracks) })
                }
                when {
                    failed -> item {
                        Text("Не удалось загрузить любимые треки.", color = MaterialTheme.colorScheme.error)
                        OutlinedButton(onClick = onLoad) { Text("Повторить") }
                    }
                    loading || page == null -> item { Text("Загружаю любимые треки…") }
                    tracks.isEmpty() -> item { Text("У вас пока нет любимых треков.") }
                    page.nextCursor != null -> item {
                        OutlinedButton(onClick = onLoad) { Text("Загрузить ещё") }
                    }
                }
            }
        }
    }
}
