package com.lladlam.melox.ui.layout

import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.lladlam.melox.ui.player.calculatePlayerColumns
import org.junit.Assert.*
import org.junit.Test

class DisplayFoldTest {
    @Test fun bookModeUsesTrueSeamEvenOnPortraitFoldable() {
        for (scale in 1..4) for (crease in listOf(0, 8, 32)) {
            val size = IntSize(840 * scale, 900 * scale)
            val left = 370 * scale
            val right = (370 + crease) * scale
            val fold = DisplayFold(true, IntRect(left, 0, right, size.height))
            val result = fitAroundFold(size, scale.toFloat(), fold, true)
            assertEquals(size, result.content.size)
            assertEquals(PaneGap(left, right), result.gap)
            assertTrue(LunoraViewport(size, scale.toFloat(), false, result.gap).splitAllowed)
            val normal = fitAroundFold(size, scale.toFloat(), fold, false)
            assertNull(normal.gap)
            assertEquals(IntRect(right, 0, size.width, size.height), normal.content)
            for (rtl in listOf(false, true)) {
                val actual = calculatePlayerColumns(800.dp, result.gap, scale.toFloat(), 20.dp, rtl, size.width)
                assertEquals((if (rtl) 470 - crease else 370) - 32f, actual.primary.value, .0001f)
                assertEquals(24f + crease, actual.gutter.value, .0001f)
                assertEquals(actual.primary.value / 2, actual.atRest * 800f, .001f)
            }
        }
    }

    @Test fun landscapeColumnCenterDoesNotIncludeTheGutter() {
        for (w in listOf(400, 550, 810, 1200, 1700)) {
            val columns = calculatePlayerColumns(w.dp, null, 2f, 20.dp, false, w * 2)
            assertEquals(24f, columns.gutter.value, 0f)
            assertEquals((w - 24) * .43f / 2f, columns.atRest * w, .001f)
            assertEquals(w / 2f, (columns.atRest + (.5f - columns.atRest)) * w, .001f)
        }
    }

    @Test fun tabletopSubtractsCaptionAndIgnoresStaleRotationEvents() {
        val size = IntSize(900, 1200)
        val crease = DisplayFold(false, IntRect(0, 588, 900, 629))
        val layout = fitAroundFold(size, 1f, crease, true, 32)
        assertEquals(IntRect(0, 597, 900, 1200), layout.content)
        assertNull(layout.gap)
        val rotated = IntSize(1200, 900)
        assertEquals(rotated, fitAroundFold(rotated, 1f, crease, true).content.size)
        val old = DisplayFold(true, IntRect(480, 0, 480, 500))
        assertEquals(size, fitAroundFold(size, 1f, old, true).content.size)
        assertEquals(IntSize.Zero, fitAroundFold(IntSize.Zero, 1f, old, true).content.size)
    }

    @Test fun narrowPanelsNeverProduceAnUnusableSliver() {
        val seam = DisplayFold(true, IntRect(225, 0, 250, 1600))
        val small = fitAroundFold(IntSize(1200, 1600), 2f, seam, true)
        assertEquals(IntRect(250, 0, 1200, 1600), small.content)
        assertFalse(LunoraViewport(IntSize(900, 680), 1f, false, constrainedByFold = true).splitAllowed)
    }
}
