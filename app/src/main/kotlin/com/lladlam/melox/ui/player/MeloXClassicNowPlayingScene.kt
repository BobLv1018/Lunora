package com.lladlam.melox.ui.player

import androidx.compose.animation.Crossfade
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import com.lladlam.melox.core.music.provider.MusicProviderSelectionStore
import com.lladlam.melox.ui.artwork.MoonlitCover
import com.lladlam.melox.ui.glass.*
import com.lladlam.melox.ui.layout.rememberMeloXWindowInfo
import com.lladlam.melox.ui.library.AlbumPreview
import com.lladlam.melox.ui.library.rememberAlbumColors
import com.lladlam.melox.ui.settings.*
import com.lladlam.melox.ui.theme.isMeloXDarkTheme
import kotlinx.coroutines.delay

// Limit the gesture to an unconsumed upward movement. Horizontal scrubbing,
// list scrolling and the parent's downward pull retain priority.
internal fun opensClassicQueue(dx: Float, dy: Float, threshold: Float): Boolean =
    dy < -threshold && -dy > kotlin.math.abs(dx) * 1.25f

@Composable
private fun Modifier.classicQueueSwipe(enabled: Boolean, open: () -> Unit): Modifier {
    val latest = rememberUpdatedState(open)
    if (!enabled) return this
    return pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val limit = minOf(86.dp.toPx(), size.height * .16f)
            var captured = false
            while (true) {
                val pointer = awaitPointerEvent().changes.singleOrNull() ?: break
                if (pointer.isConsumed || pointer.id != down.id) break
                val move = pointer.position - down.position
                if (!pointer.pressed) {
                    if (captured) {
                        pointer.consume()
                        if (opensClassicQueue(move.x, move.y, limit)) latest.value()
                    }
                    break
                }
                if (!captured && move.getDistance() > viewConfiguration.touchSlop) {
                    if (!opensClassicQueue(move.x, move.y, 0f)) break
                    captured = true
                }
                if (captured) pointer.consume()
            }
        }
    }
}

internal class ClassicExtras(
    val output: () -> Unit,
    val comments: (() -> Unit)?,
    val effects: (() -> Unit)? = null,
)
internal val LocalClassicExtras = compositionLocalOf<ClassicExtras?> { null }

private enum class ClassicSheet { Sleep, Effects }

/**
 * SPICa Music's album / lyric / queue arrangement, using Lunora's single playback
 * session. Keep the artwork in the same slot even while the detail pane changes.
 */
