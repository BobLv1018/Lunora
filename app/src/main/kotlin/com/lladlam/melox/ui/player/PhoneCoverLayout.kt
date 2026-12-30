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
)

internal fun phoneCoverLayout(
    shell: MeloXPlayerShell, width: Dp, height: Dp, side: Dp, top: Dp, fontScale: Float,
): PhoneCoverLayout {
    val compact = height < 620.dp
    val immersive = shell == MeloXPlayerShell.ImmersiveCover
    val vinyl = shell == MeloXPlayerShell.Vinyl
    val album = shell == MeloXPlayerShell.AlbumCover
    // One row of five transport buttons below the scrubber. Leave the rest to the sleeve.
    val controls = if (compact) 124.dp else 148.dp
    val controlsTop = height - controls - (if (compact) 6.dp else 14.dp)
    val preview = if (shell == MeloXPlayerShell.Standard) (if (compact) 44.dp else 58.dp) else 0.dp
    val header = 62.dp * fontScale.coerceIn(1f, 1.5f)
    if (album) {
        // The glass back/menu row is outside the artwork and never covers it.
        val topRow = 56.dp
        val gap = if (compact) 12.dp else 20.dp
        val room = (controlsTop - topRow - header - gap - 4.dp).coerceAtLeast(1.dp)
        val edge = minOf(width, room)
        val y = topRow + (room - edge) / 2
        return PhoneCoverLayout(y + edge + gap, header, (width - edge) / 2, y,
            edge, controlsTop, controls, 0.dp)
    }
    val headerTop = if (immersive) controlsTop - header - 38.dp else 26.dp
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
        size, controlsTop, controls, preview,
    )
}
