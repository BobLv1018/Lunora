package com.lladlam.melox.playback.karaoke

import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Streaming stereo STFT. Pack mid and side into one complex FFT. Only the estimated
 * vocal spectrum is reconstructed. The residual keeps the entire stereo difference.
 * Two half-overlapping sine windows sum to unity after analysis and synthesis.
 */
internal class VocalSeparator(
    private val rate: Int,
    private val channels: Int,
    private val worker: MaskWorker?,
) {
    private val n = when {
        rate > 96000 -> 4096
        rate > 48000 -> 2048
        else -> 1024
    }
    private val hop = n / 2
    private val fft = RadixTwo(n)
    private val window = FloatArray(n) { sin(PI * (it + .5) / n).toFloat() }
    private val real = FloatArray(n)
    private val imag = FloatArray(n)
    private val power = FloatArray(BINS)
    private val history = FloatArray(BINS)
    private val stability = FloatArray(BINS)
    private val tail = FloatArray(hop)
    private val previous = ShortArray(hop * channels)
    private val current = ShortArray(hop * channels)
    private var filled = 0
    private var previousFrames = 0
    private var sequence = 0L
    private var head = 0
    private var count = 0
    private var lastVoice = 1f
    private var lastBacking = 1f
    private var started = false
    private var hardwareFrames = 0
    private var processedFrames = 0
    private var reported = "CPU · 内置轻量模型"
    val status: String get() = reported
    private class Frame(samples: Int) {
        val original = ShortArray(samples)
        val midReal = FloatArray(BINS)
        val midImag = FloatArray(BINS)
        val features = FloatArray(BINS * FEATURES)
        val mask = FloatArray(BINS)
        val ticket = MaskTicket()
        var id = 0L
        var valid = 0
    }
    // A bounded lookahead allows accelerator work to overlap decoding. The CPU path
    // needs no lookahead. A late result never gets applied to a different frame.
    private val frames = Array(if (worker == null) 1 else 4) { Frame(previous.size) }
    var bufferedFrames = 0
        private set

    init {
        require(channels in 1..2 && rate > 0)
    }

    fun process(input: ByteBuffer, output: ByteBuffer, settings: KaraokeMix) {
        while (input.hasRemaining()) {
            val take = minOf(hop - filled, input.remaining() / (channels * 2))
            require(take > 0) { "PCM input must contain complete sample frames" }
            val end = filled + take
            for (i in filled * channels until end * channels) current[i] = input.short
            filled = end
            bufferedFrames += take
            if (filled == hop) submit(output, settings)
        }
    }

    /** Pad the analysis only. Do not add leading silence or extend the track. */
    fun finish(output: ByteBuffer, settings: KaraokeMix) {
        if (filled > 0) {
            current.fill(0, filled * channels)
            submit(output, settings)
        }
        if (previousFrames > 0) {
            current.fill(0)
            submit(output, settings)
        }
        while (count > 0) render(output, settings)
    }

    fun close() = worker?.close()

    private fun submit(output: ByteBuffer, settings: KaraokeMix) {
        val frame = frames[(head + count) % frames.size]
        frame.id = ++sequence
        frame.valid = previousFrames
        previous.copyInto(frame.original)
        for (i in 0 until n) {
            val src = if (i < hop) previous else current
            val offset = (i % hop) * channels
            val l = src[offset].toInt()
            val r = src[offset + channels - 1].toInt()
            val scale = window[i] / 65536f
            real[i] = (l + r) * scale
            imag[i] = (l - r) * scale
        }
        current.copyInto(previous)
        previousFrames = filled
        filled = 0
        fft.transform(real, imag, false)
        extract(frame)
        worker?.offer(frame.ticket, frame.id, frame.features)
        count++
        if (count == frames.size) render(output, settings)
    }

    private fun extract(frame: Frame) {
        var peak = 1e-12f
        for (k in 0 until BINS) {
            val mirror = (n - k) % n
            val mr = (real[k] + real[mirror]) * .5f
            val mi = (imag[k] - imag[mirror]) * .5f
            val sr = (imag[k] + imag[mirror]) * .5f
            val si = (real[mirror] - real[k]) * .5f
            frame.midReal[k] = mr
            frame.midImag[k] = mi
            val p = mr * mr + mi * mi
            power[k] = p
            peak = maxOf(peak, p)
            val center = p / (p + sr * sr + si * si + 1e-12f)
            val pos = k * FEATURES
            val hz = k.toFloat() * rate / n
            frame.features[pos] = minOf(1f, hz / 1000f)
            frame.features[pos + 1] = minOf(1f, hz / 10000f)
            frame.features[pos + 2] = center
            frame.features[pos + 4] = p / (p + history[k] + 1e-12f)
            history[k] += .12f * (p - history[k])
            stability[k] += .12f * (center - stability[k])
            frame.features[pos + 6] = stability[k]
            frame.features[pos + 7] = if (channels == 1) 1f else 0f
        }
        for (k in 0 until BINS) {
            var sum = 0f
            var neighbors = 0
            for (d in 2..6) {
                if (k >= d) { sum += power[k - d]; neighbors++ }
                if (k + d < BINS) { sum += power[k + d]; neighbors++ }
            }
            val pos = k * FEATURES
            frame.features[pos + 3] = sqrt(power[k] / peak)
            frame.features[pos + 5] = power[k] / (power[k] + sum / neighbors + 1e-12f)
        }
    }

    private fun render(output: ByteBuffer, settings: KaraokeMix) {
        val frame = frames[head]
        head = (head + 1) % frames.size
        count--
        val accelerated = frame.ticket.ready == frame.id
        if (accelerated) {
            frame.ticket.output.copyInto(frame.mask)
            hardwareFrames++
        } else {
            cpuMask(frame.features, frame.mask)
        }
        if (worker != null && (++processedFrames >= 48 || frame.id == 1L)) {
            val backend = worker.status
            reported = when {
                hardwareFrames == 0 && backend.startsWith("CPU") -> backend
                hardwareFrames == 0 -> "CPU · 等待硬件结果"
                hardwareFrames == processedFrames -> backend
                else -> "$backend · 部分帧由 CPU 补算"
            }
            if (processedFrames >= 48) { processedFrames = 0; hardwareFrames = 0 }
        }

        real.fill(0f)
        imag.fill(0f)
        for (k in 1 until BINS) {
            val mask = frame.mask[k]
            real[k] = frame.midReal[k] * mask
            imag[k] = frame.midImag[k] * mask
            real[n - k] = real[k]
            imag[n - k] = -imag[k]
        }
        fft.transform(real, imag, true)
        val voice = settings.vocals / 100f
        val backing = settings.backing / 100f
        if (!started) { lastVoice = voice; lastBacking = backing; started = true }
        for (i in 0 until hop) {
            val vocal = (real[i] * window[i] + tail[i]) * 32768f
            tail[i] = real[i + hop] * window[i + hop]
            if (i >= frame.valid) continue
            val progress = (i + 1).toFloat() / frame.valid
            val v = lastVoice + (voice - lastVoice) * progress
            val b = lastBacking + (backing - lastBacking) * progress
            for (c in 0 until channels) {
                val sample = frame.original[i * channels + c] * b + vocal * (v - b)
                output.putShort(sample.roundToInt().coerceIn(-32768, 32767).toShort())
            }
        }
        bufferedFrames -= frame.valid
        lastVoice = voice
        lastBacking = backing
    }
}

