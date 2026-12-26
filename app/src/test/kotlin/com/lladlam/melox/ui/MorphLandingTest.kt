package com.lladlam.melox.ui

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.*
import org.junit.Test

class MorphLandingTest {
    @Test fun rejectDetachedOrInvalidBounds() {
        assertFalse(isUsableMorphRect(Rect.Zero))
        assertFalse(isUsableMorphRect(Rect(0f, 65f, 80f, 65.5f)))
        assertFalse(isUsableMorphRect(Rect(Float.NaN, 2f, 42f, 300f)))
        assertFalse(isUsableMorphRect(Rect(2f, 2f, Float.POSITIVE_INFINITY, 300f)))
        assertTrue(isUsableMorphRect(Rect(-8f, 10f, 250f, 92f)))
    }

    @Test fun cardsPillsAndPartiallyClippedSourcesLandAtBothEndpoints() {
        val target = Rect(0f, 0f, 1220f, 2656f)
        val result = FloatArray(7)
        for (source in listOf(
            Rect(-215f, 800f, 268f, 1368f),
            Rect(1120f, 184f, 1180f, 244f),
            Rect(60f, 2250f, 1160f, 2400f),
            Rect(104f, -580f, 1116f, 233f),
            Rect(604f, 1032f, 1334f, 1925f),
        )) {
            for (step in -2..102) {
                computeArcBelowMorphGeometry(source.left, source.top, source.right, source.bottom,
                    target.left, target.top, target.right, target.bottom, target.width, target.height, step / 100f, result)
                assertTrue(result.all { it.isFinite() })
                assertTrue(result[2] > result[0] && result[3] > result[1])
                val expected = when {
                    step <= 0 -> source
                    step >= 100 -> target
                    else -> continue
                }
                assertEquals(expected.left, result[0], .001f)
                assertEquals(expected.top, result[1], .001f)
                assertEquals(expected.right, result[2], .001f)
                assertEquals(expected.bottom, result[3], .001f)
            }
        }
    }
}
