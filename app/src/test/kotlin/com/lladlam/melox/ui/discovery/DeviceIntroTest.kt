package com.lladlam.melox.ui.discovery
import org.junit.Assert.*
import org.junit.Test
import com.lladlam.melox.ui.layout.*
import androidx.compose.ui.unit.IntSize

class DeviceIntroTest {
    @Test fun greetingsDifferAcrossDevicesAndTimeOfDay() {
        for (hour in 0..23) assertNotEquals(launchGreeting(hour,true), launchGreeting(hour,false))
        for (tv in listOf(false,true)) assertEquals(6, (0..23).map { launchGreeting(it,tv) }.distinct().size)
    }
    @Test fun firstFrameUsesCurrentWindowRatherThanNativePixelCount() {
        val phone = LunoraViewport(IntSize(1200,2600),3f,false)
        assertEquals(WindowPresentation.Portrait,phone.presentation(false))
        assertEquals(WindowPresentation.Landscape,phone.copy(pixels=IntSize(2600,1200)).presentation(false))
        val tablet = LunoraViewport(IntSize(2400,1600),2f,false)
        assertEquals(WindowPresentation.Large,tablet.presentation(false))
        assertEquals(WindowPresentation.Television,tablet.presentation(true))
        assertEquals(WindowPresentation.Portrait,tablet.copy(pixels=IntSize(760,1500), multiWindow=true).presentation(false))
    }
}
