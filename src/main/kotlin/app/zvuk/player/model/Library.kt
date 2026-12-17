package app.zvuk.player.model

import androidx.compose.ui.graphics.Color

data class Track(
    val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val accent: Color,
    val coverUrl: String? = null,
    val artists: List<ArtistSummary> = emptyList(),
)

data class ArtistSummary(val id: String, val title: String, val imageUrl: String?)

data class ArtistProfile(
    val artist: ArtistSummary,
    val description: String?,
    val genres: List<String>,
    val tracks: List<Track>,
    val releases: List<ListeningItem>,
)

data class SearchResults(
    val tracks: List<Track> = emptyList(),
    val artists: List<ArtistSummary> = emptyList(),
)

data class FavoritePage(val tracks: List<Track>, val nextCursor: String?)

data class ArtistPage<T>(val items: List<T>, val nextCursor: String?)

enum class ListeningKind(val label: String) {
    Artist("Артист"), Release("Релиз"), Playlist("Плейлист"),
    Wave("Персональный поток"), Favorites("Коллекция"), Track("Трек"),
}

data class ListeningItem(
    val id: String,
    val title: String,
    val imageUrl: String?,
    val kind: ListeningKind,
    val year: String? = null,
    val releaseType: String? = null,
)

data class LyricLine(val text: String, val startMs: Long? = null)

data class Playlist(
    val id: Int,
    val title: String,
    val subtitle: String,
    val trackCount: Int,
    val accent: Color,
)

object DemoLibrary {
    val tracks = listOf(
        Track("demo-1", "Ночной эфир", "Мельница", "Ночные птицы", 222_000L, Color(0xFF4C6FFF)),
        Track("demo-2", "Тихий дождь", "Сплин", "Резонанс", 245_000L, Color(0xFF26A69A)),
        Track("demo-3", "Северный ветер", "Океан Ельзи", "Без меж", 238_000L, Color(0xFF7E57C2)),
        Track("demo-4", "Городские огни", "Мумий Тролль", "Морская", 261_000L, Color(0xFFFF7043)),
        Track("demo-5", "Летний вечер", "Земфира", "Прости", 213_000L, Color(0xFFEC407A)),
        Track("demo-6", "Пыль", "Дельфин", "Юность", 302_000L, Color(0xFF8D6E63)),
        Track("demo-7", "Космос", "Кино", "Звезда", 254_000L, Color(0xFF5C6BC0)),
        Track("demo-8", "Без тебя", "Агата Кристи", "Опиум", 227_000L, Color(0xFF9CCC65)),
        Track("demo-9", "Первый снег", "Чайф", "Аргентина", 276_000L, Color(0xFF42A5F5)),
        Track("demo-10", "Море", "Валентин Стрыкало", "Сон", 199_000L, Color(0xFF26C6DA)),
    )

    val playlists = listOf(
        Playlist(1, "Мой микс", "На основе прослушиваний", 42, Color(0xFF5C6BC0)),
        Playlist(2, "Ночной драйв", "Электроника и синты", 28, Color(0xFF7E57C2)),
        Playlist(3, "Русский рок", "Классика жанра", 65, Color(0xFFEF5350)),
        Playlist(4, "Утро", "Спокойное начало дня", 31, Color(0xFFFFB74D)),
        Playlist(5, "Инди-волна", "Новое и независимое", 24, Color(0xFF26A69A)),
        Playlist(6, "Фокус", "Без слов, только музыка", 38, Color(0xFF42A5F5)),
    )

    val genres = listOf(
        "Электроника", "Инди", "Рэп", "Джаз", "Классика", "Рок", "Лоу-фай", "Поп",
    )
}
