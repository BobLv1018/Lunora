package com.lladlam.melox.ui.layout

import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.*
import org.junit.Test

class LunoraViewportTest {
    @Test fun televisionUsesHardwareAndInputWithoutHijackingPhones() {
        fun tv(target: String = "auto", system: Boolean = false, leanback: Boolean = false,
            normal: Boolean = true, touch: Boolean = true, dpad: Boolean = true, wide: Boolean = true) =
            useTelevisionShell(target, system, leanback, normal, touch, dpad, wide)
        assertFalse(tv())
        assertTrue(tv(system = true, wide = false, dpad = false))
        assertTrue(tv(leanback = true, wide = false))
        assertTrue(tv(touch = false))
        assertFalse(tv(touch = false, normal = false))
        assertFalse(tv(touch = false, wide = false))
        assertFalse(tv(touch = false, dpad = false))
        assertTrue(tv("tv"))
        assertFalse(tv("mobile", system = true, leanback = true))
    }

    @Test fun postureAndWindowStayIndependentOfShellAndDensity() {
        fun surface(w: Int, h: Int, tv: Boolean = false) =
            LunoraViewport(IntSize(2*w, 2*h), 2f, true).presentation(tv)
        assertEquals(WindowPresentation.Portrait, surface(400, 910))
        assertEquals(WindowPresentation.Landscape, surface(910, 400))
        assertEquals(WindowPresentation.Large, surface(700, 990))
        assertEquals(WindowPresentation.Large, surface(1280, 600))
        assertEquals(WindowPresentation.Television, surface(400, 260, tv = true))
    }

    @Test fun splitUsesAvailableDpAcrossDensitiesAndResize() {
        for (density in listOf(1, 2, 3, 4)) {
            for ((width, height) in listOf(280 to 440, 412 to 330, 512 to 410, 640 to 490,
                679 to 400, 680 to 360, 700 to 359, 840 to 530, 900 to 400, 0 to 0)) {
                val size = IntSize(width * density, height * density)
                val viewport = LunoraViewport(size, density.toFloat(), true)
                val expected = width == 680 || width == 840
                assertEquals(expected, viewport.splitAllowed)
                assertEquals(expected, meloXUsesListDetail(Constraints.fixed(size.width, size.height), true, density.toFloat()))
                assertFalse(meloXUsesListDetail(Constraints.fixed(size.width, size.height), false, density.toFloat()))
            }
        }
        assertFalse(meloXUsesListDetail(Constraints()))
    }

    @Test fun normalWindowsRetainDensityAndMiniWindowsCanFitSixTabs() {
        assertEquals(1f, LunoraViewport(IntSize(1080, 2400), 3f, false).layoutScale, 0f)
        for (width in listOf(240, 255, 300, 320, 340, 360)) {
            val view = LunoraViewport(IntSize(width, 485), 1f, true)
            assertTrue((view.width / view.layoutScale - 16) / 6 >= 53)
        }
    }

    @Test fun artworkAndControlsShareOneNonOverlappingWindowBudget() {
        for (width in 240..880 step 20) for (height in 240..880 step 20) {
            val landscape = width > height
            val scale = playerFitScale(width.toFloat(), height.toFloat(), landscape)
            if (landscape) {
                assertTrue(height / scale >= 363.9f)
                assertTrue(width / scale >= 559.9f)
            } else {
                val coverSpace = height / scale - 30 - 279 - 92 - 8
                assertTrue(coverSpace > 140)
                assertTrue(width / scale - 64 >= 275.9f)
            }
        }
        assertEquals(1f, playerFitScale(390f, 780f, false), 0f)
        assertTrue(playerFitScale(0f, 0f, false).isFinite())
    }
}
