package com.lladlam.melox.ui.glass

import org.junit.Assert.*
import org.junit.Test

class SliderValuesTest {
    @Test fun endpointsAndReverseDirection() {
        for (x in listOf(-12f, 0f, 20f)) {
            assertEquals(0f, sliderFraction(x, 300f, 20f, true), 0f)
            assertEquals(1f, sliderFraction(x, 300f, 20f, false), 0f)
        }
        for (x in listOf(280f, 300f, 321f)) {
            assertEquals(1f, sliderFraction(x, 300f, 20f, true), 0f)
            assertEquals(0f, sliderFraction(x, 300f, 20f, false), 0f)
        }
        assertEquals(.5f, sliderFraction(150f, 300f, 20f, true), .00001f)
    }

    @Test fun fastFlickPreservesBothEndpointsAndGrabPoint() {
        for (down in listOf(135f, 150f, 168f)) {
            fun get(x: Float) = sliderFraction(draggedThumbX(x, down, 150f, 300f, 20f), 300f, 20f, true)
            assertEquals(.5f, get(down), 0f)
            assertEquals(1f, get(280f), 0f)
            assertEquals(0f, get(20f), 0f)
            assertTrue((0..300).map { get(it.toFloat()) }.zipWithNext().all { (a,b) -> a <= b && b - a < .005f })
        }
    }

    @Test fun snapNeverLosesMaximumOrPropagatesInvalidValues() {
        for (dial in GlassDial.entries) {
            val range = dial.min..dial.max
            assertEquals(dial.max, quantizeMeloXSliderValue(dial.max, range, dial.step), 0f)
            assertEquals(dial.min, quantizeMeloXSliderValue(Float.NaN, range, dial.step), 0f)
        }
        assertEquals(1f, quantizeMeloXSliderValue(.997f, 0f..1f, .01f), 0f)
        assertEquals(1f, quantizeMeloXSliderValue(.999f, 0f..1f, .3f), 0f)
    }

    @Test fun samplingAndBloomRespectMaterialControls() {
        val p = GlassProfile(GlassStyle.Soft)
        assertEquals(120, p.samplingRadius(3f))
        assertEquals(.1f, p.bloom()[5], .00001f)
        assertEquals(0, p.with(GlassDial.SmallBlur, 0f).with(GlassDial.LargeBlur, 0f).samplingRadius(3f))
        assertEquals(400, p.samplingRadius(12f))
    }
}
