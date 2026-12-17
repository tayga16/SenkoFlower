package app.zvuk.player.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.zvuk.player.api.ZvukApi
import app.zvuk.player.model.ArtistSummary
import app.zvuk.player.player.PlayerController

@Composable
fun NowPlayingScreen(
    api: ZvukApi,
    player: PlayerController,
    onClose: () -> Unit,
    onQueue: () -> Unit,
    onArtist: (ArtistSummary) -> Unit,
    favorite: Boolean?,
    onFavorite: (() -> Unit)?,
    backgroundImagePath: String?,
) {
    val track = player.current
    val consume = remember { MutableInteractionSource() }
    var showLyrics by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clickable(interactionSource = consume, indication = null) {}
            .background(Color(0xFF09090B))
    ) {
        BlurredCoverBackdrop(
            coverUrl = track.coverUrl,
            accent = track.accent,
            imagePath = backgroundImagePath,
            modifier = Modifier.fillMaxSize(),
            blurRadius = if (backgroundImagePath == null) 64.dp else 52.dp,
        )
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        listOf(
                            Color.Black.copy(alpha = 0.55f),
                            Color.Black.copy(alpha = 0.12f),
                            Color.Black.copy(alpha = 0.34f),
                        )
                    )
                )
        )

        BoxWithConstraints(
            modifier = Modifier.fillMaxSize().padding(20.dp)
        ) {
            val panelWidth = minOf(430.dp, maxWidth * 0.48f).coerceAtLeast(370.dp)

            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(28.dp),
            ) {
                PlayerPanel(
                    player = player,
                    onClose = onClose,
                    onLyrics = if (player.hasTrack) ({ showLyrics = !showLyrics }) else null,
                    showLyrics = showLyrics,
                    onArtist = onArtist,
                    favorite = favorite,
                    onFavorite = onFavorite,
                    modifier = Modifier.width(panelWidth).fillMaxHeight(),
                )
                BackgroundStage(
                    api = api,
                    player = player,
                    onQueue = onQueue,
                    showLyrics = showLyrics && player.hasTrack,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlayerPanel(
    player: PlayerController,
    onClose: () -> Unit,
    onLyrics: (() -> Unit)?,
    showLyrics: Boolean,
    onArtist: (ArtistSummary) -> Unit,
    favorite: Boolean?,
    onFavorite: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val track = player.current
    val panelShape = RoundedCornerShape(30.dp)

    Surface(
        modifier = modifier.border(
            BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)),
            panelShape,
        ),
        shape = panelShape,
        color = Color(0xFF0D0D11).copy(alpha = 0.72f),
        tonalElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 26.dp, vertical = 22.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) {
                    Icon(
                        Icons.Rounded.KeyboardArrowDown,
                        contentDescription = "Свернуть плеер",
                        tint = Color.White,
                    )
                }
                Spacer(Modifier.width(4.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "СЕЙЧАС ИГРАЕТ",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White.copy(alpha = 0.54f),
                    )
                    Text(
                        text = track.album.ifBlank { "Звук" },
                        style = MaterialTheme.typography.titleSmall,
                        color = Color.White.copy(alpha = 0.9f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Spacer(Modifier.height(10.dp))
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier.fillMaxWidth(0.72f).aspectRatio(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    Artwork(
                        accent = track.accent,
                        label = track.title,
                        modifier = Modifier.fillMaxSize(),
                        corner = 26.dp,
                        coverUrl = track.coverUrl,
                    )
                    if (player.isLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(34.dp),
                            color = Color.White,
                            strokeWidth = 3.dp,
                        )
                    }
                }
            }

            Spacer(Modifier.height(18.dp))
            Text(
                text = track.title,
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (track.artists.isEmpty()) {
                Text(track.artist, style = MaterialTheme.typography.titleMedium, color = Color.White.copy(alpha = 0.66f))
            } else {
                FlowRow {
                    track.artists.forEach { artist ->
                        TextButton(onClick = { onArtist(artist) }) {
                            Text(artist.title, color = Color.White.copy(alpha = 0.85f))
                        }
                    }
                }
            }

            if (onLyrics != null || favorite != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (onLyrics != null) TextButton(onClick = onLyrics) {
                        Text(if (showLyrics) "Скрыть текст" else "Текст песни", color = Color.White)
                    }
                    if (favorite != null) {
                        IconButton(onClick = { onFavorite?.invoke() }, enabled = onFavorite != null) {
                            Icon(
                                if (favorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                contentDescription = if (favorite) "Убрать из любимого" else "Добавить в любимое",
                                tint = if (favorite) Color(0xFFFF92AF) else Color.White,
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            FullscreenTimeline(player)
            Spacer(Modifier.height(2.dp))
            FullscreenControls(player)
            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Rounded.VolumeUp,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.6f),
                    modifier = Modifier.size(20.dp),
                )
                Slider(
                    value = player.volume,
                    onValueChange = { player.changeVolume(it) },
                    modifier = Modifier.weight(1f).padding(start = 8.dp),
                    colors = SliderDefaults.colors(
                        thumbColor = Color.White,
                        activeTrackColor = Color.White.copy(alpha = 0.88f),
                        inactiveTrackColor = Color.White.copy(alpha = 0.18f),
                    ),
                )
            }

            val message = player.error ?: player.statusMessage
            if (!message.isNullOrBlank()) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (player.error != null) {
                        Color(0xFFFFB4AB)
                    } else {
                        Color.White.copy(alpha = 0.56f)
                    },
                    textAlign = TextAlign.Start,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun BackgroundStage(
    api: ZvukApi,
    player: PlayerController,
    onQueue: () -> Unit,
    showLyrics: Boolean,
    modifier: Modifier = Modifier,
) {
    val track = player.current

    Column(modifier.padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 26.dp)) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
            Surface(
                onClick = onQueue,
                shape = RoundedCornerShape(18.dp),
                color = Color.Black.copy(alpha = 0.2f),
            ) {
                Icon(
                    Icons.Rounded.QueueMusic,
                    contentDescription = "Очередь",
                    tint = Color.White.copy(alpha = 0.72f),
                    modifier = Modifier.padding(11.dp).size(22.dp),
                )
            }
        }

        if (showLyrics) {
            ScrollingLyrics(api, player, Modifier.weight(1f).fillMaxWidth().padding(bottom = 16.dp))
        } else {
            Spacer(Modifier.weight(1f))
        }

        Column(Modifier.fillMaxWidth(0.86f)) {
            Text(
                text = "В ПЛЕЕРЕ",
                style = MaterialTheme.typography.labelLarge,
                color = Color.White.copy(alpha = 0.48f),
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = track.title,
                style = MaterialTheme.typography.displayMedium.copy(fontWeight = FontWeight.Bold),
                color = Color.White.copy(alpha = 0.94f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = track.artist,
                style = MaterialTheme.typography.headlineSmall,
                color = Color.White.copy(alpha = 0.62f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun FullscreenTimeline(player: PlayerController) {
    var dragging by remember { mutableStateOf(false) }
    var value by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(player.positionMs, player.index, dragging) {
        if (!dragging) {
            value = (player.positionMs.toFloat() / player.durationMs.coerceAtLeast(1L))
                .coerceIn(0f, 1f)
        }
    }

    Slider(
        value = value,
        enabled = player.canSeek,
        onValueChange = {
            dragging = true
            value = it
        },
        onValueChangeFinished = {
            player.seekTo((value * player.durationMs).toLong())
            dragging = false
        },
        modifier = Modifier.fillMaxWidth(),
        colors = SliderDefaults.colors(
            thumbColor = Color.White,
            activeTrackColor = Color.White.copy(alpha = 0.9f),
            inactiveTrackColor = Color.White.copy(alpha = 0.2f),
        ),
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(
            text = formatTime((value * player.durationMs).toLong()),
            style = MaterialTheme.typography.bodySmall,
            color = Color.White.copy(alpha = 0.56f),
        )
        Text(
            text = formatTime(player.durationMs),
            style = MaterialTheme.typography.bodySmall,
            color = Color.White.copy(alpha = 0.56f),
        )
    }
}

@Composable
private fun FullscreenControls(player: PlayerController) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ShuffleButton(
            player,
            colors = IconButtonDefaults.iconToggleButtonColors(
                contentColor = Color.White,
                checkedContainerColor = Color.White,
                checkedContentColor = Color(0xFF111114),
            ),
        )
        IconButton(onClick = { player.previous() }) {
            Icon(
                Icons.Rounded.SkipPrevious,
                contentDescription = "Предыдущий трек",
                tint = Color.White,
            )
        }
        Spacer(Modifier.width(14.dp))
        Surface(
            onClick = { player.toggle() },
            shape = RoundedCornerShape(50),
            color = Color.White,
            modifier = Modifier.size(68.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = if (player.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (player.isPlaying) "Пауза" else "Играть",
                    tint = Color(0xFF111114),
                    modifier = Modifier.size(32.dp),
                )
            }
        }
        Spacer(Modifier.width(14.dp))
        IconButton(onClick = { player.next() }) {
            Icon(
                Icons.Rounded.SkipNext,
                contentDescription = "Следующий трек",
                tint = Color.White,
            )
        }
        Spacer(Modifier.width(48.dp))
    }
}
