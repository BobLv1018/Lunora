package com.lladlam.melox.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.lladlam.melox.R
import com.lladlam.melox.core.library.NeteasePlaylistSummary
import com.lladlam.melox.core.model.SearchSong
import com.lladlam.melox.core.provider.local.LocalMusicRepository
import com.lladlam.melox.core.provider.local.LocalTrackRecord
import com.lladlam.melox.ui.glass.MeloXGlassButton
import com.lladlam.melox.ui.glass.MeloXGlassIconButton
import com.lladlam.melox.ui.glass.MeloXSymbol
import com.lladlam.melox.ui.glass.MeloXSymbolIcon
import com.lladlam.melox.ui.glass.MeloXSymbolVariant
import com.lladlam.melox.ui.meloXSkipToLookaheadSize
import com.lladlam.melox.ui.player.ArtworkDynamicPalette
import com.lladlam.melox.ui.player.ArtworkDynamicPaletteProvider
import com.lladlam.melox.ui.theme.isMeloXDarkTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val releaseYear = Regex("""^([1-9][0-9]{3})(?:$|[-./年])""")
private fun String?.yearLabel() = this?.trim()?.let { releaseYear.find(it)?.groupValues?.get(1) }

private fun LocalTrackRecord.formatLabel(): String? = when (mimeType?.lowercase()) {
    "audio/flac", "audio/x-flac" -> "FLAC"
    "audio/mpeg", "audio/mp3" -> "MP3"
    "audio/wav", "audio/x-wav" -> "WAV"
    "audio/aac" -> "AAC"
    "audio/opus" -> "Opus"
    "audio/ogg" -> "Ogg"
    "audio/x-m4a" -> "M4A"
    else -> displayName.substringAfterLast('.', "").uppercase()
        .takeIf { it in setOf("M4A", "FLAC", "MP3", "AAC", "WAV", "APE", "ALAC", "AIFF", "OPUS", "OGG") }
}

// Use the full album snapshot even while a search limits the playable queue.
// Missing or mixed tags must never turn one track's year/format into an album claim.
internal fun albumMetadata(
    date: String?,
    count: Int,
    tracks: List<SearchSong>,
    index: Map<String, LocalTrackRecord> = emptyMap(),
): String {
    val total = maxOf(count, tracks.size)
    val complete = tracks.isNotEmpty() && tracks.size == total
    val local = if (complete && index.isNotEmpty()) {
        tracks.map { it.providerTrack?.id?.value?.let(index::get) }
    } else emptyList()
    return listOfNotNull(
        date.yearLabel() ?: local.map { it?.year.yearLabel() }.distinct().singleOrNull(),
        total.takeIf { it > 0 }?.let { "$it 首" },
        if (complete && tracks.all { it.durationMs > 0 }) {
            val seconds = tracks.sumOf { it.durationMs } / 1000
            if (seconds < 60) "${seconds.coerceAtLeast(1)} 秒" else "${(seconds + 30) / 60} 分钟"
        } else null,
        local.map { it?.formatLabel() }.distinct().singleOrNull(),
    ).joinToString(" · ")
}

internal data class AlbumStyle(val dark: Boolean, val base: Color, val ink: Color, val gradient: Brush, val metadata: String)

@Composable
internal fun rememberAlbumStyle(
    album: NeteasePlaylistSummary,
    date: String?,
    tracks: List<SearchSong>,
    local: Boolean,
): AlbumStyle {
    val context = LocalContext.current.applicationContext
    val colors = rememberAlbumColors(album.coverUrl, isMeloXDarkTheme())
    var metadata by remember(album.id, date, album.trackCount, tracks) {
        mutableStateOf(albumMetadata(date, album.trackCount, tracks))
    }
    if (local && tracks.isNotEmpty()) {
        LaunchedEffect(album.id, date, album.trackCount, tracks) {
            metadata = withContext(Dispatchers.IO) {
                val index = runCatching { LocalMusicRepository(context).tracksByKey() }.getOrDefault(emptyMap())
                albumMetadata(date, album.trackCount, tracks, index)
            }
        }
    }
    return remember(colors, metadata) { colors.copy(metadata = metadata) }
}

/** The album detail and full-screen sleeve share a palette without querying the library on every track. */
@Composable
internal fun rememberAlbumColors(url: String?, dark: Boolean): AlbumStyle {
    val context = LocalContext.current.applicationContext
    var palette by remember(url) { mutableStateOf(ArtworkDynamicPaletteProvider.peek(url)) }
    LaunchedEffect(url) {
        if (palette == null) palette = ArtworkDynamicPaletteProvider.paletteFor(context, url)
    }
    return remember(dark, palette) {
        val art = palette?.takeUnless { it === ArtworkDynamicPalette.Fallback }
        val accent = art?.cells?.maxByOrNull {
            maxOf(it.red, it.green, it.blue) - minOf(it.red, it.green, it.blue)
        }
        val tint = if (art != null && accent != null) lerp(art.average, accent, .58f) else Color(0xFF7D8493)
        val base = if (dark) Color(0xFF0B0C10) else Color(0xFFFAFAFC)
        val ink = lerp(if (dark) Color.White else Color.Black, tint, .22f)
        val gradient = Brush.verticalGradient(
            0f to lerp(base, tint, .22f), .48f to lerp(base, tint, if (dark) .38f else .30f), 1f to base,
        )
        AlbumStyle(dark, base, ink, gradient, metadata = "")
    }
}

