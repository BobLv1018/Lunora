package com.lladlam.melox.ui.discovery

import com.lladlam.melox.ui.settings.BackgroundScene
import com.lladlam.melox.ui.settings.SceneWallpaper
import com.lladlam.melox.ui.settings.sceneSlot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.round
import androidx.compose.ui.unit.IntRect
import com.lladlam.melox.ui.glass.MeloXGlassSelectionItem
import com.lladlam.melox.ui.glass.MeloXGlassSelectionPopup
import com.lladlam.melox.ui.glass.meloXGlassSurface
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.animation.core.tween
import com.lladlam.melox.core.model.SearchSong
import com.lladlam.melox.playback.PlaybackCommands
import com.lladlam.melox.ui.MeloXSongOriginContainer
import com.lladlam.melox.ui.player.songPlayerClick
import com.lladlam.melox.ui.settings.MeloXSettingsRuntime
import com.lladlam.melox.ui.sonify.toSearchSong
import kotlin.math.abs
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import com.lladlam.melox.ui.sonify.rememberAlbumBackdropColors
import com.lladlam.melox.ui.sonify.artworkContentColor
import androidx.compose.animation.animateColorAsState

internal val LocalListeningTint = compositionLocalOf<MutableState<Color>?> { null }

@Composable
internal fun ListeningSurface(content: @Composable () -> Unit) {
    val base = MaterialTheme.colorScheme.background
    val tint = remember(base) { mutableStateOf(base) }
    val wash = animateColorAsState(tint.value, tween(if (MeloXSettingsRuntime.reduceMotion) 0 else 350), label = "listening wash")
    CompositionLocalProvider(LocalListeningTint provides tint) {
        Box(Modifier.fillMaxSize().drawBehind {
            val color = wash.value
            drawRect(Brush.verticalGradient(0f to lerp(base, color, .16f),
                .32f to lerp(base, color, .46f), .68f to lerp(base, color, .35f), 1f to base))
        }) {
            SceneWallpaper(sceneSlot(BackgroundScene.Home))
            content()
        }
    }
}

@Composable
internal fun ListeningPlaceholder() {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("猜你想听", Modifier.fillMaxWidth().padding(start = 27.dp, bottom = 22.dp), fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        Box(Modifier.fillMaxWidth(.836f).aspectRatio(2f/3f)
            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(26.dp)))
    }
}

