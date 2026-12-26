package com.lladlam.melox.ui.player.headset

import io.github.omegadestroyer.pairfree.protocol.xiaomi.*
import org.junit.Assert.*
import org.junit.Test

class XiaomiControllerTest {
    private fun config(id: Int, vararg bytes: Int) = XiaomiItem(id, octets(*bytes)).bytes()
    private fun read(seq: Int, id: Int) = XiaomiFrame.command(XiaomiFrame.APP_SETTINGS, XiaomiFrame.GET_CONFIG, seq, octets(0,id))

    @Test fun sameGenerationIsNotSameProduct() {
        val x = requireNotNull(XiaomiModels.fromName("LE-小米 Buds 5 Pro"))
        val r = requireNotNull(XiaomiModels.fromName("Redmi Buds 5 Pro"))
        val w = requireNotNull(XiaomiModels.fromName("Xiaomi Buds 5 Pro Wi-Fi"))
        assertEquals("Xiaomi Buds 5 Pro", x.name)
        assertNotEquals(x,r)
        assertNotEquals(w,x)
        assertNotEquals(XiaomiProducts.byName(x.name)?.id, XiaomiProducts.byName(r.name)?.id)
        assertNotNull(XiaomiProducts.byName(w.name))
        assertNull(XiaomiModels.fromName("Xiaomi Buds 5 Pro Max"))
        assertNull(XiaomiModels.fromName("Xiaomi 15 Pro"))
    }

    @Test fun blankUntilReportAndProbeActualValues() {
        val model = requireNotNull(XiaomiModels.fromName("Xiaomi Buds 5 Pro"))
        val driver = XiaomiSession(model)
        val controller = XiaomiController(model,driver)
        assertTrue(controller.snapshot().controls.isEmpty())
        val bytes = XiaomiFrame.answer(read(2,11), config(11,1,0) + config(4,1)).bytes()
        driver.feed(bytes.copyOfRange(0,6))
        assertFalse(controller.snapshot().detected)
        driver.feed(bytes.copyOfRange(6,bytes.size))
        val result = controller.snapshot()
        assertEquals(1,result.controls[Setting.Noise]?.current)
        assertTrue(result.allows(Setting.Noise,2))
        assertFalse(result.allows(Setting.Noise,4))
        assertEquals(1,result.controls[Setting.Dual]?.current)
        assertNull(result.controls[Setting.Latency])
    }

    @Test fun hardwareWithoutAncIgnoresSpuriousNoiseReply() {
        for (name in listOf("Redmi Buds 6 Play","REDMI Buds 8 Active","Xiaomi OpenWear Stereo")) {
            val model = requireNotNull(XiaomiModels.fromName(name))
            val driver = XiaomiSession(model)
            driver.feed(XiaomiFrame.answer(read(3,11), config(11,1,0)).bytes())
            assertNull(XiaomiController(model,driver).snapshot().controls[Setting.Noise])
        }
    }

    @Test fun readbackMustMatchRequest() {
        val controller = XiaomiController(requireNotNull(XiaomiModels.fromName("Xiaomi Buds 5 Pro")))
        val r = read(8,11)
        fun matches(response: XiaomiFrame) = controller.confirmed(r.bytes(), response)
        assertTrue(matches(XiaomiFrame.answer(r,config(11,2,1))))
        assertFalse(matches(XiaomiFrame.answer(read(9,11),config(11,2,1))))
        assertFalse(matches(XiaomiFrame.answer(r,config(11,2))))
        assertFalse(matches(XiaomiFrame.answer(r,config(4,1))))
        assertFalse(matches(XiaomiFrame.answer(r,config(11,2,1),1)))
    }
}
