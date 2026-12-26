package com.lladlam.melox.ui.layout

import com.lladlam.melox.ui.glass.liquidRayFraction
import com.lladlam.melox.ui.player.dockReveal
import org.junit.Assert.*
import org.junit.Test

class NavigationComfortTest {
    @Test fun roundedCornersRespectTheGestureHeight() {
        assertEquals(42f, bottomCornerInset(42f, 0f), .001f)
        assertEquals(0f, bottomCornerInset(42f, 48f), .001f)
        for (r in 0..150) {
            val values = (0..180).map { bottomCornerInset(r.toFloat(), it.toFloat()) }
            assertTrue(values.all { it.isFinite() && it in 0f..r.toFloat() })
            assertTrue(values.zipWithNext().all { (a,b) -> b <= a })
        }
    }

    @Test fun narrowWindowsCanReachOverflow() {
        assertEquals(2, fittingCapsuleCount(6, 98f))
        assertEquals(3, fittingCapsuleCount(3, 600f))
        assertEquals(6, fittingCapsuleCount(0, 600f))
        assertEquals(2, fittingCapsuleCount(0, 0f))
    }

    @Test fun refractionSamplesNeverReverseEvenAtMaximumDispersion() {
        for (travel in listOf(0f, .01f, 1f, 18f, 256f, 65536f)) {
            for (depth in listOf(.1f, 1f, 10f, 500f)) {
                val fraction = liquidRayFraction(depth, travel)
                var previous = -1f
                for (i in 0..1000) {
                    val distance = i * .001f
                    val t = 1f - distance
                    val sample = distance + 1.17f * fraction * t*t*(1.75f - .75f*t)
                    assertTrue(sample > previous && sample <= 1.00001f)
                    previous = sample
                }
            }
        }
        assertEquals(0f, liquidRayFraction(Float.NaN, 1f), 0f)
        assertEquals(0f, liquidRayFraction(1f, Float.POSITIVE_INFINITY), 0f)
    }

    @Test fun expansionSeparatesWithoutStepsAndCanReverseMidFlight() {
        val samples = (0..100).map { dockReveal(it * .01f, 0f, .18f) }
        assertEquals(0f, samples.first(), 0f)
        assertEquals(1f, samples.last(), 0f)
        assertTrue(samples.zipWithNext().all { (a, b) -> b-a in 0f.. .085f })
    }
}
