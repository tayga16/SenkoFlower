package app.zvuk.player.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.zvuk.player.api.ZvukApi
import app.zvuk.player.model.ArtistPage
import app.zvuk.player.model.ArtistProfile
import app.zvuk.player.model.ArtistSummary
import app.zvuk.player.model.ListeningItem
import app.zvuk.player.model.Track
import kotlinx.coroutines.launch

private enum class ArtistSection(val label: String) {
    Overview("Обзор"), Popular("Популярное"), Releases("Релизы"),
}

private val catalogPadding = PaddingValues(horizontal = 32.dp, vertical = 16.dp)

@Composable
internal fun ArtistScreen(
    api: ZvukApi,
    artist: ArtistSummary,
    onBack: () -> Unit,
    onPlay: (Track, List<Track>) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var section by remember { mutableStateOf(ArtistSection.Overview) }
    var release by remember { mutableStateOf<ListeningItem?>(null) }
    var result by remember { mutableStateOf<Result<ArtistProfile>?>(null) }
    var profileReload by remember { mutableStateOf(0) }
    val popular = remember { ArtistCollection<Track>(Track::id) }
    val releases = remember { ArtistCollection<ListeningItem>(ListeningItem::id) }
    val overviewScroll = rememberLazyListState()
    val popularScroll = rememberLazyListState()
    val releasesScroll = rememberLazyGridState()

    fun loadPopular() {
        scope.launch { popular.load { api.artistPopularTracks(artist.id, it) } }
    }

    fun loadReleases() {
        scope.launch { releases.load { api.artistReleases(artist.id, it) } }
    }

    LaunchedEffect(profileReload) {
        result = null
        result = loadMusic { api.artistProfile(artist.id) }
    }
    LaunchedEffect(section) {
        when (section) {
            ArtistSection.Overview -> Unit
            ArtistSection.Popular -> if (!popular.started) loadPopular()
            ArtistSection.Releases -> if (!releases.started) loadReleases()
        }
    }

    val selectedRelease = release
    if (selectedRelease != null) {
        key(selectedRelease.id) {
            ReleaseScreen(api, selectedRelease, onBack = { release = null }, onPlay = onPlay)
        }
        return
    }

    val profile = result?.getOrNull()
    val summary = profile?.artist ?: artist
    val genres = profile?.genres.orEmpty()
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CatalogBackButton(onBack)
            Text(summary.title, style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        TabRow(selectedTabIndex = section.ordinal) {
            ArtistSection.entries.forEach { tab ->
                Tab(selected = section == tab, onClick = { section = tab }, text = { Text(tab.label) })
            }
        }
        when (section) {
            ArtistSection.Overview -> LazyColumn(
                state = overviewScroll,
                modifier = Modifier.fillMaxSize(),
                contentPadding = catalogPadding,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Artwork(
                            MaterialTheme.colorScheme.primaryContainer, summary.title, Modifier.size(112.dp),
                            corner = 24.dp, coverUrl = summary.imageUrl,
                        )
                        if (genres.isNotEmpty()) {
                            Text(genres.joinToString(" · "), style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
                when {
                    result == null -> item { Text("Загружаю карточку…") }
                    profile == null -> item {
                        CatalogLoadError("Не удалось загрузить карточку артиста.") { profileReload++ }
                    }
                    else -> {
                        if (profile.tracks.isNotEmpty()) {
                            item { CatalogSectionHeader("Популярное") { section = ArtistSection.Popular } }
                            items(profile.tracks, key = { it.id }) { track ->
                                TrackRow(track, onClick = { onPlay(track, profile.tracks) })
                            }
                        }
                        if (profile.releases.isNotEmpty()) {
                            item { CatalogSectionHeader("Релизы") { section = ArtistSection.Releases } }
                            item {
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    items(profile.releases.take(6), key = { it.id }) { item ->
                                        MediaCard(item.title, item.releaseDetails(), item.imageUrl) { release = item }
                                    }
                                }
                            }
                        }
                        profile.description?.let { description ->
                            item { Text(description, style = MaterialTheme.typography.bodyMedium) }
                        }
                    }
                }
            }
            ArtistSection.Popular -> LazyColumn(
                state = popularScroll,
                modifier = Modifier.fillMaxSize(),
                contentPadding = catalogPadding,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val tracks = popular.items
                items(tracks, key = { it.id }) { track ->
                    TrackRow(track, onClick = { onPlay(track, tracks) })
                }
                item { CatalogPageFooter(popular, "Популярных треков пока нет.", ::loadPopular) }
            }
            ArtistSection.Releases -> LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 152.dp),
                state = releasesScroll,
                modifier = Modifier.fillMaxSize(),
                contentPadding = catalogPadding,
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(releases.items, key = { it.id }) { item ->
                    MediaCard(item.title, item.releaseDetails(), item.imageUrl, Modifier.fillMaxWidth()) { release = item }
                }
                item(span = { GridItemSpan(maxLineSpan) }) {
                    CatalogPageFooter(releases, "Релизов пока нет.", ::loadReleases)
                }
            }
        }
    }
}

