package app.zvuk.player.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.zvuk.player.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.ImageFilter
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface as SkiaSurface
import org.jetbrains.skia.Image as SkiaImage
import java.io.File
import java.net.HttpURLConnection
import java.net.URI

private const val COVER_USER_AGENT =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/142.0.0.0 Safari/537.36"
private val coverSizes = listOf(150, 300, 600, 900, 1800)
private val coverPresets = listOf("xsmall", "small", "medium", "large", "xlarge")
private val presetCoverHost = Regex("""(?:cdn-image|cdn[456][12])\.zvuk\.com""")
private val coverSizeQuery = Regex("""([?&]size=)[^&#]*""")
private val coverSizePlaceholder = Regex("""\{size}|%7Bsize%7D""", RegexOption.IGNORE_CASE)

@Composable
fun Artwork(
    accent: Color,
    label: String,
    modifier: Modifier = Modifier,
    corner: Dp = 20.dp,
    coverUrl: String? = null,
) {
    BoxWithConstraints(
        modifier = modifier
            .clip(RoundedCornerShape(corner))
            .background(
                Brush.linearGradient(
                    listOf(
                        accent,
                        accent.copy(alpha = 0.62f),
                        MaterialTheme.colorScheme.surfaceContainerHighest,
                    )
                )
            ),
        contentAlignment = Alignment.Center,
    ) {
        val widthPx = with(LocalDensity.current) { maxWidth.toPx() }
        val size = coverSizes.firstOrNull { it >= widthPx } ?: coverSizes.last()
        val cover = rememberRemoteImage(coverUrl, size)
        if (cover != null) {
            Image(
                painter = remember(cover) { BitmapPainter(cover, filterQuality = FilterQuality.High) },
                contentDescription = label,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        } else {
            val letterSize = (maxWidth.value * 0.3f).coerceIn(14f, 140f)
            Text(
                text = label.trim().take(1).uppercase().ifBlank { "♪" },
                style = MaterialTheme.typography.displaySmall.copy(
                    fontSize = letterSize.sp,
                    lineHeight = letterSize.sp,
                ),
                color = Color.White.copy(alpha = 0.92f),
                maxLines = 1,
            )
        }
    }
}

@Composable
fun BlurredCoverBackdrop(
    coverUrl: String?,
    accent: Color,
    modifier: Modifier = Modifier,
    blurRadius: Dp = 64.dp,
    imagePath: String? = null,
) {
    val localImage = rememberLocalImage(imagePath)
    val cover = rememberRemoteImage(coverUrl)
    val source = localImage ?: cover
    var image by remember(source, blurRadius) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(source, blurRadius) {
        if (source != null) image = withContext(Dispatchers.Default) {
            prepareBackdrop(source, blurRadius)
        }
    }
    val backdrop = image

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.linearGradient(
                    listOf(accent.copy(alpha = 0.55f), Color(0xFF111114), Color(0xFF09090B))
                )
            )
    ) {
        if (backdrop != null) {
            Image(
                bitmap = backdrop,
                contentDescription = null,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = 1.18f
                        scaleY = 1.18f
                    },
                contentScale = ContentScale.Crop,
                alpha = if (localImage != null) 0.82f else 0.72f,
            )
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color.Black.copy(alpha = 0.30f),
                            accent.copy(alpha = 0.10f),
                            Color.Black.copy(alpha = 0.68f),
                        )
                    )
                )
        )
    }
}

