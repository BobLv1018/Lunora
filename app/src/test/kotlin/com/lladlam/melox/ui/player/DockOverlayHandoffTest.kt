package com.lladlam.melox.ui.player

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.*
import org.junit.Test

class DockOverlayHandoffTest {
    @Test fun fixedGlassCannotFloatAcrossAnExpandedShell() {
        assertEquals(1f, capsuleGlassAlpha(1f), 0f)
        assertEquals(0f, capsuleGlassAlpha(2f), 0f)
        assertEquals(0f, capsuleGlassAlpha(Float.NaN), 0f)
        val values = (100..200).map { capsuleGlassAlpha(it / 100f) }
        assertTrue(values.zipWithNext().all { (a, b) -> a >= b })
    }

    @Test fun compactDockRetiresOuterTransportBeforeOverlap() {
        for (part in listOf(DockPart.Previous, DockPart.Next)) {
            assertEquals(0f, dockPartAlpha(part, false, true, .65f), 0f)
            assertEquals(1f, dockPartAlpha(part, true, true, .65f), 0f)
        }
    }

    @Test fun scrubAndReverseNeverDrawBothCopies() {
        for (expanded in listOf(true, false)) {
            for (part in DockPart.entries) {
                for (frame in (0..100) + (100 downTo 0)) {
                    val p = frame / 100f
                    val small = dockPartAlpha(part, expanded, false, p)
                    val large = dockPartAlpha(part, expanded, true, p)
                    assertTrue(small in 0f..1f && large in 0f..1f)
                    if (part != DockPart.Progress) assertEquals(0f, small * large, .0001f)
                    if (!expanded || part != DockPart.Favorite) assertEquals(1f, small + large, .0001f)
                    if (frame == 0) assertEquals(1f, small, 0f)
                    if (frame == 100) assertEquals(1f, large, 0f)
                }
            }
        }
    }

    @Test fun closingShellDoesNotReappearWhenBoundsExactlyMatchDock() {
        val large = Rect(0f, 0f, 400f, 840f)
        val small = Rect(0f, 700f, 400f, 754f)
        var previous = 1f
        for (i in 0..20) {
            val p = i / 20f
            val bounds = Rect(0f,700f - 20f * (1f - p),400f,754f)
            MeloXShellGeom.record(bounds, large, small, p)
            assertTrue(MeloXShellGeom.tailAlpha <= previous)
            previous = MeloXShellGeom.tailAlpha
        }
        assertEquals(0f, previous, .0001f)
        assertEquals(0f, com.lladlam.melox.ui.dockPlayerProgress(true, false, true, false,
            .83f, running = true, closingEnvelope = MeloXShellGeom.tailAlpha), 0f)
        assertEquals(.83f, com.lladlam.melox.ui.dockPlayerProgress(true, false, false, true,
            .83f, running = true, closingEnvelope = MeloXShellGeom.tailAlpha), 0f)
        MeloXShellGeom.record(large, small, large, 1f)
        assertEquals(1f, MeloXShellGeom.tailAlpha, 0f)
    }
}
