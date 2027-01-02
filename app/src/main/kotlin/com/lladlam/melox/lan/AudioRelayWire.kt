package com.lladlam.melox.lan

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.net.ProtocolException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** AudioRelay 0.26.x interoperability. Only the uncompressed single-payload profile. */
internal object AudioRelayWire {
    const val PORT = 59100
    const val DISCOVERY_PORT = 59200
    private const val CONTROL_LIMIT = 8192
    private const val NAME = "Lunora"
    private val active = byteArrayOf(8, 1)

    fun hello(osVersion: String): ByteArray = message {
        field(1, NAME.toByteArray())
        field(2, "0.26.1".toByteArray()) // Compatible wire version, independent of app version.
        field(3, osVersion.take(32).toByteArray())
        number(5, 5) // Android
        field(7, message { field(1, NAME.toByteArray()) })
    }

    fun announcement(hello: ByteArray): ByteArray = ByteBuffer.allocate(hello.size + 4)
        .order(ByteOrder.LITTLE_ENDIAN).putInt(hello.size).put(hello).array()

    data class Profile(val messages: Boolean)

    fun negotiate(config: ByteArray): Profile {
        val client = Fields(config)
        val features = client.child(9)
        if (!features.enabled(2)) throw ProtocolException("StreamData required")
        // Without ServerAudioConfig, 0.26.x uses the fixed 48 kHz stereo fallback.
        return Profile(features.enabled(4))
    }

    fun features(profile: Profile): ByteArray = message {
        field(2, active)
        // Absence of the compression field would imply the legacy Opus default.
        field(3, byteArrayOf())
        if (profile.messages) field(4, active)
    }

    fun ping(now: Long) = message { field(21, message { number(1, now) }) }

    /** Only protocol liveness and disconnect requests are actionable. Never accept remote controls. */
    fun control(data: ByteArray): ByteArray? {
        val msg = Fields(data)
        return when {
            msg.has(1) || msg.has(12) -> throw EOFException()
            msg.has(21) -> message {
                field(22, message { number(1, msg.child(21).value(1)) })
            }
            else -> null
        }
    }

    /** UDP StreamData has no frame prefix. Reuse the network buffer for every tick. */
    fun audio(target: ByteArray, tick: Long, millis: Long, pcm: ByteArray, size: Int): Int {
        var pos = 0
        fun put(n: Long) {
            var v = n
            while (v >= 128) {
                target[pos++] = (v.toInt() or 128).toByte()
                v = v ushr 7
            }
            target[pos++] = v.toByte()
        }
        put(8); put(tick)
        put(16); put(millis)
        put(26); put(size.toLong())
        pcm.copyInto(target, pos, 0, size)
        pos += size
        put(32); put(size.toLong())
        return pos
    }

    fun write(out: OutputStream, bytes: ByteArray) {
        out.variable(bytes.size.toLong())
        out.write(bytes)
        out.flush()
    }

    fun read(input: InputStream): ByteArray {
        val length = input.variable()
        if (length !in 1L..CONTROL_LIMIT.toLong()) throw ProtocolException("Bad control length")
        return input.exact(length.toInt())
    }

    private fun InputStream.exact(n: Int): ByteArray {
        val result = ByteArray(n)
        var offset = 0
        while (offset < n) {
            val got = read(result, offset, n - offset)
            if (got <= 0) throw EOFException()
            offset += got
        }
        return result
    }

    private fun InputStream.variable(): Long {
        var value = 0L
        for (shift in 0..56 step 7) {
            val next = read()
            if (next < 0) throw EOFException()
            value = value or ((next and 127).toLong() shl shift)
            if (next < 128) return value
        }
        throw ProtocolException("Invalid varint")
    }

    private fun OutputStream.variable(n: Long) {
        var v = n
        while (v >= 128) {
            write(v.toInt() or 128)
            v = v ushr 7
        }
        write(v.toInt())
    }

    private inline fun message(build: ByteArrayOutputStream.() -> Unit) =
        ByteArrayOutputStream().apply(build).toByteArray()

    private fun OutputStream.field(tag: Int, value: ByteArray) {
        variable(tag * 8L + 2)
        variable(value.size.toLong())
        write(value)
    }

    private fun OutputStream.number(tag: Int, value: Long) {
        variable(tag * 8L)
        variable(value)
    }

    // Decode only selected submessages at fixed depth. Never allocate from a peer-supplied length
    // without checking both the frame bound and the bytes remaining in this frame.
    private class Fields(data: ByteArray) {
        private val numbers = mutableMapOf<Int, Long>()
        private val blobs = mutableMapOf<Int, ByteArray>()

        init {
            val input = ByteArrayInputStream(data)
            var count = 0
            while (input.available() > 0) {
                val key = input.variable()
                if (++count > 128 || key !in 8L..0xffffffffL) throw ProtocolException("Bad field")
                val id = (key ushr 3).toInt()
                when (key.toInt() and 7) {
                    0 -> numbers[id] = input.variable()
                    1 -> input.exact(8)
                    2 -> {
                        val size = input.variable()
                        if (size > input.available()) throw ProtocolException("Truncated field")
                        blobs[id] = input.exact(size.toInt())
                    }
                    5 -> input.exact(4)
                    else -> throw ProtocolException("Bad field type")
                }
            }
        }

        fun has(id: Int) = id in blobs
        fun child(id: Int) = Fields(blobs[id] ?: byteArrayOf())
        fun enabled(id: Int) = child(id).value(1) == 1L
        fun value(id: Int) = numbers[id] ?: 0L
    }
}
