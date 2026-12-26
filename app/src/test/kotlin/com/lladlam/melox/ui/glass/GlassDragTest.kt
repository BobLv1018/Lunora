package com.lladlam.melox.ui.glass

import org.junit.Assert.*
import org.junit.Test

class GlassDragTest {
    @Test fun longDragsStayBoundedAndSymmetric() {
        for (span in listOf(1f, 40f, 240f)) {
            for (distance in listOf(0f, 4f, 400f, Float.MAX_VALUE)) {
                val fraction = glassDragFraction(distance, span)
                assertTrue(fraction in 0f..1f)
                assertEquals(-fraction, glassDragFraction(-distance, span), .0001f)
            }
        }
    }

    @Test fun invalidTransformDoesNotMoveTheControl() {
        for (bad in listOf(Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, 0f)) {
            assertEquals(0f, glassDragFraction(bad, 44f), 0f)
            assertEquals(0f, glassDragFraction(12f, bad), 0f)
        }
    }
}
