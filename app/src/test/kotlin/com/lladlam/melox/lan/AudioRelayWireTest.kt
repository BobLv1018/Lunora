package com.lladlam.melox.lan

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.net.ProtocolException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class AudioRelayWireTest {
    // Independent wire fixtures keep framing and protobuf tag errors visible on both sides.
    private fun hex(value: String) = value.split(' ').map { it.toInt(16).toByte() }.toByteArray()

    @Test
    fun `discovery prefixes the server hello with a little endian byte count`() {
        assertEquals(59200, AudioRelayWire.DISCOVERY_PORT)
        assertEquals(59100, AudioRelayWire.PORT)
        val hello = hex(
            "0a 06 4c 75 6e 6f 72 61 12 06 30 2e 32 36 2e 31 " +
                "1a 02 31 35 28 05 3a 08 0a 06 4c 75 6e 6f 72 61"
        )
        assertArrayEquals(hello, AudioRelayWire.hello("15"))
        assertArrayEquals(hex("20 00 00 00") + hello, AudioRelayWire.announcement(hello))
    }

    @Test
    fun `stream data is mandatory and PCM disables the legacy compression default explicitly`() {
        val profile = AudioRelayWire.negotiate(hex("4a 04 12 02 08 01"))
        assertEquals(AudioRelayWire.Profile(false), profile)
        assertArrayEquals(hex("12 02 08 01 1a 00"), AudioRelayWire.features(profile))
        for (client in listOf("08 01", "4a 00", "4a 04 12 02 08 00", "4a 04 22 02 08 01")) {
            assertThrows(ProtocolException::class.java) { AudioRelayWire.negotiate(hex(client)) }
        }
    }

    @Test
    fun `client preferences do not enable opus multi payload or server audio config`() {
        val client = hex(
            "4a 14 0a 02 08 01 12 02 08 01 1a 02 08 01 22 02 08 01 3a 02 08 01"
        )
        val profile = AudioRelayWire.negotiate(client)
        assertEquals(AudioRelayWire.Profile(true), profile)
        assertArrayEquals(hex("12 02 08 01 1a 00 22 02 08 01"), AudioRelayWire.features(profile))
    }

    @Test
    fun `TCP uses varint framing and preserves the next message on fragmented reads`() {
        val payload = ByteArray(128) { it.toByte() }
        val out = ByteArrayOutputStream()
        AudioRelayWire.write(out, payload)
        AudioRelayWire.write(out, hex("0a 00"))
        val bytes = hex("80 01") + payload + hex("02 0a 00")
        assertArrayEquals(bytes, out.toByteArray())
        val input = object : ByteArrayInputStream(bytes) {
            override fun read(b: ByteArray, off: Int, len: Int) = super.read(b, off, minOf(3, len))
        }
        assertArrayEquals(payload, AudioRelayWire.read(input))
        assertArrayEquals(hex("0a 00"), AudioRelayWire.read(input))
        assertThrows(EOFException::class.java) { AudioRelayWire.read(input) }
    }

    @Test
    fun `TCP accepts the maximum frame and rejects invalid lengths before reading a body`() {
        val payload = ByteArray(8192) { 42 }
        assertArrayEquals(payload, AudioRelayWire.read((hex("80 40") + payload).inputStream()))
        for (prefix in listOf(hex("00"), hex("81 40"), ByteArray(10) { 0x80.toByte() })) {
            assertThrows(ProtocolException::class.java) { AudioRelayWire.read(prefix.inputStream()) }
        }
        for (truncated in listOf("80", "02 0a")) {
            assertThrows(EOFException::class.java) { AudioRelayWire.read(hex(truncated).inputStream()) }
        }
    }

    @Test
    fun `ping and pong preserve a multi byte time and ignore unrelated messages`() {
        val ping = hex("aa 01 03 08 ac 02")
        val pong = hex("b2 01 03 08 ac 02")
        assertArrayEquals(ping, AudioRelayWire.ping(300L))
        assertArrayEquals(pong, AudioRelayWire.control(ping))
        assertNull(AudioRelayWire.control(pong))
        assertNull(AudioRelayWire.control(hex("12 02 08 01")))
        for (disconnect in listOf("0a 00", "62 00")) {
            assertThrows(EOFException::class.java) { AudioRelayWire.control(hex(disconnect)) }
        }
    }

    @Test
    fun `reader skips unknown fixed width fields and rejects malformed fields`() {
        val unknown = hex("71 01 02 03 04 05 06 07 08 7d 01 02 03 04")
        assertArrayEquals(hex("b2 01 02 08 01"), AudioRelayWire.control(unknown + hex("aa 01 02 08 01")))
        for (invalid in listOf("00", "0f", "80 80 80 80 10", "12 ff ff ff ff 07", "aa 01 02 12 01")) {
            assertThrows(ProtocolException::class.java) { AudioRelayWire.control(hex(invalid)) }
        }
        for (truncated in listOf("71 00", "7d 01 02 03", "aa 01 02 08 80")) {
            assertThrows(EOFException::class.java) { AudioRelayWire.control(hex(truncated)) }
        }
        val atLimit = ByteArray(128 * 2) { if (it % 2 == 0) 8 else 1 }
        assertNull(AudioRelayWire.control(atLimit))
        assertThrows(ProtocolException::class.java) { AudioRelayWire.control(atLimit + hex("08 01")) }
    }

    @Test
    fun `audio datagram carries one 5 ms stereo PCM payload and repeats its exact byte count`() {
        val pcm = ByteArray(960) { it.toByte() }
        val target = ByteArray(1500)
        val size = AudioRelayWire.audio(target, 1L, 128L, pcm, pcm.size)
        val expected = hex("08 01 10 80 01 1a c0 07") + pcm + hex("20 c0 07")
        assertEquals(expected.size, size)
        assertArrayEquals(expected, target.copyOf(size))
    }

    @Test
    fun `audio preserves 64 bit counters and excludes unused bytes in a reused buffer`() {
        val pcm = hex("00 80 ff 7f 11 22 33 44")
        val target = ByteArray(1500) { 42 }
        val size = AudioRelayWire.audio(target, 1L shl 35, (1L shl 42) - 1, pcm, 4)
        val expected = hex("08 80 80 80 80 80 01 10 ff ff ff ff ff 7f 1a 04 00 80 ff 7f 20 04")
        assertEquals(expected.size, size)
        assertArrayEquals(expected, target.copyOf(size))
        assertEquals(42, target[size].toInt())
    }
}
