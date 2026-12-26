package com.lladlam.melox.ui.glass

import com.lladlam.melox.ui.settings.liquidClarity
import com.lladlam.melox.ui.settings.liquidTransparency
import com.qyin.liquidglass.GlassMotion
import com.qyin.liquidglass.GlassStyle as QyinStyle
import org.junit.Assert.*
import org.junit.Test

class LiquidControlsTest {
    @Test fun inactiveLensDoesNotDisplaceTheBackdrop() {
        val liquid = GlassProfile(GlassStyle.Liquid)
        val touch = liquid.copy(timing = LiquidTiming.Touch)
        assertEquals(1f, liquid.lensStrength(0f))
        assertEquals(0f, touch.lensStrength(0f))
        assertEquals(0f, touch.lensStrength(Float.NaN))
        assertEquals(.25f, touch.lensStrength(.25f))
        assertEquals(1f, touch.lensStrength(2f))
        assertEquals(0f, GlassProfile(GlassStyle.Soft).lensStrength(1f))
        assertEquals(0f, liquid.with(GlassDial.Refraction, 1f).amountScale)
    }

    @Test fun waitForRealSizeBeforeCreatingAnOutline() {
        for (bad in listOf(0f, Float.NaN, Float.POSITIVE_INFINITY, -1f)) {
            assertFalse(canDrawLiquidLens(bad, 72f, 2f, 0f, 5f, 10f))
            assertFalse(canDrawLiquidLens(72f, bad, 2f, 0f, 5f, 10f))
            assertFalse(canDrawLiquidLens(72f, 72f, bad, 0f, 5f, 10f))
        }
        assertTrue(canDrawLiquidLens(100f, 72f, 2f, 0f, 5f, 10f))
    }

    @Test fun transparencyRoundTripsEveryStudioTick() {
        for (i in 0..200) {
            val p = GlassProfile(GlassStyle.Liquid).with(GlassDial.Clarity, liquidClarity(i.toFloat()))
            assertEquals(i.toFloat(), liquidTransparency(p[GlassDial.Clarity]), .001f)
        }
        assertEquals(48f, liquidClarity(100f), .0001f)
    }

    @Test fun independentFrostAndOptics() {
        val p = GlassProfile(GlassStyle.Liquid)
        assertEquals(0f, p.with(GlassDial.Frost, 0f).blurPx(16f), 0f)
        assertEquals(32f, p.with(GlassDial.Frost, 200f).blurPx(16f), .001f)
        assertEquals(1f, p.with(GlassDial.Frost, 200f).amountScale, .001f)
        assertEquals(2f, p.with(GlassDial.Thickness, 200f).amountScale, .001f)
        assertEquals(0f, p.with(GlassDial.Refraction, 1f).amountScale, .001f)
    }

    @Test fun presetsControlReflectionOnlyAndRespectTiming() {
        val p = GlassProfile(GlassStyle.Liquid).with(GlassDial.Refraction, 1.26f)
        val gains = LiquidFinish.entries.map { p.copy(finish = it).reflection(0f) }
        assertTrue(gains[1] < gains[0] && gains[0] < gains[2])
        val touch = p.copy(timing = LiquidTiming.Touch)
        assertEquals(0f, touch.reflection(0f), 0f)
        assertEquals(p.reflection(0f), touch.reflection(1f), 0f)
        assertEquals(p.amountScale, touch.amountScale, 0f)
    }

    @Test fun softMaterialIgnoresLiquidOnlyDials() {
        val soft = GlassProfile(GlassStyle.Soft)
        for (dial in GlassDial.entries.filter { it.liquidOnly }) {
            assertEquals(soft, soft.with(dial, dial.max))
        }
        assertEquals(160f, soft[GlassDial.Thickness], 0f)
        assertEquals(1f, soft.frost, 0f)
    }

    @Test fun motionSurvivesReversalAndSettlesAfterCancel() {
        for (speed in listOf(.35f, 1f, 2f)) {
            val style = QyinStyle().apply { follow=speed; release=speed; elasticity=2f; stretch=2f }
            val m = GlassMotion(GlassMotion.BUTTON)
            m.begin(false)
            m.drag(.6,.3,style)
            repeat(8) { m.tick(.016, style) }
            assertTrue(m.dx > 0)
            m.drag(-.7,-.4,style)
            repeat(22) { m.tick(.016, style) }
            assertTrue(m.dx < 0)
            m.end(false,true,style)
            repeat(220) {
                m.tick(.016,style)
                assertTrue(m.sx.isFinite() && m.sy.isFinite() && m.sx > 0f && m.sy > 0f)
            }
            assertFalse(m.tick(.016,style))
            assertEquals(0f, m.dx, .001f)
            assertEquals(1f, m.sx, .001f)
        }
    }

    @Test fun reducedMotionHasNoOvershoot() {
        val style = QyinStyle().apply { reduceMotion = true }
        val m = GlassMotion(GlassMotion.TABS)
        m.begin(true)
        m.position.t = 5.0
        m.tick(.016,style)
        assertEquals(5.0,m.position.x,0.0)
        assertEquals(1f,m.sx,0f)
        m.end(false,false,style)
        assertFalse(m.tick(.016,style))
    }
}
