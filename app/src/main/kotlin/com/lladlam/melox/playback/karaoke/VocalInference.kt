package com.lladlam.melox.playback.karaoke

import android.os.Build
import androidx.annotation.Keep
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.Semaphore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import kotlin.math.exp

internal const val BINS = 512
internal const val FEATURES = 8

/** Same 8 → 16 → 1 mask network as the NNAPI graph. No per-frame tensor allocation. */
internal fun cpuMask(input: FloatArray, mask: FloatArray) {
    val w = vocalWeights
    for (bin in 0 until BINS) {
        var logit = w[160]
        val offset = bin * FEATURES
        for (h in 0 until 16) {
            var unit = w[128 + h]
            val row = h * FEATURES
            for (i in 0 until FEATURES) unit += input[offset + i] * w[row + i]
            if (unit > 0f) logit += unit * w[144 + h]
        }
        mask[bin] = 1f / (1f + exp(-logit))
    }
}

@Keep
internal object VocalNpu {
    init { System.loadLibrary("lunora_vocal_npu") }
    external fun create(weights: FloatArray): Long
    external fun name(handle: Long): String
    external fun run(handle: Long, features: FloatArray, mask: FloatArray): Boolean
    external fun destroy(handle: Long)
}

/** A ticket owns a private input and output until the driver finishes, even across seek/reset. */
internal class MaskTicket {
    val input = FloatArray(BINS * FEATURES)
    val output = FloatArray(BINS)
    @Volatile var busy = false
    var sequence = -1L
    @Volatile var ready = -1L
}

internal interface MaskWorker {
    val status: String
    fun offer(ticket: MaskTicket, sequence: Long, features: FloatArray)
    fun close()
}

/** No driver or driver waits on the Media3 playback thread. One bounded mailbox per deck. */
internal class AcceleratorWorker(private val probe: CompletableDeferred<String>? = null) : MaskWorker {
    companion object {
        // Two AutoMix decks plus one diagnostic. Bound native handles even on a stalled driver.
        private val slots = Semaphore(3)

        suspend fun checkDevice(): String {
            val result = CompletableDeferred<String>()
            val test = AcceleratorWorker(result)
            return try {
                withTimeoutOrNull(6000) { result.await() } ?: "硬件自检超时"
            } finally {
                test.close()
            }
        }
    }

    private val queue = ArrayBlockingQueue<MaskTicket>(6)
    @Volatile private var closed = false
    @Volatile private var available = false
    @Volatile override var status = "CPU · 正在检测神经网络加速器"
        private set

    private val thread = Thread({ work() }, "Lunora-VocalMask").apply {
        isDaemon = true
        start()
    }

    private fun work() {
        if (!slots.tryAcquire()) {
            status = "CPU · 加速器忙"
            probe?.complete(status)
            return
        }
        var handle = 0L
        try {
            if (closed) return
            if (Build.VERSION.SDK_INT < 29) {
                status = "CPU · 硬件加速需要 Android 10 或以上"
                return
            }
            handle = VocalNpu.create(vocalWeights)
            if (handle == 0L) {
                status = "CPU · 未找到支持此模型的神经网络加速器"
                return
            }
            val testInput = FloatArray(BINS * FEATURES) { (it * 13 % 137) / 136f }
            val expected = FloatArray(BINS)
            val actual = FloatArray(BINS)
            cpuMask(testInput, expected)
            if (!VocalNpu.run(handle, testInput, actual) ||
                actual.indices.any { !actual[it].isFinite() || abs(actual[it] - expected[it]) > .025f }) {
                status = "CPU · 硬件自检未通过"
                return
            }
            val driver = VocalNpu.name(handle).take(48)
            val accelerator = if (driver.contains("npu", true)) "NPU" else "神经网络加速器"
            status = "$accelerator · $driver"
            if (probe != null) return
            available = true
            while (!closed) {
                val task = queue.take()
                try {
                    if (!VocalNpu.run(handle, task.input, task.output) ||
                        task.output.any { it !in 0f..1f }) {
                        status = "CPU · 硬件推理异常，已回退"
                        return
                    }
                    task.ready = task.sequence
                } finally {
                    task.busy = false
                }
            }
        } catch (_: InterruptedException) {
            // A stream was flushed or disabled while waiting for the next frame.
        } catch (_: LinkageError) {
            status = "CPU · 当前系统未提供可用的加速接口"
        } catch (_: Exception) {
            status = "CPU · 硬件初始化或执行失败"
        } finally {
            available = false
            try {
                if (handle != 0L) VocalNpu.destroy(handle)
            } finally {
                slots.release()
                probe?.complete(status)
            }
        }
    }

    override fun offer(ticket: MaskTicket, sequence: Long, features: FloatArray) {
        if (!available || ticket.busy || closed) return
        ticket.busy = true
        ticket.sequence = sequence
        features.copyInto(ticket.input)
        if (!queue.offer(ticket)) ticket.busy = false
    }

    override fun close() {
        closed = true
        available = false
        thread.interrupt()
    }
}
