package com.lladlam.melox.ui.onboarding

import com.lladlam.melox.ui.onboarding.LanyinMotionTier.*
import org.junit.Assert.assertEquals
import org.junit.Test

class InitialEffectsTest {
    @Test fun displayLoadAndCpuLimitTheTier() {
        fun tier(ram: Int = 12000, cores: Int = 8, heap: Int = 512, pixels: Long = 2400000, entry: Boolean = false, low: Boolean = false) =
            LanyinPerformance.hardwareTier(ram, low, cores, heap, pixels, entry)
        assertEquals(High, tier())
        assertEquals(Low, tier(low = true))
        assertEquals(Low, tier(ram = 2048))
        assertEquals(Low, tier(cores = 2))
        assertEquals(Low, tier(heap = 128))
        assertEquals(Mid, tier(entry = true))
        assertEquals(Mid, tier(cores = 4))
        assertEquals(Mid, tier(heap = 256, pixels = 8294400))
        assertEquals(Low, tier(cores = 4, pixels = 8294400))
    }

    @Test fun samplingRespectsHardwareCeiling() {
        assertEquals(Mid, LanyinPerformance.refineTier(Mid, LanyinFrameSample(0f, 9f, 90)))
        assertEquals(High, LanyinPerformance.refineTier(High, LanyinFrameSample(.6f, 30f, 5)))
        assertEquals(Mid, LanyinPerformance.refineTier(High, LanyinFrameSample(.2f, 20f, 90)))
        assertEquals(Low, LanyinPerformance.refineTier(High, LanyinFrameSample(.4f, 26f, 90)))
    }
}