private fun prepareBackdrop(source: ImageBitmap, blurRadius: Dp): ImageBitmap {
    val scale = 256f / maxOf(source.width, source.height)
    val width = (source.width * scale).toInt().coerceAtLeast(1)
    val height = (source.height * scale).toInt().coerceAtLeast(1)
    val sigma = blurRadius.value * maxOf(width, height) / 1280f
    return SkiaSurface.makeRasterN32Premul(width, height).use { surface ->
        SkiaImage.makeFromBitmap(source.asSkiaBitmap()).use { original ->
            surface.canvas.drawImageRect(original, Rect.makeWH(width.toFloat(), height.toFloat()))
        }
        surface.makeImageSnapshot().use { scaled ->
            ImageFilter.makeBlur(sigma, sigma, FilterTileMode.CLAMP).use { filter ->
                Paint().use { paint ->
                    paint.imageFilter = filter
                    surface.canvas.clear(0)
                    surface.canvas.drawImage(scaled, 0f, 0f, paint)
                }
            }
        }
        surface.makeImageSnapshot().use { it.toComposeImageBitmap() }
    }
}

@Composable
fun rememberLocalImage(path: String?): ImageBitmap? {
    var bitmap by remember(path) { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(path) {
        bitmap = if (path.isNullOrBlank()) {
            null
        } else {
            withContext(Dispatchers.IO) { loadLocalImage(path) }
        }
    }
    return bitmap
}

@Composable
private fun rememberRemoteImage(url: String?, size: Int = 300): ImageBitmap? {
    val preferred = remember(url, size) { url?.takeIf { it.isNotBlank() }?.let { coverImageUrl(it, size) } }
    val fallback = remember(url) { url?.takeIf { it.isNotBlank() }?.let { coverImageUrl(it, 300, preserveSize = true) } }
    var bitmap by remember(url) { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(preferred, fallback) {
        if (preferred != null) {
            bitmap = withContext(Dispatchers.IO) {
                downloadCover(preferred) ?: fallback?.takeIf { it != preferred }?.let(::downloadCover)
            }
        }
    }
    return bitmap
}

private fun coverImageUrl(url: String, size: Int, preserveSize: Boolean = false): String {
    val normalized = when {
        url.startsWith("//") -> "https:$url"
        url.startsWith("/") -> "https://zvuk.com$url"
        else -> url
    }
    val host = normalized.substringAfter("://", "").substringBefore('/').lowercase()
    val hasPresets = presetCoverHost.matches(host)
    val sizeValue = if (hasPresets) coverPresets[coverSizes.indexOf(size)] else "${size}x$size"
    if (coverSizePlaceholder.containsMatchIn(normalized)) {
        return coverSizePlaceholder.replace(normalized, sizeValue)
    }
    val path = normalized.substringAfter("://", "").substringAfter('/', "").substringBefore('?')
    return if (hasPresets && path == "pic" && !preserveSize) {
        coverSizeQuery.replaceFirst(normalized, "$1$sizeValue")
    } else {
        normalized
    }
}

private fun downloadCover(url: String): ImageBitmap? = runCatching {
    val connection = URI(url).toURL().openConnection() as HttpURLConnection
    try {
        connection.connectTimeout = 8_000
        connection.readTimeout = 12_000
        connection.instanceFollowRedirects = true
        connection.setRequestProperty("User-Agent", COVER_USER_AGENT)
        val bytes = connection.inputStream.use { it.readBytes() }
        SkiaImage.makeFromEncoded(bytes).toComposeImageBitmap()
    } finally {
        connection.disconnect()
    }
}.getOrNull()

private fun loadLocalImage(path: String): ImageBitmap? = runCatching {
    SkiaImage.makeFromEncoded(File(path).readBytes()).toComposeImageBitmap()
}.getOrNull()

@Composable
fun TrackRow(
    track: Track,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Artwork(
                accent = track.accent,
                label = track.title,
                modifier = Modifier.size(52.dp),
                corner = 14.dp,
                coverUrl = track.coverUrl,
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = track.artist,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = formatTime(track.durationMs),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(10.dp))
            Icon(
                imageVector = Icons.Rounded.PlayArrow,
                contentDescription = "Воспроизвести",
                tint = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

fun formatTime(ms: Long): String {
    val totalSeconds = (ms / 1000).coerceAtLeast(0)
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return "%d:%02d".format(minutes, seconds)
}
