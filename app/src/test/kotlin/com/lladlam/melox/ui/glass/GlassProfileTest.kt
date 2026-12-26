package com.lladlam.melox.ui.glass

import org.junit.Assert.*
import org.junit.Test

class GlassProfileTest {
    @Test fun stockLiquidIsUnchangedAndReturningToDefaultsClearsOverrides() {
        val p = GlassProfile(GlassStyle.Liquid)
        assertTrue(p.original)
        assertEquals(14f, p.blurPx(14f), 0f)
        assertEquals(1f, p.radiusScale, .0001f)
        assertEquals(1f, p.amountScale, .0001f)
        assertEquals(.52f, p.opacity, .0001f)
        for (dial in GlassDial.entries) {
            val adjusted = p.with(dial, if (dial.liquid == dial.max) dial.min else dial.max)
            assertFalse(adjusted.original)
            assertEquals(p, adjusted.with(dial, dial.liquid))
        }
    }

    @Test fun systemMaterialUsesTheViewParameterLayout() {
        val p = GlassProfile(GlassStyle.Soft).with(GlassDial.Refraction, 1.74f)
            .with(GlassDial.Clarity, 85f).with(GlassDial.Direction, 90f)
            .with(GlassDial.Intensity, 25f).with(GlassDial.Spread, 45f)
        val m = p.material(false)
        assertEquals(42, m.size)
        assertEquals(12, p.bloom().size)
        assertEquals(1.74f, m[32], .0001f)
        assertEquals(.15f, m[36], .0001f)
        assertEquals(1f, m[25], .0001f)
        assertEquals(0f, m[26], .0001f)
        assertEquals(.25f, m[28], .0001f)
        assertEquals(.25f, m[30], .0001f)
        assertTrue(m[11] > p.material(true)[11])
        assertEquals(60f, p[GlassDial.SmallBlur], 0f)
        assertEquals(16f, p[GlassDial.LargeBlur], 0f)
    }

    @Test fun extremesAndMalformedPreferencesCannotProduceInvalidShaderInputs() {
        for (style in GlassStyle.entries) {
            for (v in listOf(Float.NaN, Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY,
                    -Float.MAX_VALUE, 0f, 1f, Float.MAX_VALUE)) {
                val p = GlassDial.entries.fold(GlassProfile(style)) { profile, dial -> profile.with(dial, v) }
                for (dial in GlassDial.entries) {
                    assertTrue(p[dial] in dial.min..dial.max)
                    if (!v.isFinite()) assertEquals(dial.default(style), p[dial], 0f)
                }
                assertTrue(p.opacity in 0f..1f)
                assertTrue(p.radiusScale in .1f..1.35f)
                assertTrue(p.amountScale in 0f..2f)
                assertTrue(p.blurPx(32f) in 0f..100f)
                assertTrue(p.material(true).all { it.isFinite() })
                assertTrue(p.bloom().all { it.isFinite() })
            }
        }
    }

    @Test fun bothStylesAllowClearGlassAndNoRefraction() {
        for (style in GlassStyle.entries) {
            val p = GlassProfile(style).with(GlassDial.Clarity, 100f)
                .with(GlassDial.Refraction, 1f)
                .with(GlassDial.SmallBlur, 0f).with(GlassDial.LargeBlur, 0f)
            assertEquals(0f, p.opacity, 0f)
            assertEquals(0f, p.amountScale, 0f)
            assertEquals(0f, p.blurPx(30f), 0f)
        }
    }
}