private class RadixTwo(private val n: Int) {
    private val re = FloatArray(n / 2) { cos(2 * PI * it / n).toFloat() }
    private val im = FloatArray(n / 2) { sin(2 * PI * it / n).toFloat() }
    private val order = IntArray(n) { Integer.reverse(it) ushr (32 - Integer.numberOfTrailingZeros(n)) }

    fun transform(x: FloatArray, y: FloatArray, inverse: Boolean) {
        for (i in 0 until n) {
            val j = order[i]
            if (i >= j) continue
            val a = x[i]; x[i] = x[j]; x[j] = a
            val b = y[i]; y[i] = y[j]; y[j] = b
        }
        var half = 1
        while (half < n) {
            val step = n / (2 * half)
            var start = 0
            while (start < n) {
                for (offset in 0 until half) {
                    val i = start + offset
                    val j = i + half
                    val index = offset * step
                    val a = re[index]
                    val b = if (inverse) im[index] else -im[index]
                    val dx = a * x[j] - b * y[j]
                    val dy = a * y[j] + b * x[j]
                    x[j] = x[i] - dx; y[j] = y[i] - dy
                    x[i] += dx; y[i] += dy
                }
                start += half * 2
            }
            half *= 2
        }
        if (inverse) for (i in 0 until n) x[i] = x[i] / n
    }
}
