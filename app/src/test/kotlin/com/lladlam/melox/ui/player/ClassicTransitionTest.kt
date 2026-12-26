package com.lladlam.melox.ui.player

import org.junit.Assert.*
import org.junit.Test

class ClassicTransitionTest {
    @Test fun miniDiscSurvivesInterruptionInBothDirections() {
        for (p in listOf(0f, .18f, .82f, .58f, .95f, .43f, 1f, 0f)) {
            assertEquals(1f, recordSurfaceFraction(p, 0f, false), 0f)
            assertEquals(recordRevealFraction(p), recordSurfaceFraction(p, 0f, true), .0001f)
            assertEquals(0f, recordSurfaceFraction(p, 1f, true), 0f)
        }
    }

    @Test fun smallLyricHeaderReturnsToTheSelectedDisc() {
        val t = (0..100).map { recordSurfaceFraction(it / 100f, 1f, false) }
        assertEquals(1f, t.first(), 0f)
        assertEquals(0f, t.last(), 0f)
        assertTrue(t.zipWithNext().all { (a,b) -> a >= b })
        for (s in listOf(Float.NaN, 2f, -1f, .2f, .8f)) {
            assertTrue(recordSurfaceFraction(s, s, true) in 0f..1f)
            assertTrue(recordSurfaceFraction(s, s, false) in 0f..1f)
        }
    }

    @Test fun queueRequiresDeliberateUpwardMovement() {
        assertTrue(opensClassicQueue(9f, -110f, 70f))
        assertFalse(opensClassicQueue(0f, 110f, 70f))
        assertFalse(opensClassicQueue(0f, -20f, 70f))
        assertFalse(opensClassicQueue(100f, -110f, 70f))
    }

    @Test fun seeksRejectUnknownTimeAndReachActualEndpoints() {
        assertNull(classicSeekPosition(.2f, -1L))
        assertNull(classicSeekPosition(.2f, 0L))
        assertNull(classicSeekPosition(Float.NaN, 3711))
        assertEquals(0L, classicSeekPosition(-.3f, 3711))
        assertEquals(1856L, classicSeekPosition(.5f, 3711))
        assertEquals(3711L, classicSeekPosition(1.05f, 3711))
        assertEquals("0:00", classicTime(-1))
        assertEquals("60:09", classicTime(3609001))
    }
}
