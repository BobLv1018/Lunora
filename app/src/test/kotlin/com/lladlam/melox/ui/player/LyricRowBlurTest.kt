package com.lladlam.melox.ui.player

import com.lladlam.melox.ui.settings.MeloXLyricsRenderingQuality
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricRowBlurTest {
    private val high = MeloXLyricsRenderingQuality.High

    @Test
    fun lyricsStaySharpUntilThereIsAFocus() {
        assertEquals(0, lyricRowDistance(4, -1, emptySet()))
        assertEquals(0f, lyricRowBlurDp(0, 6f, 1.5f, high), 0f)
    }

    @Test
    fun simpleTimestampsUseTheHighlightedLineSymmetrically() {
        assertEquals(1, lyricRowDistance(3, 4, emptySet()))
        assertEquals(0, lyricRowDistance(4, 4, emptySet()))
        assertEquals(1, lyricRowDistance(5, 4, emptySet()))
    }

    @Test
    fun concurrentVocalsAreAllClearAndOtherRowsUseTheNearestSinger() {
        val active = setOf(4, 7)
        assertEquals(0, lyricRowDistance(4, 7, active))
        assertEquals(0, lyricRowDistance(7, 7, active))
        assertEquals(1, lyricRowDistance(5, 7, active))
        assertEquals(1, lyricRowDistance(6, 7, active))
        assertEquals(2, lyricRowDistance(9, 7, active))
    }

    @Test
    fun blurIncreasesWithDistanceAndRespectsTheQualityBudget() {
        for (quality in MeloXLyricsRenderingQuality.entries) {
            val radii = (0..12).map { lyricRowBlurDp(it, 0f, 1f, quality) }
            assertEquals(0f, radii.first(), 0f)
            assertTrue(radii[1] > 0f && radii[2] > radii[1])
            assertTrue(radii.zipWithNext().all { (a, b) -> b >= a })
            assertEquals(if (quality == MeloXLyricsRenderingQuality.Low) 2.5f else 6f, radii.last(), 0f)
        }
    }

    @Test
    fun disabledBlurAlwaysWinsOverEdgeEffects() {
        assertEquals(0f, lyricRowBlurDp(5, 6f, 0f, high), 0f)
        assertEquals(0f, lyricRowBlurDp(5, 6f, Float.NaN, high), 0f)
        assertEquals(1.5f, lyricRowBlurDp(1, 0f, 1f, high), 0f)
        assertEquals(3f, lyricRowBlurDp(1, 3f, 1f, high), 0f)
        assertEquals(1.5f, lyricRowBlurDp(1, 3f, .5f, high), 0f)
    }
}
