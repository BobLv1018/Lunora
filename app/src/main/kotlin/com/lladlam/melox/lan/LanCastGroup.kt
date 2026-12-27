package com.lladlam.melox.lan

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** A stream trim, never an Android device volume. The audio thread reads only the volatile value. */
internal class LanLevel(initial: Int = 100) {
    var percent by mutableIntStateOf(initial.coerceIn(0, 100))
        private set
    @Volatile private var level = percent
    fun set(value: Int) {
        level = value.coerceIn(0, 100)
        percent = level
    }
    fun combined(trim: LanLevel): Int = (level * trim.level + 50) / 100
}

/** Each writer owns its ramp and scratch space. Never edit the shared decoder buffer. */
internal class LanPcmGain(private val channels: Int, sampleRate: Int) {
    private var scratch = ByteArray(0)
    private var previous = -1f
    private val step = 1f / (sampleRate / 100).coerceAtLeast(1)
    fun apply(pcm: ByteArray, percent: Int): ByteArray {
        val target = percent.coerceIn(0, 100) * .01f
        if (previous < 0f) previous = target
        if (target == 1f && previous == target) return pcm
        if (scratch.size < pcm.size) scratch = ByteArray(pcm.size)
        var i = 0
        while (i + 1 < pcm.size) {
            if (i % (2 * channels) == 0) previous += (target - previous).coerceIn(-step, step)
            val sample = (pcm[i].toInt() and 255) or (pcm[i + 1].toInt() shl 8)
            val value = (sample * previous).toInt()
            scratch[i] = value.toByte()
            scratch[i + 1] = (value shr 8).toByte()
            i += 2
        }
        return scratch
    }
}

internal data class LanReception(
    val sender: String,
    val format: MeloXLanCastFormat,
    val track: MeloXLanPlayback = MeloXLanPlayback(),
    val together: Boolean = false,
    val level: Int = 100,
    val id: String = java.util.UUID.randomUUID().toString(),
)

internal class LanOutput(
    val client: MeloXLanClient,
    val sender: MeloXLanCastSender,
    val handshake: MeloXLanCastHandshake,
    val trim: LanLevel,
) {
    var updates: Job? = null
}

/** Only one tap may own the decoded PCM, including when multiple receivers are active. */
internal object LanCastGroup {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val master = LanLevel()
    var members by mutableStateOf(listOf<LanOutput>())
        private set
    var playHere by mutableStateOf(false)
        private set
    @Volatile private var sinks = listOf<LanOutput>()
    private var attached = false
    @Volatile var revision = 0L
        private set
    val active get() = sinks.isNotEmpty()
    fun find(client: MeloXLanClient) = sinks.firstOrNull { it.client === client }

    private val tap: (ByteArray) -> Unit = { pcm ->
        val peers = sinks
        val format = MeloXCastAudioTap.format
        val step = (format.sampleRate / 50).coerceIn(1, 16384) * format.channels * 2
        if (peers.isNotEmpty() && pcm.size % (2 * format.channels) == 0) {
            var offset = 0
            while (offset < pcm.size) {
                val end = minOf(offset + step, pcm.size)
                val packet = if (offset == 0 && end == pcm.size) pcm else pcm.copyOfRange(offset, end)
                for (i in peers.indices) {
                    val peer = peers[i]
                    if (peer.handshake.format == format) peer.sender.offer(packet)
                }
                offset = end
            }
        }
    }
    private val onFormat: (MeloXLanCastFormat) -> Unit = {
        MeloXLanSession.refreshFormat()
    }

    @Synchronized fun localOutput(enabled: Boolean) {
        playHere = enabled && active
        if (active) MeloXCastAudioTap.muteLocalOutput = !enabled
    }

    /** Initial group members start on the same decoder packet, not in socket connection order. */
    @Synchronized fun activate(expected: Long, together: Boolean): Boolean {
        if (revision != expected || !active) return false
        if (!attached) {
            MeloXCastAudioTap.setFormatListener(onFormat)
            MeloXCastAudioTap.attach(tap)
            attached = true
        }
        localOutput(together)
        return true
    }

    suspend fun add(
        client: MeloXLanClient,
        handshake: MeloXLanCastHandshake,
        together: Boolean,
        expected: Long = revision,
        trim: LanLevel = LanLevel(),
        deferActivation: Boolean = false,
    ): Boolean = withContext(Dispatchers.IO) {
        lateinit var output: LanOutput
        val sender = MeloXLanCastSender(client.device, handshake, scope, { master.combined(trim) }) { reason ->
            if (reason != null && remove(output)) {
                scope.launch { client.stopCast(handshake.token) }
            }
        }
        output = LanOutput(client, sender, handshake, trim)
        if (!sender.start()) return@withContext false
        val ok = synchronized(this@LanCastGroup) {
            if (!client.isConnected || !sender.running || expected != revision ||
                sinks.size >= MAX_LAN_CLIENTS || find(client) != null) false
            else {
                sinks = sinks + output
                members = sinks
                if (!deferActivation) activate(expected, together)
                if (LAN_NOW_PLAYING in client.capabilities) {
                    output.updates = scope.launch {
                        while (isActive && find(client) === output) {
                            val info = MeloXLanRuntime.snapshot() ?: MeloXLanPlayback()
                            if (!client.sendEvent(event(info, playHere, master.combined(trim)))) {
                                client.close()
                                break
                            }
                            delay(800L)
                        }
                    }
                }
                true
            }
        }
        if (!ok) sender.stop()
        else if (handshake.format != MeloXCastAudioTap.format) onFormat(MeloXCastAudioTap.format)
        ok
    }

    internal fun event(info: MeloXLanPlayback, together: Boolean, level: Int): JSONObject =
        JSONObject().put("type", "event").put("event", "cast.info")
            .put("together", together).put("level", level)
            .put("state", info.copy(artworkUrl = null, trackId = null, volume = level,
                title = info.title.take(512), artist = info.artist.take(512), album = info.album.take(512)).toJson())

    fun remove(output: LanOutput, restore: Boolean = true): Boolean {
        synchronized(this) {
            if (output !in sinks) return false
            sinks = sinks - output
            members = sinks
            if (sinks.isEmpty()) {
                attached = false
                MeloXCastAudioTap.clearFormatListener(onFormat)
                MeloXCastAudioTap.detach(tap)
                playHere = false
                if (restore) MeloXCastAudioTap.restoreLocalOutput()
            }
        }
        output.updates?.cancel()
        output.sender.stop()
        return true
    }

    fun stopAll(notify: Boolean = true, restore: Boolean = true) {
        val outputs = synchronized(this) { revision++; sinks }
        for (output in outputs) {
            if (remove(output, restore) && notify) scope.launch {
                output.client.stopCast(output.handshake.token)
            }
        }
    }
}
