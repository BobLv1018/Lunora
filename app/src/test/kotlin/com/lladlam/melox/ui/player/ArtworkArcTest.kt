package com.lladlam.melox.ui.player

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtworkArcTest {
    private val player = Rect(96f, 360f, 984f, 1248f)
    private val sources = listOf(
        Rect(60f, 160f, 204f, 304f),
        Rect(60f, 1350f, 204f, 1494f),
        Rect(480f, 2160f, 600f, 2280f),
        Rect(80f, 340f, 884f, 1144f),
        Rect(840f, 740f, 968f, 868f),
    )

    @Test fun arcRetracesAndKeepsAspectRatio() {
        for (start in sources) {
            for (frame in 0..120) {
                val p = frame / 120f
                val forward = artworkArc(start, player, p)
                val reverse = artworkArc(player, start, 1f - p)
                assertEquals(forward.center.x, reverse.center.x, .001f)
                assertEquals(forward.center.y, reverse.center.y, .001f)
                assertEquals(forward.width, forward.height, .001f)
                assertTrue(forward.width > 0f)
            }
        }
    }

    @Test fun midpointIsOffTheStraightLine() {
        for (start in sources) {
            val middle = artworkArc(start, player, .5f)
            val straight = (start.center + player.center) * .5f
            assertTrue((middle.center - straight).getDistance() > 1f)
        }
    }

    @Test fun rowLabelsKeepTheirGapToTheMovingCover() {
        val row = Rect(30f, 1340f, 1050f, 1504f)
        val cover = sources[1]
        for (frame in 0..120) {
            val p = frame / 120f
            val shell = Rect(30f * (1 - p), 1340f * (1 - p), 1050f + 30f * p, 1504f + 800f * p)
            val moving = artworkArc(cover, player, p)
            val element = songElementBounds(row, shell, cover, moving)
            val scale = element.width / row.width
            val titleStart = element.left + (cover.right + 24f - row.left) * scale
            assertEquals(24f * scale, titleStart - moving.right, .001f)
            assertEquals(moving.center.y, element.center.y, .001f)
            assertEquals(row.height * scale, element.height, .001f)
            if (frame == 0) assertEquals(row, element)
        }
    }

    @Test fun posterCaptionTravelsWithBottomOfCover() {
        val card = Rect(80f, 340f, 884f, 1402f)
        val cover = sources[3]
        for (frame in 0..120) {
            val moving = artworkArc(cover, player, frame / 120f)
            val element = songElementBounds(card, player, cover, moving)
            assertEquals(moving.left, element.left, .001f)
            assertEquals(moving.right, element.right, .001f)
            assertEquals(moving.bottom, element.top + element.width, .001f)
            assertEquals(card.height * (moving.width / cover.width), element.height, .001f)
            if (frame == 0) assertEquals(card, element)
        }
    }

    @Test fun numberedAlbumRowUsesTheFullShellWithoutACover() {
        val row = Rect(60f, 1350f, 1020f, 1494f)
        assertEquals(row, songElementBounds(row, row, null, null))
        val element = songElementBounds(row, player, null, null)
        assertEquals(player.width, element.width, .001f)
        assertEquals(player.center.y, element.center.y, .001f)
        assertEquals(row.width / row.height, element.width / element.height, .001f)
    }

    @Test fun clampsSpringOvershootAndHandlesZeroDistance() {
        assertEquals(player, artworkArc(player, player, .5f))
        for (start in sources) {
            assertEquals(start, artworkArc(start, player, -.02f))
            assertEquals(player, artworkArc(start, player, 1.02f))
        }
    }
}