@Composable
internal fun MeloXClassicNowPlayingScene(
    state: MeloXPlaybackUiState,
    page: MeloXNowPlayingPage,
    onPageChanged: (MeloXNowPlayingPage) -> Unit,
    onDismiss: () -> Unit,
    onShowActions: () -> Unit,
    onShowQuality: () -> Unit,
    expansion: () -> Float = { 1f },
    sharedCover: Modifier = Modifier,
    fromCard: Boolean = false,
    onArtist: () -> Unit = {},
    grabber: Modifier = Modifier,
    shellTransitioning: State<Boolean> = MeloXLyricsNeverTransitioning,
    onLyricsInterfaceHiddenChange: (Boolean) -> Unit = {},
) {
    val window = rememberMeloXWindowInfo()
    if (window.isLandscape && window.deviceProfile == com.lladlam.melox.ui.layout.MeloXDeviceProfile.Phone &&
        com.lladlam.melox.ui.layout.LocalLunoraViewport.current?.tabletRail != true) {
        PhoneLandscapePlayer(state, page, onPageChanged, onDismiss, onShowActions, onShowQuality,
            expansion, sharedCover, fromCard, grabber, shellTransitioning)
        return
    }
    val enabled = LocalMeloXPlayerControlsEnabled.current
    val details = page != MeloXNowPlayingPage.Artwork
    val shell = MeloXSettingsRuntime.playerShell
    val portraitCover = shell.isCoverLayout && !window.isLandscape
    val coverLyrics = portraitCover && page == MeloXNowPlayingPage.Lyrics
    val scrub = remember(state.mediaId) { MeloXScrubPreviewState() }
    val activity = remember(state.mediaId) { LyricsIdleActivity() }
    var hidden by remember(state.mediaId, coverLyrics) { mutableStateOf(false) }
    fun wakeControls() {
        activity.ping()
        hidden = false
    }
    if (coverLyrics) {
        LyricsIdleTimeout(enabled, activity, !hidden, scrub) { hidden = !it }
    }
    LaunchedEffect(hidden, coverLyrics) { onLyricsInterfaceHiddenChange(coverLyrics && hidden) }
    val editing = portraitCover && page == MeloXNowPlayingPage.Comments &&
        WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val chrome = animateFloatAsState(
        if (hidden || editing) 0f else 1f,
        tween(if (MeloXSettingsRuntime.reduceMotion) 0 else 200),
        label = "封面页控制栏",
    )
    val albumLayout = portraitCover && shell == MeloXPlayerShell.AlbumCover
    val night = isMeloXDarkTheme()
    val album = if (albumLayout) rememberAlbumColors(state.artworkUrl, night) else null
    val dark = night || details || (portraitCover && !albumLayout)
    val targetInk = if (album != null && !details) album.ink else if (dark) Color.White else Color(0xff211e25)
    val ink by animateColorAsState(targetInk, meloXPlayerPageSpec(), label = "唱片文字")
    val artUrl = state.artworkUrl?.takeIf(String::isNotBlank)
    var preview by remember(state.mediaId, shell, page) { mutableStateOf(false) }
    val sheet = rememberSaveable { mutableStateOf<ClassicSheet?>(null) }
    val shade by animateColorAsState(
        if (dark) Color.Black.copy(.35f) else Color.White.copy(.77f), meloXPlayerPageSpec(), label = "唱片底色",
    )
    val accent = if (dark) Color(0xffd7c5ff) else MaterialTheme.colorScheme.primary
    val back = { if (details) onPageChanged(MeloXNowPlayingPage.Artwork) else onDismiss() }
    val lyrics = { onPageChanged(MeloXNowPlayingPage.Lyrics) }
    val context = LocalContext.current
    val pad = if (window.isLandscape) 16.dp else 22.dp
    val immersive = portraitCover && shell == MeloXPlayerShell.ImmersiveCover
    val atmosphere = if (immersive) rememberCoverWash(state.artworkUrl) else shade
    val background = if (immersive) {
        // The full bleed art feathers into precisely this solid hue. The bottom
        // scrim is painted above both layers so their meeting point stays invisible.
        Brush.verticalGradient(listOf(atmosphere, atmosphere))
    } else Brush.verticalGradient(listOf(shade, shade.copy(alpha = (shade.alpha + .14f).coerceAtMost(.96f))))
    val t by animateFloatAsState(if (details) 1f else 0f, meloXPlayerPageSpec(), label = "唱片收放")
    BoxWithConstraints(
        Modifier.fillMaxSize().background(album?.gradient ?: background)
            .meloXUserActivityPing(coverLyrics, activity, if (hidden) ::wakeControls else null)
            .then(if (album == null) Modifier else Modifier.background(Color.Black.copy(alpha = (t * .75f).coerceIn(0f, 1f))))
            .meloXPlayerStatusBarsPadding().meloXPlayerNavigationBarsPadding().meloXPlayerDisplayCutoutPadding()
            .padding(horizontal = pad),
    ) {
        val columns = playerColumns(maxWidth, pad)
        val split = (maxWidth >= 520.dp && maxWidth > maxHeight) ||
            (window.supportsPlayerTwoPane && maxWidth >= 700.dp)
        val left = if (split) columns.primary else maxWidth
        val right = if (split) (maxWidth - left - columns.gutter).coerceAtLeast(1.dp) else maxWidth
        val panelWidth = minOf(520.dp, right)
        val start = maxWidth - right + (right - panelWidth) / 2
        val veryShort = maxHeight < 460.dp
        val compact = maxHeight < 650.dp || split && maxHeight < 510.dp
        val minHeight = if (portraitCover && !split && !editing) 448.dp else if (details) 230.dp else if (split) 252.dp else 338.dp
        val h = maxOf(minHeight, maxHeight)
        val bottom = if (compact) 6.dp else 16.dp
        val layout = if (portraitCover && !split) phoneCoverLayout(
            shell, maxWidth, h, pad, playerTopInset(), LocalDensity.current.fontScale,
        ) else null
        val headerHeight = if (layout != null) 58.dp * LocalDensity.current.fontScale.coerceIn(1f, 1.5f) else 58.dp
        val navigationInset = playerBottomInset()
        val controlsHeight = layout?.controlsHeight ?: when {
            veryShort -> 226.dp
            compact -> 264.dp
            else -> 322.dp
        }
        val controlsTop = layout?.controlsTop ?: if (split) (h - controlsHeight) / 2 else h - controlsHeight - bottom
        val room = if (split) h - 22.dp else controlsTop - (if (compact) 14.dp else 26.dp)
        val size = layout?.edge ?: minOf(left, room, 520.dp).coerceAtLeast(1.dp)
        val small = if (split) 0f else t.coerceIn(0f, 1f)
        val edge = lerp(size, 44.dp, small)
        val x = lerp(layout?.x ?: ((left - size) / 2), start + 52.dp, small)
        val y = lerp(layout?.y ?: ((room - size) / 2 + (if (split) 11.dp else 6.dp)), 6.dp, small)
        val style = recordStyle()
        val reveal by remember(expansion, fromCard, small) {
            derivedStateOf { recordSurfaceFraction(expansion(), small, fromCard) }
        }
        val squareCorner = lerp(if (immersive) 0.dp else if (layout != null) 16.dp else 26.dp, 10.dp, small)
        val corner = if (style == RecordStyle.Cover) squareCorner else lerp(squareCorner, edge / 2f, reveal)
        val scroller = rememberScrollState()
        val scroll = if (maxHeight < minHeight) Modifier.verticalScroll(scroller) else Modifier
        LaunchedEffect(page, maxHeight) {
            if (portraitCover && scroller.value > 0) scroller.scrollTo(0)
        }
        Box(Modifier.fillMaxWidth().then(scroll).height(h)
            .classicQueueSwipe(enabled && !details && h == maxHeight) { onPageChanged(MeloXNowPlayingPage.Queue) }) {
            // Stable shared node; neither detail switching nor changing track registers a second target.
            val framing = when {
                layout == null -> Modifier
                immersive -> Modifier.drawWithCache {
                    // Feather only this artwork. Keep the flight capture free of text and control overlays.
                    val end = ((layout.headerTop - layout.y).toPx() / this.size.height).coerceIn(.25f, 1f)
                    val veil = Brush.verticalGradient(
                        0f to Color.Black.copy(.20f), end * .32f to Color.Transparent,
                        end * .64f to atmosphere.copy(.08f), end * .89f to atmosphere.copy(.72f),
                        end to atmosphere,
                    )
                    onDrawWithContent {
                        drawContent()
                        drawRect(veil, alpha = (1f - small) * dockReveal(expansion(), .55f, .98f))
                    }
                }
                else -> Modifier.shadow(14.dp * (1f - small), RoundedCornerShape(corner), clip = false)
            }
            RecordArtwork(
                state.artworkUrl,
                Modifier.offset(x, y).then(if (layout != null) Modifier.wrapContentSize(Alignment.TopStart, unbounded = true) else Modifier).size(edge)
                    .then(framing).then(sharedCover).songArtworkDestination(corner)
                    .classicTilt(!immersive && !albumLayout && enabled && !details && !MeloXSettingsRuntime.reduceMotion && style == RecordStyle.Cover)
                    .clip(RoundedCornerShape(corner))
                    .combinedClickable(
                        enabled = enabled, onClickLabel = if (details) "返回唱片" else "查看歌词",
                        onClick = if (details) back else lyrics,
                        onLongClickLabel = if (albumLayout && !details && artUrl != null) "查看大图" else null,
                        onLongClick = if (albumLayout && !details && artUrl != null) ({ preview = true }) else null,
                    ),
                playing = state.isPlaying, style = style, reveal = reveal,
                placeholder = remember(state.title) { MoonlitCover(state.title) },
            )
            val showAlbum = !details || t < .999f
            if (layout != null) {
                // White glass controls need a dark base even on a light album palette.
                // Keep this independent of the moving shared artwork and metadata.
                val feather = if (albumLayout && !night) 24.dp else 96.dp
                val extent = controlsHeight + feather + navigationInset
                val tint = when {
                    albumLayout && !night -> Color.Black.copy(.67f)
                    immersive -> Color(0xff080d1c).copy(.38f)
                    else -> Color.Black.copy(.20f)
                }
                Box(Modifier.align(Alignment.BottomCenter)
                    .wrapContentSize(Alignment.BottomCenter, unbounded = true)
                    .offset(y = navigationInset).width(left + pad * 2).height(extent)
                    .drawWithCache {
                        val wash = Brush.verticalGradient(0f to Color.Transparent,
                            feather / extent to tint, 1f to tint.copy(alpha = (tint.alpha + .10f).coerceAtMost(.83f)))
                        onDrawBehind { drawRect(wash, alpha = chrome.value) }
                    })
            }
            if (showAlbum && layout != null) {
                val active = enabled && !details
                val fade = Modifier.graphicsLayer { alpha = (1f - t) * dockReveal(expansion(), .32f, .78f) }
                if (albumLayout) {
                    Row(Modifier.offset(x = start).width(panelWidth).then(fade),
                        horizontalArrangement = Arrangement.SpaceBetween) {
                        ClassicIcon(MeloXSymbol.ChevronLeft, "收起播放器", ink, active,
                            Modifier.playerControlGlass(ink.copy(.09f), enabled = active), onClick = onDismiss)
                        if (!details) ClassicIcon(MeloXSymbol.MoreVertical, "更多操作", ink, active,
                            Modifier.playerMoreAnchor().dockPart(DockPart.More)
                                .playerControlGlass(ink.copy(.09f), enabled = active),
                            rotation = 90f, onClick = onShowActions)
                    }
                } else Box(Modifier.align(Alignment.TopCenter).then(fade).size(96.dp, 26.dp)
                    .clickable(enabled = active, onClickLabel = "收起播放器", onClick = onDismiss),
                    contentAlignment = Alignment.Center) {
                    Box(Modifier.size(46.dp, 4.dp).background(ink.copy(.42f), CircleShape))
                }
                if (layout.previewHeight > 0.dp) {
                    Box(Modifier.offset(start, controlsTop - layout.previewHeight).width(panelWidth)
                        .height(layout.previewHeight).then(fade), contentAlignment = Alignment.CenterStart) {
                        ClassicMiniLyric(state, ink, active, lyrics, expansion, bilingual = layout.previewHeight > 30.dp)
                    }
                }
            } else if (showAlbum) {
                Column(
                    Modifier.offset(start, controlsTop).width(panelWidth).height(controlsHeight)
                        .graphicsLayer {
                            alpha = (1f - t) * dockReveal(expansion(), .25f, .72f)
                            translationY = t * 12.dp.toPx()
                        },
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Spacer(Modifier.height(if (veryShort) 50.dp else 60.dp))
                    ClassicMiniLyric(state, ink, enabled && !details, lyrics, expansion)
                    ClassicSeek(state, ink, accent, enabled && !details, onShowQuality,
                        if (veryShort) 50.dp else if (compact) 70.dp else 94.dp)
                    Box(Modifier.graphicsLayer { alpha = dockReveal(expansion(), .55f, .95f) }) {
                        ClassicTransport(state, ink, accent, enabled && !details, compact = veryShort)
                    }
                    Box(Modifier.graphicsLayer { alpha = dockReveal(expansion(), .60f, 1f) }) {
                        ClassicBar(state, ink, accent, enabled && !details, onDismiss, onPageChanged) { sheet.value = it }
                    }
                }
            }
            val headerX = lerp(start, start + (if (split) 54.dp else 108.dp), t)
            val headerY = lerp(layout?.headerTop ?: controlsTop, 0.dp, t)
            val headerW = (start + panelWidth - headerX).coerceAtLeast(1.dp)
            ClassicMetadata(
                state, ink, enabled, details, onArtist, onShowActions,
                Modifier.offset(headerX, headerY).width(headerW).height(
                    if (layout != null) lerp(layout.headerHeight, headerHeight, t) else if (veryShort) 50.dp else 58.dp)
                    .graphicsLayer { alpha = dockReveal(expansion(), .35f, .75f) }
                    .then(if (details || split) grabber else Modifier),
                coverLayout = layout != null, albumLayout = albumLayout && !details,
            )
            if (details || t > .001f) {
                var last by remember { mutableStateOf(if (details) page else MeloXNowPlayingPage.Lyrics) }
                if (details) SideEffect { last = page }
                val displayed = if (details) page else last
                val detailEnabled = enabled && details
                Box(Modifier.offset(start, 0.dp).width(panelWidth).fillMaxHeight().graphicsLayer {
                    alpha = t
                    if (displayed == MeloXNowPlayingPage.Queue) translationY = this.size.height * (1f - t)
                }) {
                    ClassicIcon(MeloXSymbol.ChevronLeft, "返回唱片", Color.White, detailEnabled,
                        Modifier.offset(y = 4.dp).playerControlGlass(Color.White.copy(.13f), enabled = detailEnabled),
                        onClick = back)
                    val footerHeight = when {
                        layout == null -> if (veryShort) 64.dp else 94.dp
                        editing -> 6.dp
                        else -> layout.controlsHeight
                    }
                    val panelTop = headerHeight + 4.dp
                    val focus = if (layout != null && displayed == MeloXNowPlayingPage.Lyrics) {
                        when (MeloXSettingsRuntime.lyricsStyle) {
                            MeloXLyricsStyle.AppleMusic -> layout.stableLyricFocus(h - panelTop, MeloXSettingsRuntime.lyricFocusPosition)
                            MeloXLyricsStyle.SonifyAppleMusic -> layout.stableLyricFocus(h - panelTop, .12f)
                            else -> null
                        }
                    } else null
                    val reserved = if (coverLyrics) footerHeight * chrome.value else footerHeight
                    val keyboard = if (editing) Modifier.consumeWindowInsets(PaddingValues(bottom = navigationInset))
                        .imePadding() else Modifier
                    Box(Modifier.fillMaxSize().then(keyboard)
                        .padding(top = panelTop, bottom = if (focus == null) reserved else 0.dp)
                        .clip(RoundedCornerShape(14.dp))) {
                        val micInset = karaokeLyricsInset(
                            visible = detailEnabled && displayed == MeloXNowPlayingPage.Lyrics && !hidden && t >= .999f,
                            bottom = if (focus == null) 0.dp else footerHeight,
                        )
                        when (displayed) {
                            MeloXNowPlayingPage.Lyrics -> MeloXIOSLyricsPanel(
                                state, Modifier.fillMaxSize().padding(end = micInset), allowAutomaticSkyline = false, active = detailEnabled,
                                edgeFadeTop = 14.dp, edgeFadeBottom = 32.dp,
                                focusPositionOverride = if (layout == null) .40f else focus,
                                edgeFadeBottomTerminal = if (focus == null) 0.dp else reserved,
                                isInterfaceHidden = hidden,
                                controlsRevealHeight = layout?.controlsHeight ?: 0.dp,
                                onInterfaceInteraction = { if (coverLyrics) wakeControls() },
                                onInterfaceVisibilityChange = { if (coverLyrics) hidden = !it },
                                scrubPositionMs = scrub.previewPositionMs,
                                shellTransitioning = shellTransitioning,
                            )
                            MeloXNowPlayingPage.Comments -> PlayerCommentsPanel(state, Modifier.fillMaxSize(), ink = Color.White)
                            MeloXNowPlayingPage.Queue -> CompositionLocalProvider(LocalQueueInk provides Color.White) {
                                MeloXQueuePanel(state = state, modifier = Modifier.fillMaxSize(), showSongHeader = false,
                                    interactive = detailEnabled, compact = !split || compact)
                            }
                            else -> Unit
                        }
                    }
                    if (layout == null) Row(Modifier.align(Alignment.BottomCenter).height(footerHeight).fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                        val settings = displayed == MeloXNowPlayingPage.Lyrics
                        val roomForTune = panelWidth >= 270.dp && settings
                        if (roomForTune) Spacer(Modifier.size(44.dp))
                        ClassicIcon(MeloXSymbol.Previous, "上一首", Color.White, detailEnabled, filled = true) { state.previous() }
                        Spacer(Modifier.width(12.dp))
                        val playSize = if (veryShort || panelWidth < 290.dp) 54.dp else 74.dp
                        ClassicIcon(if (state.isPlaying) MeloXSymbol.Pause else MeloXSymbol.Play,
                            if (state.isPlaying) "暂停" else "播放", Color(0xff261837), detailEnabled,
                            Modifier.background(accent, CircleShape), filled = true, width = playSize, height = playSize,
                            glyph = 28.dp) { state.togglePlayPause() }
                        Spacer(Modifier.width(12.dp))
                        ClassicIcon(MeloXSymbol.Next, "下一首", Color.White, detailEnabled, filled = true) { state.next() }
                        if (settings) ClassicIcon(null, "歌词设置", Color.White, detailEnabled, width = 44.dp) {
                            MeloXSettingsDetailActivity.launch(context, "Lyrics", MusicProviderSelectionStore.selectedSource(context))
                        }
                    }
                }
            }
            // Keep one live dock across the sleeve, lyrics, comments and queue.
            // Its targets must stay mounted while the shared artwork shrinks.
            if (layout != null) {
                androidx.compose.animation.AnimatedVisibility(
                    visible = !hidden && !editing,
                    modifier = Modifier.align(Alignment.BottomCenter),
                    enter = fadeIn(tween(if (MeloXSettingsRuntime.reduceMotion) 0 else 180)),
                    exit = fadeOut(tween(if (MeloXSettingsRuntime.reduceMotion) 0 else 150)),
                ) {
                    val inset = if (layout.compactControls) 0.dp else (32.dp - pad).coerceAtLeast(0.dp)
                    CompositionLocalProvider(LocalMeloXPlayerControlsEnabled provides (enabled && !hidden && !editing)) {
                        Box(Modifier.width(panelWidth).height(controlsHeight)
                            .graphicsLayer { alpha = dockReveal(expansion(), .35f, .80f) }
                            .clickable(remember { MutableInteractionSource() }, indication = null, onClick = {})
                            .padding(horizontal = inset)) {
                            MeloXNowPlayingCoreControls(
                                state = state, page = page,
                                onPageSelected = { destination ->
                                    wakeControls()
                                    onPageChanged(if (page == destination) MeloXNowPlayingPage.Artwork else destination)
                                },
                                onShowQuality = onShowQuality, compact = layout.compactControls,
                                useVectorGlyphs = true, scrubPreviewState = scrub,
                            )
                        }
                    }
                }
            }
        }
    }
    if (preview && artUrl != null) AlbumPreview(artUrl, state.album.ifBlank { state.title }) { preview = false }
    sheet.value?.let { ClassicOptions(it, state) { sheet.value = null } }
}