@Composable
internal fun AlbumHero(
    album: NeteasePlaylistSummary,
    style: AlbumStyle,
    artworkKey: String,
    canPlay: Boolean,
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
    saved: Boolean,
    onToggleSaved: (() -> Unit)?,
) {
    val info = @Composable { modifier: Modifier ->
        Column(modifier.meloXSkipToLookaheadSize()) {
            Text(album.name, color = style.ink, fontFamily = FontFamily.Serif, fontSize = 29.sp,
                lineHeight = 35.sp, fontWeight = FontWeight.SemiBold, maxLines = 3, overflow = TextOverflow.Ellipsis)
            if (album.creatorName.isNotBlank()) {
                Text(album.creatorName, Modifier.padding(top = 6.dp), color = style.ink, fontSize = 18.sp,
                    fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (style.metadata.isNotBlank()) {
                Text(style.metadata, Modifier.padding(top = 7.dp), color = style.ink.copy(alpha = .74f), fontSize = 15.sp)
            }
            Row(Modifier.fillMaxWidth().padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                MeloXGlassButton(
                    onClick = onPlay, enabled = canPlay,
                    modifier = Modifier.weight(1f).heightIn(min = 50.dp),
                    surfaceColor = style.ink.copy(alpha = .94f), tint = style.ink,
                    contentPadding = PaddingValues(8.dp),
                ) {
                    MeloXSymbolIcon(MeloXSymbol.Play, Modifier.size(17.dp), style.base, MeloXSymbolVariant.Fill)
                    Spacer(Modifier.width(7.dp))
                    Text(stringResource(R.string.action_play), color = style.base, fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
                }
                MeloXGlassIconButton(MeloXSymbol.Shuffle, onShuffle, Modifier.size(50.dp),
                    enabled = canPlay, contentDescription = "随机播放")
                if (onToggleSaved != null) {
                    MeloXGlassIconButton(if (saved) MeloXSymbol.Check else MeloXSymbol.Plus, onToggleSaved,
                        Modifier.size(50.dp), contentDescription = if (saved) "取消收藏专辑" else "收藏专辑")
                }
            }
            album.description?.takeIf { it.isNotBlank() && !it.equals("null", true) }?.let { description ->
                var expanded by remember(album.id) { mutableStateOf(false) }
                Text(description, Modifier.padding(top = 16.dp).clickable { expanded = !expanded },
                    color = style.ink.copy(alpha = .72f), fontSize = 14.sp, lineHeight = 20.sp,
                    maxLines = if (expanded) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 12.dp)) {
        if (maxWidth >= 560.dp) {
            val coverWidth = minOf(maxWidth * .42f, 360.dp)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(26.dp)) {
                AlbumCover(album, style, artworkKey, Modifier.width(coverWidth))
                info(Modifier.weight(1f))
            }
        } else {
            Column {
                AlbumCover(album, style, artworkKey, Modifier.fillMaxWidth())
                info(Modifier.fillMaxWidth().padding(top = 20.dp))
            }
        }
    }
}

@Composable
private fun AlbumCover(album: NeteasePlaylistSummary, style: AlbumStyle, artworkKey: String, modifier: Modifier) {
    val url = album.coverUrl?.takeIf(String::isNotBlank)
    val context = LocalContext.current
    var preview by remember(album.id, url) { mutableStateOf(false) }
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier.aspectRatio(1f)
            .shadow(16.dp, shape).background(lerp(style.base, style.ink, .1f))
            .combinedClickable(enabled = url != null, role = Role.Button,
                onClickLabel = "查看大图", onLongClickLabel = "查看大图",
                onClick = { preview = true }, onLongClick = { preview = true }),
        contentAlignment = Alignment.Center,
    ) {
        MeloXSymbolIcon(MeloXSymbol.MusicNote, Modifier.fillMaxSize(.2f), style.ink.copy(alpha = .38f))
        if (url != null) {
            // Share the transition's thumbnail as a placeholder, never as the final large image.
            val request = remember(context, url, artworkKey) {
                ImageRequest.Builder(context).data(url).placeholderMemoryCacheKey(artworkKey).crossfade(false).build()
            }
            AsyncImage(request, "${album.name} 专辑封面", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
    }
    if (preview && url != null) AlbumPreview(url, album.name) { preview = false }
}

@Composable
internal fun AlbumPreview(url: String, title: String, close: () -> Unit) {
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            var zoom by remember { mutableFloatStateOf(1f) }
            var pan by remember { mutableStateOf(Offset.Zero) }
            BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
                val edge = minOf(constraints.maxWidth, constraints.maxHeight).toFloat()
                val state = rememberTransformableState { delta, movement, _ ->
                    zoom = (zoom * delta).coerceIn(1f, 4f)
                    val dx = ((edge * zoom - constraints.maxWidth) / 2f).coerceAtLeast(0f)
                    val dy = ((edge * zoom - constraints.maxHeight) / 2f).coerceAtLeast(0f)
                    pan = Offset((pan.x + movement.x).coerceIn(-dx, dx), (pan.y + movement.y).coerceIn(-dy, dy))
                }
                AsyncImage(
                    url, title,
                    Modifier.fillMaxSize().transformable(state).pointerInput(Unit) {
                        detectTapGestures(onTap = { close() }, onDoubleTap = {
                            zoom = if (zoom == 1f) 2f else 1f
                            pan = Offset.Zero
                        })
                    }.graphicsLayer { scaleX = zoom; scaleY = zoom; translationX = pan.x; translationY = pan.y },
                    contentScale = ContentScale.Fit,
                )
            }
            Box(Modifier.align(Alignment.TopEnd).safeDrawingPadding().padding(12.dp).size(48.dp)
                .clip(CircleShape).background(Color.Black.copy(alpha = .5f)).clickable(role = Role.Button, onClick = close),
                contentAlignment = Alignment.Center) {
                MeloXSymbolIcon(MeloXSymbol.Xmark, Modifier.size(24.dp), Color.White, contentDescription = "关闭大图")
            }
        }
    }
}
