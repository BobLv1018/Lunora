package com.lladlam.melox.ui.glass

import com.qyin.liquidglass.GlassMotion
import com.qyin.liquidglass.GlassStyle as QyinStyle
import org.junit.Assert.*
import org.junit.Test

class GlassV3Test {
    private val glass = GlassProfile(GlassStyle.Liquid)

    @Test fun tabModesSeparateGlyphAndTextWithoutMovingAtRest() {
        val lens = glass.with(GlassDial.TabMode, 1f)
        val fixed = glass.with(GlassDial.TabMode, 2f)
        for (icon in listOf(false, true)) {
            assertEquals(1f, glass.tabScale(icon, 0f), 0f)
            assertEquals(1f, glass.tabScale(icon, Float.NaN), 0f)
            assertEquals(1f, fixed.tabScale(icon, 1f), 0f)
            assertTrue(glass.tabScale(icon, .2f) < lens.tabScale(icon, .2f))
            assertEquals(lens.tabScale(icon, 1f), glass.tabScale(icon, 1.2f), .0001f)
        }
        assertEquals(1.12f, glass.tabScale(true, 1f), .0001f)
        assertEquals(1.06f, glass.tabScale(false, 1f), .0001f)
    }

    @Test fun coatingThinsWithoutChangingOriginalSettings() {
        val thick = glass.with(GlassDial.Material, 100f)
        val clear = glass.with(GlassDial.Material, 0f)
        assertTrue(clear.liquidBlurPx(8f, 0f) < glass.liquidBlurPx(8f, 0f))
        assertTrue(thick.liquidBlurPx(8f, 1f) < thick.liquidBlurPx(8f, 0f))
        assertTrue(thick.with(GlassDial.OriginalColor, 100f).liquidBlurPx(8f, 0f) < thick.liquidBlurPx(8f, 0f))
        assertEquals(glass.coat(0f), glass.coat(Float.NaN), 0f)
        assertEquals(100f, thick.liquidBlurPx(1_000f, 0f), 0f)
        assertEquals(0f, glass.with(GlassDial.Frost, 0f).liquidBlurPx(8f, 0f), 0f)
    }

    @Test fun v3OverridesRoundTripAndNeverAffectSoftGlass() {
        val soft = GlassProfile(GlassStyle.Soft)
        for (dial in GlassDial.entries.drop(GlassDial.Material.ordinal)) {
            assertSame(soft, soft.with(dial, dial.max))
            assertEquals(glass, glass.with(dial, dial.max).with(dial, dial.liquid))
            assertEquals(glass, glass.with(dial, Float.POSITIVE_INFINITY))
        }
        assertEquals(soft.blurPx(12f), soft.liquidBlurPx(12f, 1f), 0f)
        assertEquals(1f, soft.tabScale(true, 1f), 0f)
    }

    @Test fun rapidGesturesSettleAtBothDampingExtremes() {
        for (factor in listOf(.65f, 1f, 1.5f)) {
            val style = QyinStyle().apply { damping = factor; release = 2f }
            val motion = GlassMotion(GlassMotion.BUTTON)
            repeat(16) { i ->
                motion.begin(false)
                motion.drag(if (i%2 == 0) .8 else -.8, .1, style)
                repeat(3) { motion.tick(.016, style) }
                motion.end(false, true, style)
            }
            repeat(450) { motion.tick(.016, style) }
            assertFalse(motion.tick(.016, style))
            assertEquals(0f, motion.pressure, .001f)
            assertEquals(1f, motion.sx, .001f)
            assertEquals(1f, motion.sy, .001f)
        }
    }
}