@Composable
private fun Modifier.classicTilt(enabled: Boolean): Modifier {
    if (!enabled) return this
    var tilt by remember { mutableStateOf(Offset.Zero) }
    val x = animateFloatAsState(tilt.x, spring(.66f, 390f), label = "封面横摆")
    val y = animateFloatAsState(tilt.y, spring(.66f, 390f), label = "封面纵摆")
    return pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            tilt = Offset(down.position.x / size.width - .5f, down.position.y / size.height - .5f)
            try {
                do {
                    val event = awaitPointerEvent()
                } while (event.changes.any { it.pressed && !it.isConsumed })
            } finally { tilt = Offset.Zero }
        }
    }.graphicsLayer {
        cameraDistance = 18f * density
        rotationY = x.value * 9f
        rotationX = -y.value * 9f
    }
}

@Composable
private fun ClassicMetadata(
    state: MeloXPlaybackUiState, ink: Color, enabled: Boolean, details: Boolean, onArtist: () -> Unit,
    onMore: () -> Unit, modifier: Modifier, coverLayout: Boolean, albumLayout: Boolean,
) {
    val favorite = rememberTrackFavorite(state)
    val liked = favorite.liked == true
    BoxWithConstraints(modifier) {
        val narrow = maxWidth < 234.dp || maxHeight < 54.dp
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Crossfade(state.title, modifier = Modifier.dockPart(DockPart.Header), animationSpec = tween(170), label = "歌名") { title ->
                    Text(title.ifBlank { "暂无播放" }, Modifier.fillMaxWidth().basicMarquee(),
                        fontFamily = if (albumLayout) FontFamily.Serif else FontFamily.Default,
                        maxLines = 1, fontWeight = if (albumLayout) FontWeight.SemiBold else FontWeight.Bold,
                        fontSize = if (details || narrow) 17.sp else if (albumLayout) 28.sp else if (coverLayout) 26.sp else 23.sp,
                        lineHeight = if (details || narrow) 21.sp else if (coverLayout) 32.sp else 27.sp, color = ink)
                }
                val artist = state.artist.ifBlank { "未知歌手" }
                val subtitle = if (coverLayout && !details && state.album.isNotBlank() && state.album != state.title) {
                    artist + " · " + state.album
                } else artist
                Text(subtitle,
                    Modifier.fillMaxWidth().dockPart(DockPart.Artist).clickable(
                        enabled = enabled && state.artist.isNotBlank(), onClickLabel = "查看歌手", onClick = onArtist,
                    ).basicMarquee(),
                    maxLines = 1, fontSize = if (details || narrow) 13.sp else 16.sp, lineHeight = 20.sp,
                    color = ink.copy(.7f))
            }
            if (!details || !narrow) {
                ClassicIcon(MeloXSymbol.Heart, if (liked) "取消收藏" else "收藏",
                    if (liked) Color(0xffff4968) else ink, enabled && state.hasMedia,
                    Modifier.dockPart(DockPart.Favorite), filled = liked, width = if (narrow) 40.dp else 48.dp,
                    onClick = favorite.toggle)
            }
            if (!albumLayout) ClassicIcon(MeloXSymbol.MoreVertical, "更多操作", ink, enabled,
                Modifier.playerMoreAnchor().dockPart(DockPart.More), width = if (narrow) 36.dp else 42.dp,
                rotation = 90f, onClick = onMore)
        }
    }
}

