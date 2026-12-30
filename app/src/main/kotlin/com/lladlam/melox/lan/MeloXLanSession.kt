package com.lladlam.melox.lan

import android.content.Context
import com.lladlam.melox.miplay.MiPlayDevice
import com.lladlam.melox.miplay.MiPlaySession
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal enum class MeloXLanOutputMode { Local, Cast, Together }

/** Pairing and selection are independent of the running group. Editing a selection never starts audio. */
internal object MeloXLanSession {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val operations = Mutex()
    val connections = mutableStateListOf<MeloXLanClient>()
    val selected = mutableStateListOf<String>()
    private val targets get() = connections.filter { it.isConnected && it.device.deviceId in selected }
    val client get() = targets.lastOrNull() ?: connections.lastOrNull()
    val device get() = (LanCastGroup.members.firstOrNull()?.client
        ?: connections.firstOrNull { MeloXLanTogetherCoordinator.contains(it) } ?: client)?.device
    val mode get() = when {
        LanCastGroup.members.isNotEmpty() -> if (LanCastGroup.playHere) MeloXLanOutputMode.Together else MeloXLanOutputMode.Cast
        MeloXLanTogetherCoordinator.active -> MeloXLanOutputMode.Together
        else -> MeloXLanOutputMode.Local
    }
    val mixedLabel get() = mixedListeningLabel(LanCastGroup.members.size, MiPlaySession.outputs.size, LanCastGroup.playHere)
    var busy by mutableStateOf(false)
        private set
    var notice by mutableStateOf<String?>(null)
        private set
    private var epoch = 0L

    private suspend fun <T> action(block: suspend () -> T): T = withContext(Dispatchers.Main.immediate) {
        operations.withLock {
            busy = true
            notice = null
            try { withContext(NonCancellable) { block() } } finally { busy = false }
        }
    }

    fun toggle(id: String) {
        if (busy) return
        if (!selected.remove(id) && connections.any { it.device.deviceId == id && it.isConnected }) selected.add(id)
        notice = null
    }

    private fun lost(connection: MeloXLanClient) {
        LanCastGroup.find(connection)?.let { LanCastGroup.remove(it) }
        MeloXLanTogetherCoordinator.remove(connection)
        if (connections.remove(connection)) {
            selected.remove(connection.device.deviceId)
            notice = "${connection.device.name} 已断开"
        }
    }

    suspend fun connect(context: Context, target: MeloXLanDevice, pin: String?, rememberDevice: Boolean = true) = action {
        connections.filter { !it.isConnected }.forEach(::lost)
        val id = target.deviceId
        if (connections.any { it.device.deviceId == id }) {
            if (id !in selected) selected.add(id)
            return@action MeloXLanConnectResult.Connected
        }
        if (connections.size >= MAX_LAN_CLIENTS) {
            notice = "最多连接 $MAX_LAN_CLIENTS 台设备"
            return@action MeloXLanConnectResult.Failed
        }
        val startEpoch = epoch
        lateinit var created: MeloXLanClient
        created = MeloXLanRuntime.newClient(context.applicationContext, target,
            onEvent = { event ->
                when (event.optString("event")) {
                    "cast.stopped" -> {
                        val output = LanCastGroup.find(created)
                        if (output != null && event.optString("castToken", output.handshake.token) == output.handshake.token)
                            LanCastGroup.remove(output)
                    }
                    "together.stopped" -> MeloXLanTogetherCoordinator.remove(created)
                    else -> MeloXLanRuntime.onPeerEvent(created, event)
                }
            },
            onRequest = { request ->
                val command = request.optString("command")
                val joined = (LanCastGroup.playHere && LanCastGroup.find(created) != null) ||
                    MeloXLanTogetherCoordinator.contains(created)
                val allowed = joined && request.optString("action") == "control" &&
                    command in listOf("play", "pause", "toggle", "next", "previous", "seek")
                JSONObject().put("ok", allowed && MeloXLanRuntime.hostControl(command,
                    request.optLong("positionMs", -1L).takeIf { it >= 0L }))
            },
            onDisconnected = { scope.launch { lost(created) } },
        )
        try {
            val result = created.connect(pin, rememberDevice)
            if (result != MeloXLanConnectResult.Connected) return@action result
            if (!created.isConnected || epoch != startEpoch) return@action MeloXLanConnectResult.Failed
            connections.add(created)
            selected.add(id)
            if (!pin.isNullOrBlank() && rememberDevice && !created.trusted)
                notice = "已连接。对方暂不支持记住设备，下次仍需配对码"
            result
        } finally { if (created !in connections) created.close() }
    }

    private suspend fun releaseOtherOutputs(keepMiPlay: Boolean = false) {
        com.lladlam.melox.usb.MeloXUsbAudioSession.stop()
        if (!keepMiPlay) MiPlaySession.disconnect()
        com.lladlam.melox.dlna.DlnaSession.disconnect(resumeLocal = false)
    }

    private suspend fun stopQueue() = coroutineScope {
        val previous = connections.filter { MeloXLanTogetherCoordinator.contains(it) }
        if (previous.isNotEmpty()) {
            MeloXLanRuntime.stopHostTogether(notifyRemote = false)
            previous.map { async { it.stopTogether() } }.awaitAll()
        }
    }

