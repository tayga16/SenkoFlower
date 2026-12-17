package app.zvuk.player.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.zvuk.player.api.ZvukApi
import app.zvuk.player.model.ArtistSummary
import app.zvuk.player.model.SearchResults
import app.zvuk.player.model.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private val quickQueries = listOf("Nirvana", "Кино", "The Weeknd", "Billie Eilish", "Мельница")

@Composable
fun SearchScreen(
    api: ZvukApi,
    onPlay: (Track, List<Track>) -> Unit,
    onArtist: (ArtistSummary) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf(SearchResults()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(query) {
        if (query.isBlank()) {
            results = SearchResults()
            loading = false
            error = null
            return@LaunchedEffect
        }
        loading = true
        error = null
        delay(320)
        runCatching {
            withContext(Dispatchers.IO) { api.search(query, limit = 30) }
        }.onSuccess {
            results = it
            loading = false
        }.onFailure {
            if (it is CancellationException) throw it
            results = SearchResults()
            error = it.message ?: "Не удалось выполнить поиск"
            loading = false
        }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 32.dp, vertical = 26.dp)) {
        Text("Поиск", style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(16.dp))
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("Треки, исполнители и группы") },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            shape = RoundedCornerShape(28.dp),
            singleLine = true,
        )
        Spacer(Modifier.height(12.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(quickQueries) { item ->
                SuggestionChip(onClick = { query = item }, label = { Text(item) })
            }
        }
        Spacer(Modifier.height(18.dp))

        when {
            loading -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                Spacer(Modifier.size(10.dp))
                Text("Ищу в Звуке…", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            error != null -> Text(
                text = error.orEmpty(),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
            )
            query.isBlank() -> Text(
                "Начни вводить название или выбери подсказку выше.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            results.tracks.isEmpty() && results.artists.isEmpty() -> Text(
                "Ничего не найдено",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            else -> {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (results.artists.isNotEmpty()) {
                        item { Text("Исполнители и группы", style = MaterialTheme.typography.titleLarge) }
                        item {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                items(results.artists, key = { it.id }) { artist ->
                                    MediaCard(artist.title, null, artist.imageUrl) { onArtist(artist) }
                                }
                            }
                        }
                    }
                    if (results.tracks.isNotEmpty()) {
                        item { Text("Треки", style = MaterialTheme.typography.titleLarge) }
                    }
                    items(results.tracks, key = { "search-${it.id}" }) { track ->
                        TrackRow(track, onClick = { onPlay(track, results.tracks) })
                    }
                }
            }
        }
    }
}
