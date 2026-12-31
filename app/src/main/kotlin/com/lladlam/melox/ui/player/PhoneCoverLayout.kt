package com.lladlam.melox.ui.player

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.lladlam.melox.ui.settings.MeloXPlayerShell

/** Coordinates relative to the safe, horizontally inset viewport. Only the artwork can bleed. */
internal data class PhoneCoverLayout(
    val headerTop: Dp,
    val headerHeight: Dp,
    val x: Dp,
    val y: Dp,
    val edge: Dp,
    val controlsTop: Dp,
    val controlsHeight: Dp,
    val previewHeight: Dp,
    val compactControls: Boolean,
)

internal fun phoneCoverLayout(
    shell: MeloXPlayerShell, width: Dp, height: Dp, side: Dp, top: Dp, fontScale: Float,
): PhoneCoverLayout {
    val compact = height < 620.dp || width < 252.dp
    val immersive = shell == MeloXPlayerShell.ImmersiveCover
    val vinyl = shell == MeloXPlayerShell.Vinyl
    val album = shell == MeloXPlayerShell.AlbumCover
    // The viewport already excludes navigation bars. Budget all four rows of the
    // shared controls, including the optional volume slot and the page selector.
    val controls = if (compact) (52 + 14 + 70 + 22 + 42 + 3 + 42 + 1).dp
        else MeloXNowPlayingControlsHeight.dp
    val controlsTop = height - controls
    val preview = if (shell != MeloXPlayerShell.Standard) 0.dp
        else if (height < 510.dp) 28.dp else 42.dp * fontScale.coerceIn(1f, 1.5f)
    val header = 62.dp * fontScale.coerceIn(1f, 1.5f)
    if (album) {
        // The glass back/menu row is outside the artwork and never covers it.
        val topRow = 56.dp
        val gap = if (compact) 12.dp else 20.dp
        val room = (controlsTop - topRow - header - gap - 16.dp).coerceAtLeast(1.dp)
        val edge = minOf(width, room)
        val y = topRow + (room - edge) / 2
        return PhoneCoverLayout(y + edge + gap, header, (width - edge) / 2, y,
            edge, controlsTop, controls, 0.dp, compact)
    }
    val headerTop = if (immersive) controlsTop - header - 8.dp else 26.dp
    val start = headerTop + header + 8.dp
    val room = (controlsTop - preview - start - 8.dp).coerceAtLeast(1.dp)
    val size = when {
        immersive -> maxOf(width + side * 2, minOf(headerTop + top + 16.dp, (width + side * 2) * 1.22f))
        vinyl -> minOf(width * 1.12f, room)
        else -> minOf(width, room)
    }
    return PhoneCoverLayout(
        headerTop, header, (width - size) / 2 + if (vinyl) size * .08f else 0.dp,
        if (immersive) -top else start + (room - size) / 2,
        size, controlsTop, controls, preview, compact,
    )
}

/** The lyric renderer reserves at most 48% at its lower edge. On taller screens
 * keep its viewport fixed across idle/wake so its scrolling anchor never moves.
 * A short viewport uses physical padding instead, including for empty lyrics. */
internal fun PhoneCoverLayout.stableLyricFocus(viewport: Dp, requested: Float): Float? {
    if (viewport <= 0.dp || controlsHeight > viewport * .46f) return null
    val ceiling = (viewport - controlsHeight - 64.dp) / viewport
    return requested.coerceIn(.05f, ceiling.coerceAtLeast(.05f))
}
