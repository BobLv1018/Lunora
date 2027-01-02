package com.lladlam.melox.ui.player

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneLandscapePlayerTest {
    @Test fun boundsLeaveRoomForArtworkSeekTransportAndSafeEdges() {
        for (width in listOf(520, 600, 640, 720, 840, 920, 1040)) {
            for (height in listOf(254, 280, 320, 365, 380, 411, 478)) {
                for (volume in listOf(false, true)) {
                    val cols = calculatePlayerColumns(width.dp, null, 1f, 0.dp, false, width)
                    val right = width.dp - cols.primary - cols.gutter
                    val d = landscapeDeck(cols.primary, right, height.dp, volume, 1.5f)
                    assertTrue(d.detailEdge > 64.dp)
                    assertTrue(d.detailEdge <= d.fullEdge && d.fullEdge <= cols.primary)
                    assertTrue(d.leftControls >= 122.dp)
                    assertTrue(d.detailEdge + d.leftControls + 12.dp <= height.dp)
                    assertTrue(d.header + 48.dp + 100.dp <= height.dp)
                    assertTrue(!d.volumeBesideSelector || volume && right >= 382.dp)
                }
            }
        }
    }

    @Test fun widePhoneGivesVolumeItsOwnLaneBesideTheSelector() {
        val wide = landscapeDeck(330.dp, 420.dp, 348.dp, true, 1f)
        assertTrue(wide.volumeBesideSelector)
        assertEquals(212.dp, wide.detailEdge)
        val narrow = landscapeDeck(268.dp, 350.dp, 348.dp, true, 1f)
        assertEquals(164.dp, narrow.leftControls)
        assertEquals(170.dp, narrow.detailEdge)
        val disabled = landscapeDeck(268.dp, 350.dp, 348.dp, false, 1f)
        assertEquals(122.dp, disabled.leftControls)
        assertTrue(!disabled.volumeBesideSelector)
    }
}