@Composable
internal fun ReleaseScreen(
    api: ZvukApi,
    entry: ListeningItem,
    onBack: () -> Unit,
    onPlay: (Track, List<Track>) -> Unit,
) {
    var result by remember(entry.id) { mutableStateOf<Result<List<Track>>?>(null) }
    var reload by remember(entry.id) { mutableStateOf(0) }
    LaunchedEffect(entry.id, reload) {
        result = null
        result = loadMusic { api.listeningTracks(entry) }
    }
    val tracks = result?.getOrNull().orEmpty()
    Column(Modifier.fillMaxSize()) {
        CatalogBackButton(onBack, Modifier.padding(start = 24.dp, top = 8.dp))
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = catalogPadding,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Row(
                    Modifier.padding(bottom = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Artwork(
                        MaterialTheme.colorScheme.primaryContainer, entry.title, Modifier.size(144.dp),
                        corner = 20.dp, coverUrl = entry.imageUrl ?: tracks.firstOrNull()?.coverUrl,
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(entry.title, style = MaterialTheme.typography.headlineMedium)
                        val details = listOfNotNull(tracks.firstOrNull()?.artist, entry.releaseDetails())
                        if (details.isNotEmpty()) {
                            Text(details.joinToString(" · "), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        val first = tracks.firstOrNull()
                        if (first != null) {
                            Button(onClick = { onPlay(first, tracks) }) { Text("Воспроизвести релиз") }
                        }
                    }
                }
            }
            when {
                result == null -> item { Text("Загружаю треки…") }
                result?.isFailure == true -> item {
                    CatalogLoadError("Не удалось загрузить треки релиза.") { reload++ }
                }
                tracks.isEmpty() -> item { Text("Треки недоступны.") }
                else -> items(tracks, key = { it.id }) { track ->
                    TrackRow(track, onClick = { onPlay(track, tracks) })
                }
            }
        }
    }
}

@Composable
private fun CatalogBackButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    TextButton(onClick = onClick, modifier = modifier) {
        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null)
        Text("Назад", Modifier.padding(start = 8.dp))
    }
}

@Composable
private fun CatalogSectionHeader(title: String, onViewAll: () -> Unit) {
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleLarge)
        TextButton(onClick = onViewAll) { Text("Смотреть всё") }
    }
}

@Composable
private fun CatalogLoadError(message: String, onRetry: () -> Unit) {
    Column {
        Text(message, color = MaterialTheme.colorScheme.error)
        TextButton(onClick = onRetry) { Text("Повторить") }
    }
}

@Composable
private fun CatalogPageFooter(collection: ArtistCollection<*>, empty: String, onLoad: () -> Unit) {
    when {
        collection.failed -> CatalogLoadError("Не удалось загрузить список.", onLoad)
        collection.loading || !collection.started -> Text("Загружаю…")
        collection.hasMore -> TextButton(onClick = onLoad) { Text("Загрузить ещё") }
        collection.items.isEmpty() -> Text(empty)
    }
}

private fun ListeningItem.releaseDetails(): String? {
    val type = when (releaseType?.lowercase()) {
        "album" -> "Альбом"
        "single" -> "Сингл"
        "compilation" -> "Сборник"
        "ep" -> "EP"
        else -> null
    }
    return listOfNotNull(type, year).joinToString(" · ").ifBlank { null }
}

private class ArtistCollection<T>(private val itemId: (T) -> String) {
    var items by mutableStateOf(emptyList<T>())
        private set
    var loading by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set
    private var page by mutableStateOf<ArtistPage<T>?>(null)
    private val usedCursors = mutableSetOf<String>()

    val started get() = page != null || failed
    val hasMore get() = page?.nextCursor != null

    suspend fun load(request: (String?) -> ArtistPage<T>) {
        if (loading || (page != null && !hasMore)) return
        val cursor = page?.nextCursor
        loading = true
        failed = false
        try {
            loadMusic { request(cursor) }
                .onSuccess { next ->
                    cursor?.let(usedCursors::add)
                    items = (items + next.items).distinctBy(itemId)
                    page = next.copy(nextCursor = next.nextCursor?.takeUnless(usedCursors::contains))
                }
                .onFailure { failed = true }
        } finally {
            loading = false
        }
    }
}