@Composable
private fun ClassicMiniLyric(state: MeloXPlaybackUiState, ink: Color, enabled: Boolean, open: () -> Unit, expansion: () -> Float,
    bilingual: Boolean = false,
) {
    val lyric = rememberAlternativeLyrics(state, enabled && state.hasMedia)
    val current = lyric.lines.getOrNull(lyric.index)?.text?.takeIf { it.isNotBlank() }
    val title = current ?: if (lyric.loading) "正在载入歌词…" else "查看歌词"
    val translation = lyric.lines.getOrNull(lyric.index)?.translation?.takeIf {
        bilingual && MeloXSettingsRuntime.showLyricTranslation && it.isNotBlank() && it != title
    }
    Crossfade(title to translation, animationSpec = tween(220), modifier = Modifier.fillMaxWidth().graphicsLayer {
        alpha = dockReveal(expansion(), .45f, .80f)
    }.clickable(enabled = enabled, onClick = open), label = "当前歌词") {
        Column {
            Text(it.first, color = ink.copy(if (bilingual) .94f else .69f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                fontWeight = if (bilingual) FontWeight.Medium else FontWeight.Normal,
                fontSize = if (bilingual) 16.sp else 14.sp, lineHeight = 20.sp)
            it.second?.let { text ->
                Text(text, color = ink.copy(.67f), fontSize = 13.sp, lineHeight = 18.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun ClassicTransport(
    state: MeloXPlaybackUiState, ink: Color, accent: Color, enabled: Boolean, compact: Boolean,
) {
    val play = state.isPlaying
    val once = state.repeatMode == Player.REPEAT_MODE_ONE
    val repeat = state.repeatMode != Player.REPEAT_MODE_OFF
    val button by animateColorAsState(
        if (play) ink.copy(alpha = .15f) else accent, tween(230), label = "播放底色",
    )
    BoxWithConstraints(Modifier.widthIn(max = 384.dp).fillMaxWidth()) {
        val icon = minOf(48.dp, maxWidth / 6f)
        val height = if (compact) 46.dp else 56.dp
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically) {
            ClassicIcon(MeloXSymbol.Shuffle, "随机播放", if (state.shuffleEnabled) accent else ink,
                enabled, width = icon, height = height, glyph = 21.dp) { state.toggleShuffle() }
            ClassicIcon(MeloXSymbol.Previous, "上一首", ink, enabled, Modifier.dockPart(DockPart.Previous),
                filled = true, width = icon, height = height) { state.previous() }
            ClassicIcon(if (play) MeloXSymbol.Pause else MeloXSymbol.Play, if (play) "暂停" else "播放",
                if (play) ink else if (accent == Color(0xffd7c5ff)) Color(0xff2e1848) else MaterialTheme.colorScheme.onPrimary,
                enabled, Modifier.dockPart(DockPart.Play).background(button, CircleShape),
                filled = true, width = icon * 2, height = height, glyph = 25.dp) { state.togglePlayPause() }
            ClassicIcon(MeloXSymbol.Next, "下一首", ink, enabled, Modifier.dockPart(DockPart.Next),
                filled = true, width = icon, height = height) { state.next() }
            ClassicIcon(if (once) MeloXSymbol.RepeatOne else MeloXSymbol.Repeat, "循环模式",
                if (repeat) accent else ink, enabled, width = icon, height = height, glyph = 21.dp) {
                state.cycleRepeatMode()
            }
        }
    }
}

@Composable
private fun ClassicBar(
    state: MeloXPlaybackUiState, ink: Color, accent: Color, enabled: Boolean, dismiss: () -> Unit,
    change: (MeloXNowPlayingPage) -> Unit, showSheet: (ClassicSheet) -> Unit,
) {
    val wash = ink.copy(.105f)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val side = minOf(48.dp, (maxWidth - 12.dp).coerceAtLeast(1.dp) / 5)
        val iconSpacing = if (maxWidth >= 274.dp) 4.dp else 0.dp
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween) {
            ClassicIcon(MeloXSymbol.ChevronLeft, "收起播放器", ink, enabled,
                Modifier.playerControlGlass(wash, enabled = enabled), width = side, rotation = -90f, onClick = dismiss)
            Row(Modifier.playerControlGlass(wash, enabled = enabled),
                horizontalArrangement = Arrangement.spacedBy(iconSpacing)) {
                ClassicIcon(MeloXSymbol.Clock, "定时关闭", if (state.sleepTimerEndRealtimeMs > System.currentTimeMillis()) accent else ink,
                    enabled, width = side, glyph = 21.dp) { showSheet(ClassicSheet.Sleep) }
                ClassicIcon(MeloXSymbol.Lyrics, "歌词", ink, enabled, width = side, glyph = 21.dp) {
                    change(MeloXNowPlayingPage.Lyrics)
                }
                ClassicIcon(MeloXSymbol.Queue, "播放队列", ink, enabled, Modifier.dockPart(DockPart.Queue),
                    width = side, glyph = 21.dp) { change(MeloXNowPlayingPage.Queue) }
                ClassicIcon(null, "均衡器", ink, enabled, width = side, glyph = 21.dp) { showSheet(ClassicSheet.Effects) }
            }
        }
    }
}

@Composable
private fun ClassicIcon(
    symbol: MeloXSymbol?, label: String, ink: Color, enabled: Boolean, modifier: Modifier = Modifier,
    filled: Boolean = false, width: Dp = 48.dp, height: Dp = 48.dp, glyph: Dp = 24.dp, rotation: Float = 0f,
    onClick: () -> Unit,
) {
    val haptic = rememberPlayerButtonHaptic()
    Box(modifier.size(width, height).clip(CircleShape).semantics { contentDescription = label }
        .clickable(enabled = enabled, role = Role.Button) { haptic(); onClick() },
        contentAlignment = Alignment.Center) {
        if (symbol == null) {
            Canvas(Modifier.size(glyph)) {
                val stroke = size.width * .084f
                for (i in 0..2) {
                    val y = size.height * (.2f + i * .30f)
                    val x = size.width * if (i == 1) .34f else .66f
                    val r = size.width * .115f
                    drawLine(ink, Offset(stroke, y), Offset(x - r, y), stroke, StrokeCap.Round)
                    drawLine(ink, Offset(x + r, y), Offset(size.width - stroke, y), stroke, StrokeCap.Round)
                    drawCircle(ink, r, Offset(x, y), style = androidx.compose.ui.graphics.drawscope.Stroke(stroke))
                }
            }
        } else MeloXSymbolIcon(symbol, Modifier.size(glyph).rotate(rotation), ink,
            if (filled) MeloXSymbolVariant.Fill else MeloXSymbolVariant.Regular, glyph.value.sp)
    }
}

@Composable
internal fun CoverEffectsSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    SongGlassSheet(onDismiss) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(horizontal = 22.dp, vertical = 16.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("均衡器", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                MeloXGlassIconButton(MeloXSymbol.Xmark, onDismiss, Modifier.size(48.dp), contentDescription = "关闭均衡器")
            }
            EqualizerSettings(context)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ClassicOptions(kind: ClassicSheet, state: MeloXPlaybackUiState, dismiss: () -> Unit) {
    val context = LocalContext.current
    ModalBottomSheet(onDismissRequest = dismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(horizontal = 22.dp, vertical = 16.dp).navigationBarsPadding()) {
            Text(if (kind == ClassicSheet.Sleep) "定时关闭" else "均衡器", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(14.dp))
            if (kind == ClassicSheet.Effects) {
                EqualizerSettings(context)
            } else {
                val end = state.sleepTimerEndRealtimeMs
                var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
                LaunchedEffect(end) {
                    while (end > now) { delay(1_000); now = System.currentTimeMillis() }
                }
                if (end > now) {
                    TextButton(onClick = { state.cancelSleepTimer(); dismiss() }) {
                        Text("取消定时 · 剩余 ${classicTime(end - now)}")
                    }
                }
                listOf(10, 15, 30, 45, 60, 90).forEach { minutes ->
                    Text("$minutes 分钟", Modifier.fillMaxWidth().clickable {
                        state.setSleepTimer(minutes)
                        dismiss()
                    }.padding(vertical = 14.dp))
                }
            }
        }
    }
}

@Composable
internal fun rememberCoverWash(url: String?): Color {
    val context = LocalContext.current.applicationContext
    val palette by produceState(ArtworkDynamicPaletteProvider.peek(url), url) {
        value = ArtworkDynamicPaletteProvider.paletteFor(context, url)
    }
    val target = remember(palette) {
        val colors = palette ?: ArtworkDynamicPalette.Fallback
        val vivid = colors.cells.maxByOrNull {
            maxOf(it.red, it.green, it.blue) - minOf(it.red, it.green, it.blue)
        } ?: colors.average
        val tint = androidx.compose.ui.graphics.lerp(colors.average, vivid, .68f)
        // Retain hue and cap luminance under the white metadata, even for white covers.
        val luminance = tint.red * .2126f + tint.green * .7152f + tint.blue * .0722f
        androidx.compose.ui.graphics.lerp(tint, Color(0xff101021), (.18f + (luminance - .36f).coerceAtLeast(0f) * .74f))
    }
    return animateColorAsState(target, meloXPlayerPageSpec(), label = "封面底色").value
}
