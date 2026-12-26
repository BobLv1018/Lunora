package com.lladlam.melox.ui.glass

import androidx.compose.ui.graphics.Color
import org.junit.Assert.*
import org.junit.Test

class GlassContentContrastTest {
    @Test fun historyAndCloudWashesUseTheThemeBeforeEnforcingOpacity() {
        for (clarity in listOf(0f, 50f, 100f)) {
            val soft = GlassProfile(GlassStyle.Soft).with(GlassDial.Clarity, clarity)
            for (alpha in listOf(.035f, .045f, .055f, .06f, .12f)) {
                val night = soft.contentSurface(Color.White.copy(alpha = alpha), Color(0xff151518))
                val day = soft.contentSurface(Color.Black.copy(alpha = alpha), Color(0xfffdfdfe))
                assertTrue(night.alpha >= .57f && day.alpha >= .57f)
                assertTrue(maxOf(night.red, night.green, night.blue) < .22f)
                assertTrue(minOf(day.red, day.green, day.blue) > .85f)
            }
            assertEquals(Color.Transparent, soft.contentSurface(Color.Transparent, Color.White))
            assertEquals(Color.Red, soft.contentSurface(Color.Red, Color.Black))
            val accent = Color.Blue.copy(alpha = .12f)
            assertEquals(soft.surface(accent), soft.contentSurface(accent, Color.Black))
        }
    }

    @Test fun cardsHaveAReadableBackingEvenAtMaximumClarity() {
        val soft = GlassProfile(GlassStyle.Soft).with(GlassDial.Clarity, 100f)
        for (base in listOf(Color.White, Color.Black)) {
            val panel = base.copy(alpha = .12f)
            assertTrue(soft.contentSurface(panel).alpha > .57f)
            assertTrue(soft.surface(panel).alpha < .01f)
        }
    }

    @Test fun explicitTransparencyAccentAndLiquidKeepTheirOriginalRendering() {
        val liquid = GlassProfile(GlassStyle.Liquid)
        val soft = GlassProfile(GlassStyle.Soft)
        assertEquals(Color.Transparent, soft.contentSurface(Color.Transparent))
        assertEquals(Color.Unspecified, soft.contentSurface(Color.Unspecified))
        assertEquals(Color.Red, soft.contentSurface(Color.Red))
        val panel = Color.Black.copy(alpha = .12f)
        assertEquals(liquid.surface(panel), liquid.contentSurface(panel))
    }
}
