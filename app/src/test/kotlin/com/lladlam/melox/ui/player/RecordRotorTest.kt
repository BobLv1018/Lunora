package com.lladlam.melox.ui.player

import com.lladlam.melox.ui.settings.*
import org.junit.Assert.*
import org.junit.Test

class RecordRotorTest {
    @Test fun pauseCoastsToStopAndResumeDoesNotRestart() {
        val rotor = RecordRotor()
        repeat(500) { rotor.advance(.016f, true, 22f) }
        val a = rotor.degrees
        repeat(100) { rotor.advance(.016f, false, 22f) }
        assertTrue(rotor.stopped)
        assertTrue(rotor.degrees in a..(a+3f))
        val b = rotor.degrees
        assertEquals(b, rotor.advance(3f, false, 22f), 0f)
        assertTrue(rotor.advance(.016f, true, 22f) > b)
    }

    @Test fun motionIsFrameRateIndependentBoundedAndResistsClockJumps() {
        fun after(fps: Int) = RecordRotor().apply { repeat(fps*6) { advance(1f/fps, true, 18f) } }
        val r = after(30)
        assertEquals(r.degrees, after(120).degrees, .03f)
        assertEquals(r.degrees, r.advance(Float.NaN, true, 0f), 0f)
        val a = r.degrees
        assertTrue(r.advance(60f, true, 8f)-a < 4.1f)
        repeat(100000) { assertTrue(r.advance(.033f, true, Float.NaN) in 0f..360f) }
        assertEquals(RecordStyle.Cover, RecordStyle.parse("unknown"))
    }

    @Test fun scenePreferencesNeverShareSlotsOrAcceptForeignPaths() {
        val keys = BackgroundScene.entries.flatMap { scene -> listOf(true, false).flatMap { dark ->
            val slot = SceneSlot(scene, dark)
            listOf(slot.key, slot.mask, slot.glass, slot.blur, slot.opacity)
        } }
        assertEquals(20, keys.distinct().size)
        val safe = "a0".repeat(16) + ".jpg"
        assertTrue(SceneGallery.accepts(safe))
        listOf("../$safe", "/$safe", "content://foo", "custom-1.img", "$safe.png", " ").forEach {
            assertFalse(SceneGallery.accepts(it))
        }
    }
}