@Composable
internal fun ListeningCards(values: List<DiscoveryTrack>) {
    val tracks = remember(values) { values.distinctBy { it.key } }
    if (tracks.isEmpty()) return
    val pager = rememberPagerState(initialPage = if (tracks.size >= 3) 1 else 0) { tracks.size }
    val wash = LocalListeningTint.current
    val focus = tracks[pager.currentPage.coerceIn(tracks.indices)]
    val focusColor = rememberAlbumBackdropColors("listen-" + focus.key, focus.artworkUrl)?.accent
    val base = MaterialTheme.colorScheme.background
    LaunchedEffect(wash, focusColor, base) { if (focusColor != null) wash?.value = focusColor }
    DisposableEffect(wash, base) { onDispose { wash?.value = base } }
    val context = LocalContext.current
    val reduced = MeloXSettingsRuntime.reduceMotion
    Column {
        Text("猜你想听", Modifier.padding(start = 27.dp, bottom = 22.dp), fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onBackground)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val width = minOf(maxWidth * .836f, 358.dp)
            HorizontalPager(pager, contentPadding = PaddingValues(horizontal = (maxWidth-width)/2),
                pageSpacing = 4.dp, key = { tracks[it].key }) { i ->
                val track = tracks[i]
                val song = remember(track) { track.toSearchSong() }
                val id = androidx.compose.runtime.saveable.rememberSaveable(track.key) { "listen-" + java.util.UUID.randomUUID() }
                val play = songPlayerClick(id, song) { playDiscoveryQueue(context, tracks, track) }
                val color = if (focus.key == track.key) focusColor
                    else rememberAlbumBackdropColors("listen-" + track.key, song.artworkUrl)?.accent
                val tint by animateColorAsState(color ?: MaterialTheme.colorScheme.surfaceVariant, label = "cover tint")
                val ink = artworkContentColor(tint)
                Box(Modifier.fillMaxWidth().graphicsLayer {
                    val distance = abs(pager.currentPage - i + pager.currentPageOffsetFraction).coerceAtMost(1f)
                    val offset = (pager.currentPage - i + pager.currentPageOffsetFraction).coerceIn(-1f,1f)
                    transformOrigin = TransformOrigin(.5f + .5f * offset, .5f)
                    scaleY = if (reduced) 1f else 1f - .12f * distance
                    rotationY = if (reduced) 0f else -offset * 24f
                    cameraDistance = 10 * density
                }) {
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(tint)
                        .clickable(onClick = play).padding(14.dp)) {
                        MeloXSongOriginContainer(id, 18.dp, Color.Transparent, Modifier.fillMaxWidth().aspectRatio(1f)) { cover ->
                            HomeArtwork(song.artworkUrl, null, contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize().then(cover)
                                    .clip(RoundedCornerShape(18.dp)).background(ink.copy(.08f)))
                        }
                        Text(song.artists, Modifier.padding(top = 10.dp), color = ink.copy(.8f), fontSize = 13.sp, lineHeight = 18.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(song.name, color = ink, fontWeight = FontWeight.SemiBold, fontSize = 21.sp, lineHeight = 28.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(song.album.ifBlank { "为你推荐" }, Modifier.padding(top = 26.dp, bottom = 8.dp),
                            color = ink.copy(.74f), fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            val seconds = song.durationMs / 1000
                            val time = if (seconds > 0) " · %d:%02d".format(seconds / 60, seconds % 60) else ""
                            Button(onClick = play, modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black)) {
                                Canvas(Modifier.size(14.dp)) {
                                    val path = Path().apply {
                                        moveTo(size.width*.2f, size.height*.1f)
                                        lineTo(size.width*.9f, size.height*.5f)
                                        lineTo(size.width*.2f, size.height*.9f)
                                        close()
                                    }
                                    drawPath(path, Color.Black, style = Stroke(1.3.dp.toPx(), join = StrokeJoin.Round))
                                }
                                Spacer(Modifier.width(8.dp))
                                Text("播放$time", fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                            }
                            Spacer(Modifier.width(9.dp))
                            TrackOptions(song, ink)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun TrackOptions(song: SearchSong, ink: Color, outlined: Boolean = true) {
    val context = LocalContext.current
    var anchor by remember { mutableStateOf(IntRect.Zero) }
    var opened by remember(song) { mutableStateOf(false) }
    Box {
        IconButton(onClick = { opened = true }, modifier = Modifier.size(if (outlined) 46.dp else 38.dp)
            .onGloballyPositioned { anchor = IntRect(it.positionInWindow().round(), it.size) }
            .meloXGlassSurface(CircleShape, surfaceColor = ink.copy(alpha = .08f))
            .then(if (outlined) Modifier.border(1.dp, ink.copy(.18f), CircleShape) else Modifier)
            .semantics { contentDescription = "${song.name}，更多操作" }) {
            Canvas(Modifier.size(16.dp)) {
                for (i in -1..1) drawCircle(ink, 1.15.dp.toPx(), center + Offset(0f, i * 5.dp.toPx()))
            }
        }
        MeloXGlassSelectionPopup(opened, anchor, listOf(
            MeloXGlassSelectionItem("下一首播放") { opened = false; PlaybackCommands.playNext(context, song) },
            MeloXGlassSelectionItem("加入播放队列") { opened = false; PlaybackCommands.addToQueue(context, song) },
        ), onDismiss = { opened = false })
    }
}
