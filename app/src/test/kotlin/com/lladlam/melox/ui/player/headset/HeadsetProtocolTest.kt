package com.lladlam.melox.ui.player.headset

import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.io.IOException
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class HeadsetProtocolTest {
    private fun h(name: String = "FreeBuds Pro 3") = HuaweiProtocol(requireNotNull(HeadsetCatalog.identify(name)))
    private fun frame(command: Int, vararg values: Pair<Int, ByteArray>) = HuaweiProtocol.packet(command, *values)

    @Test fun catalogAndFamilies() {
        val ids = HeadsetCatalog.models
        assertEquals(41, ids.size)
        ids.forEach { assertEquals(it,HeadsetCatalog.identify(it.title)) }
        assertEquals("T0017",HeadsetCatalog.identify("FreeClip")?.variants)
        assertEquals("T0027",HeadsetCatalog.identify("LE-HUAWEI FreeClip 2")?.variants)
        assertEquals("HUAWEI FreeClip",HeadsetCatalog.identify("T0017")?.title)
        assertNull(HeadsetCatalog.identify("T0016")) // shared by several devices
        listOf("小米真无线蓝牙耳机 Air 2", "Mi True Wireless Earbuds Basic", "FlipBuds Pro",
            "Xiaomi OpenWear Stereo", "Xiaomi Buds 5 Pro").forEach {
            assertEquals(HeadsetBrand.Xiaomi,HeadsetCatalog.identify(it)?.brand)
        }
        assertEquals(HeadsetBrand.Redmi,HeadsetCatalog.identify("REDMI Buds 6 Lite")?.brand)
        assertEquals(HeadsetBrand.Poco,HeadsetCatalog.identify("POCO Buds Pro")?.brand)
        listOf("HUAWEI Mate 80", "Xiaomi SU7","Redmi Note 12", "小米音箱","Galaxy Buds 3","AirPods","").forEach {
            assertNull(HeadsetCatalog.identify(it))
        }
    }

    @Test fun wireBatteryAndSideChannels() {
        val h = h()
        val one = frame(0x108, 1 to octets(64), 2 to octets(16,32,48), 3 to octets(0,1,0))
        val two = frame(0x127, 1 to octets(54), 2 to octets(0,54,255))
        val stream = DataInputStream(ByteArrayInputStream(one+two))
        h.accept(h.readFrame(stream))
        assertEquals(listOf(16,32,48),h.report.battery.values.map { it.percent })
        h.accept(h.readFrame(stream))
        assertEquals(mapOf("右耳" to Battery(54)),h.report.battery)
        assertEquals(0,stream.available())
    }

    @Test fun validateLengthAndCrc() {
        val h = h()
        val data = frame(0x2b11,1 to octets(1))
        for (i in data.indices) {
            val changed = data.clone()
            changed[i] = (changed[i].u() xor 1).toByte()
            h.accept(changed)
        }
        h.accept(frame(0x2b11,1 to octets(2)))
        h.accept(frame(0x2b11,1 to octets(0),1 to octets(1)))
        h.accept(frame(0x2b11,127 to octets(0)))
        assertFalse(h.report.detected)
        assertNull(h.write(Change(Setting.Wear,0)))
        val rng=Random(14)
        repeat(1000) { h.accept(rng.nextBytes(rng.nextInt(70))) }
        assertFalse(h.report.detected)
    }

    @Test(expected=IOException::class) fun oversizedPackets() {
        h().readFrame(DataInputStream(ByteArrayInputStream(octets(90,255,255))))
    }

    @Test fun writeIsGatedAndOnlyReadbackChangesDisplay() {
        val h=h()
        val change=Change(Setting.Noise,1)
        assertNull(h.write(change))
        h.accept(frame(0x2b2a,1 to octets(0,0)))
        assertArrayEquals(frame(0x2b04,1 to octets(1,255)),h.write(change))
        assertEquals(0,h.report.controls[Setting.Noise]?.current)
        assertNull(h.write(Change(Setting.Noise,4)))
        assertNull(h.write(Change(Setting.Depth,2)))
        h.accept(frame(0x2b2a,1 to octets(3,1)))
        assertEquals(3,h.report.controls[Setting.Depth]?.current)
        assertArrayEquals(frame(0x2b04,1 to octets(1,2)),h.write(Change(Setting.Depth,2)))
        h.accept(frame(0x2b2a,1 to octets(1,2)))
        assertNull(h.report.controls[Setting.Depth])
        assertEquals(1,h.report.controls[Setting.Ambient]?.current)
    }

    @Test fun clipDoesNotAdvertiseAnc() {
        val h=h("HUAWEI FreeClip")
        h.accept(frame(0x2b2a,1 to octets(0,0)))
        assertTrue(h.report.controls.isEmpty())
        assertFalse(h.refresh().any { it.word(4)==0x2b2a })
        h.accept(frame(0x2b11,1 to octets(1)))
        assertArrayEquals(frame(0x2b10,1 to octets(0)),h.write(Change(Setting.Wear,0)))
    }

    @Test fun dualAndGesturesOnlyExposeReportedValues() {
        val h=h()
        h.accept(frame(0x120,1 to octets(1),2 to octets(7),3 to octets(1,7,200)))
        assertNull(h.write(Change(Setting.DoubleLeft,2)))
        assertArrayEquals(frame(0x11f,2 to octets(1)),h.write(Change(Setting.DoubleRight,1)))
        h.accept(frame(0x2b2f,1 to octets(0)))
        assertArrayEquals(frame(0x2b2e,1 to octets(1)),h.write(Change(Setting.Dual,1)))
        h.accept(frame(0x2b4a,2 to octets(1),3 to octets(1,2,90)))
        assertEquals(setOf(1,2),h.report.controls[Setting.Eq]?.choices?.keys)
    }

    @Test fun leAudioUsesCurrentChangeCounterOnly() {
        assertNull(VolumeState.parse(octets(230,2,6)))
        assertNull(VolumeState.parse(octets(230,0)))
        val v = requireNotNull(VolumeState.parse(octets(128,0,251)))
        assertArrayEquals(octets(6,251),v.command(Change(Setting.Mute,1)))
        assertNull(v.command(Change(Setting.Mute,0)))
        assertNull(v.command(Change(Setting.Wear,1)))
        assertArrayEquals(octets(5,0),VolumeState.parse(octets(0,1,0))?.command(Change(Setting.Mute,0)))
    }
}
