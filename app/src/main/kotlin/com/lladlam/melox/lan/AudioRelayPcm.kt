package com.lladlam.melox.lan

import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.atomic.AtomicInteger

/**
 * Single Media3 producer, one network consumer. Only immutable buffer references cross threads.
 * The output clock is independent of decoder bursts and emits 5 ms of stereo PCM16 LE at a time.
 */
internal class AudioRelayPcm {
    private data class Chunk(val bytes: ByteArray, val rate: Int, val channels: Int) {
        val frames = bytes.size / (channels * 2)
        val micros = ((frames * 1_000_000L + rate - 1) / rate).toInt()
    }

    private class Input {
        val chunks = ArrayBlockingQueue<Chunk>(96)
        val duration = AtomicInteger()
    }

    @Volatile private var input = Input()
    private var current = input
    private var block: Chunk? = null
    private var frame = 0
    private var sourceRate = 0
    private var channels = 0
    private var phase = 0
    private var previousL = 0
    private var previousR = 0
    private var started = false

    fun flush() { input = Input() }

    fun offer(bytes: ByteArray, rate: Int, channels: Int) {
        if (rate !in 8000..384000 || channels !in 1..2 || bytes.isEmpty() ||
            bytes.size > 1024 * 1024 || bytes.size % (2 * channels) != 0
        ) return
        val limit = rate * 2 / 5 * channels * 2
        val chunk = Chunk(if (bytes.size > limit) bytes.copyOfRange(bytes.size - limit, bytes.size) else bytes, rate, channels)
        val queue = input
        queue.duration.addAndGet(chunk.micros)
        // Never wait for a slow receiver. Retain recent samples on overflow.
        while (queue.duration.get() > MAX_BUFFER_US || queue.chunks.remainingCapacity() == 0) {
            val old = queue.chunks.poll() ?: break
            queue.duration.addAndGet(-old.micros)
        }
        if (!queue.chunks.offer(chunk)) queue.duration.addAndGet(-chunk.micros)
    }

    private fun reset() {
        block = null
        sourceRate = 0
        started = false
        phase = 0
        frame = 0
    }

    private fun nextChunk(): Chunk? {
        val chunk = current.chunks.poll() ?: return null
        current.duration.addAndGet(-chunk.micros)
        frame = 0
        block = chunk
        return chunk
    }

    /** Pauses and the approval wait use silence so the receiver's UDP watchdog stays alive. */
    fun render(out: ByteArray) {
        require(out.size == SIZE)
        val latest = input
        if (latest !== current) {
            current = latest
            reset()
        }
        if (!started && current.duration.get() < 20_000) {
            out.fill(0)
            return
        }
        started = true
        var i = 0
        while (i < SIZE) {
            val data = block ?: nextChunk() ?: break
            val pos = frame * 2 * data.channels
            val left = sample(data.bytes, pos)
            val right = if (data.channels == 1) left else sample(data.bytes, pos + 2)
            if (sourceRate != data.rate || channels != data.channels) {
                sourceRate = data.rate
                channels = data.channels
                previousL = left
                previousR = right
                phase = RATE
            }
            // Rational phase survives packet and decoder boundaries, including 44.1 kHz input.
            while (phase <= RATE && i < SIZE) {
                val l = interpolate(previousL, left)
                val r = interpolate(previousR, right)
                out[i++] = l.toByte()
                out[i++] = (l shr 8).toByte()
                out[i++] = r.toByte()
                out[i++] = (r shr 8).toByte()
                phase += sourceRate
            }
            if (phase > RATE) {
                phase -= RATE
                previousL = left
                previousR = right
                if (++frame == data.frames) block = null
            }
        }
        if (i < SIZE) {
            out.fill(0, i)
            reset()
        }
    }

    private fun interpolate(a: Int, b: Int): Int =
        if (phase == RATE) b else (a * (RATE - phase) + b * phase) / RATE

    private fun sample(b: ByteArray, i: Int) = (b[i].toInt() and 255) or (b[i + 1].toInt() shl 8)

    companion object {
        const val SIZE = 960
        const val PERIOD_NS = 5_000_000L
        private const val RATE = 48000
        private const val MAX_BUFFER_US = 400_000
    }
}