    private suspend fun stopOutputs(outputs: List<LanOutput>) = coroutineScope {
        outputs.map { output -> async {
            if (LanCastGroup.remove(output)) output.client.stopCast(output.handshake.token)
        } }.awaitAll()
    }

    suspend fun transfer(): Boolean = action {
        if (MeloXLanRuntime.received != null) return@action false
        val target = targets.singleOrNull() ?: return@action false
        val track = MeloXLanRuntime.currentTrack()?.takeIf { it.toSearchSong() != null } ?: return@action false
        releaseOtherOutputs()
        stopQueue()
        stopOutputs(LanCastGroup.members)
        val accepted = target.transfer(track, MeloXLanRuntime.queueSnapshot(), MeloXLanRuntime.snapshot()?.positionMs ?: 0L)
        if (accepted && MeloXLanRuntime.currentTrack()?.let { it.id == track.id && it.source == track.source } == true) {
            MeloXLanRuntime.hostControl("pause")
            notice = "已交给 ${target.device.name} 独立播放"
        }
        accepted
    }

    private suspend fun start(target: MeloXLanClient, together: Boolean, revision: Long,
        trim: LanLevel = LanLevel(), deferActivation: Boolean = false): Boolean {
        val handshake = target.startCast() ?: return false
        val started = LanCastGroup.add(target, handshake, together, revision, trim, deferActivation)
        if (!started) target.stopCast(handshake.token)
        return started
    }

    suspend fun joinSpeaker(speaker: MiPlayDevice, includeSelected: Boolean): Boolean {
        if (busy || MiPlaySession.busy || MeloXLanRuntime.received != null) return false
        notice = null
        val requested = if (includeSelected) selected.toSet() else emptySet()
        val joined = joinListeningSpeaker(
            selection = requested,
            connect = { MiPlaySession.cast(speaker) },
            unmuteMirror = { if (LanCastGroup.active) LanCastGroup.localOutput(true) },
            currentSelection = { selected.toSet() },
            startTogether = { stream(true) },
        )
        if (!joined && MiPlaySession.isConnected(speaker.id)) {
            notice = "小米音箱已连接。请检查 Lunora 设备后再点一起听。"
        }
        return joined
    }

    suspend fun stream(together: Boolean): Boolean = action {
        val chosen = targets
        if (chosen.isEmpty() || MeloXLanRuntime.received != null) return@action false
        // Keep the current route until at least one receiver has acknowledged.
        releaseOtherOutputs(keepMiPlay = true)
        stopQueue()
        val revision = LanCastGroup.revision
        val failed = coroutineScope {
            chosen.map { target -> async {
                if (LanCastGroup.find(target) != null || start(target, together, revision, deferActivation = true)) null else target.device.name
            } }.awaitAll().filterNotNull()
        }
        if (failed.isNotEmpty()) notice = "未加入 · " + failed.joinToString("、")
        if (chosen.none { LanCastGroup.find(it) != null }) return@action false
        val activated = activateListeningGroup(together, { LanCastGroup.activate(revision, it) }, MiPlaySession::disconnect)
        if (!activated) return@action false
        stopOutputs(LanCastGroup.members.filter { it.client !in chosen })
        LanCastGroup.active
    }

    /** Optional queue-based clock synchronisation for compatible NetEase libraries. */
    suspend fun together(context: Context, provideAudio: Boolean = true): Boolean = action {
        val chosen = targets
        if (chosen.isEmpty() || MeloXLanRuntime.received != null || MeloXLanRuntime.queueSnapshot().isEmpty()) return@action false
        releaseOtherOutputs()
        stopOutputs(LanCastGroup.members)
        stopQueue()
        chosen.map { MeloXLanRuntime.startTogetherSession(context, it, provideAudio) }.any { it }
    }

    suspend fun remove(output: LanOutput) = action {
        selected.remove(output.client.device.deviceId)
        stopOutputs(listOf(output))
        Unit
    }

    suspend fun useLocal() = action {
        MiPlaySession.disconnect()
        stopOutputs(LanCastGroup.members)
        stopQueue()
    }

    fun refreshFormat() {
        scope.launch {
            operations.withLock {
                val old = LanCastGroup.members.filter { it.handshake.format != MeloXCastAudioTap.format }
                if (old.isEmpty()) return@withLock
                val revision = LanCastGroup.revision
                val here = LanCastGroup.playHere
                busy = true
                try {
                    coroutineScope {
                        old.map { output -> async {
                            if (LanCastGroup.remove(output, restore = false)) {
                                output.client.stopCast(output.handshake.token)
                                if (revision == LanCastGroup.revision && output.client.isConnected &&
                                    !start(output.client, here, revision, output.trim))
                                    notice = "${output.client.device.name} 无法切换采样率"
                            }
                        } }.awaitAll()
                    }
                } finally {
                    if (!LanCastGroup.active) MeloXCastAudioTap.restoreLocalOutput()
                    busy = false
                }
            }
        }
    }

    fun forget(id: String) {
        connections.firstOrNull { it.device.deviceId == id }?.let { it.close(); lost(it) }
    }

    fun disconnect() {
        epoch++
        MeloXLanRuntime.stopCastSender()
        MeloXLanRuntime.stopHostTogether()
        val closing = connections.toList()
        connections.clear()
        selected.clear()
        notice = null
        closing.forEach { it.close() }
    }
}
