package com.lladlam.melox.miplay

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.lladlam.melox.dlna.DlnaSession
import com.lladlam.melox.lan.MeloXLanRuntime
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Xiaomi owns the network protocol and audio capture; our player remains the live audio source. */
internal object MiPlaySession {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    var available by mutableStateOf(false)
        private set
    var ready by mutableStateOf(false)
        private set
    var devices by mutableStateOf<List<MiPlayDevice>>(emptyList())
        private set
    private val routes = androidx.compose.runtime.mutableStateMapOf<String, MiPlayDevice>()
    private val levels = androidx.compose.runtime.mutableStateMapOf<String, Float>()
    val outputs get() = routes.values.sortedBy { it.id }
    fun isConnected(id: String) = id in routes
    val label get() = if (routes.size > 1) "妙播 · ${routes.size} 台" else routes.values.firstOrNull()?.name
    fun level(id: String) = levels[id]
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    val volume get() = levels.values.takeIf { it.isNotEmpty() }?.average()?.toFloat()
    val active: Boolean get() = routes.isNotEmpty()
    private var transport: MiPlayTransport? = null
    private val roster = MiPlayRoster()
    private var scanning = false
    private var discovery: Job? = null
    var emptyResult by mutableStateOf(false)
        private set

    private fun discover(refresh: Boolean = false) {
        val client = transport ?: return
        discovery?.cancel()
        val now = SystemClock.elapsedRealtime()
        if (refresh) roster.invalidate(now)
        if (roster.expire(now)) devices = roster.devices
        emptyResult = false
        client.scan(true)
        routes.keys.forEach(client::queryVolume)
        discovery = scope.launch {
            client.requestDevices()
            var tick = 0
            while (scanning && ready && client === transport) {
                delay(1_000)
                tick++
                // The service restarts discovery itself. Explicit stop/start can flush its cache.
                if (tick == 5 && devices.isEmpty() && !busy && !active) client.scan(true)
                if (tick % 12 == 0 || (roster.rechecking && tick % 2 == 1) ||
                    (devices.isEmpty() && (tick == 2 || tick == 6 || tick == 9))) {
                    client.requestDevices()
                }
                if (roster.rechecking && roster.expire(SystemClock.elapsedRealtime())) {
                    devices = roster.devices
                    Log.i("MeloXMiPlay", "Discovery recheck complete, remaining=${devices.size}")
                }
                emptyResult = tick >= 10 && devices.isEmpty() && !active
            }
        }
    }

    private var nextRefreshAt = 0L
    fun refresh(context: Context) {
        if (!scanning || busy) return
        val now = SystemClock.elapsedRealtime()
        if (now < nextRefreshAt) return
        nextRefreshAt = now + 1_500L
        if (ready && (active || error == null)) {
            error = null
            discover(refresh = true)
        } else if (error != null || transport == null) setPanelVisible(context, true)
    }
    private var handshake: MiPlayHandshake? = null
    var connectingId by mutableStateOf<String?>(null)
        private set
    var phase by mutableStateOf(MiPlayHandshake.Phase.Checking)
        private set
    private var initTimeout: Job? = null
    private var volumeJob: Job? = null
    private val volumeQueue = MiPlayVolumeQueue()
    private val disconnects = mutableMapOf<String, Job>()

    fun setPanelVisible(context: Context, visible: Boolean) {
        scanning = visible
        discovery?.cancel()
        emptyResult = false
        roster.invalidate(SystemClock.elapsedRealtime())
        if (!visible) {
            cancelConnection()
            if (ready) transport?.scan(false)
            return
        }
        if (roster.expire(SystemClock.elapsedRealtime())) devices = roster.devices
        available = runCatching { context.packageManager.getPackageInfo(MiPlayTransport.PACKAGE, 0) }.isSuccess
        if (!available) return
        if (transport != null && error != null && !active && !busy) {
            transport?.close(); transport = null; ready = false
        }
        if (transport == null) {
            error = null
            transport = MiPlayTransport(context, listener)
            initTimeout?.cancel()
            initTimeout = scope.launch {
                delay(15_000)
                if (!ready) error = "等待小米妙播服务初始化超时"
            }
            transport?.bind()
        } else if (ready) discover()
    }

    private val listener = object : MiPlayTransport.Listener {
        override fun onReady() {
            ready = true; error = null; initTimeout?.cancel()
            Log.i("MeloXMiPlay", "Private audio client initialized")
            if (scanning) discover()
        }
        override fun onDevice(id: String, name: String, room: String?) {
            if (!scanning && !routes.containsKey(id)) return
            val found = roster.seen(id, name, room) ?: return
            emptyResult = false
            val updated = roster.devices
            if (updated.size != devices.size) Log.i("MeloXMiPlay", "Discovered devices=${updated.size}")
            devices = updated
            if (routes.containsKey(id)) routes[id] = found
        }
        override fun onLost(id: String?) {
            roster.lost(id, SystemClock.elapsedRealtime())
            // Connected outputs are tracked independently of the discovery cache.
        }
        override fun onConnection(id: String?, state: Int) {
            Log.i("MeloXMiPlay", "Audio route connection state=$state")
            if (id.isNullOrBlank()) return
            handshake?.onState(id, state)
            if (state == 1) disconnects.remove(id)?.cancel()
            if (state <= 0 && routes.containsKey(id) && id !in disconnects) {
                // MiLink can report zero for the original speaker while rebuilding a group.
                disconnects[id] = scope.launch {
                    delay(850)
                    disconnects.remove(id)
                    if (id in routes) {
                        error = "${routes[id]?.name} 已断开，设备可能不支持组合播放"
                        remove(id, notify = false)
                    }
                }
            }
        }
        override fun onVolume(id: String?, value: Double) {
            if (id == null || id !in routes) return
            volumeQueue.report(id, value)?.let { levels[id] = it / 100f }
        }
        override fun onError(message: String) {
            initTimeout?.cancel()
            error = message
            cancelConnection()
            Log.w("MeloXMiPlay", message)
            if (message.contains("服务已断开") || message.contains("服务未连接")) {
                discovery?.cancel()
                ready = false
                routes.keys.toList().forEach { remove(it, notify = false) }
                roster.invalidate(SystemClock.elapsedRealtime())
            }
        }
    }

    private suspend fun confirmTarget(client: MiPlayTransport, request: MiPlayHandshake): Boolean {
        repeat(2) { attempt ->
            if (request.cancelled || !scanning || !ready || client !== transport) return false
            val result = CompletableDeferred<Boolean>()
            client.requestDevices(request.id) { supported, present ->
                result.complete(present || (!supported && roster.confirmed(request.id)))
            }
            if (withTimeoutOrNull(1_500) { result.await() } == true && roster.confirmed(request.id)) return true
            if (attempt == 0 && !request.cancelled) {
                if (!active) client.scan(true)
                delay(1_000)
            }
        }
        roster.lost(request.id, SystemClock.elapsedRealtime())
        return false
    }

    suspend fun cast(target: MiPlayDevice): Boolean = withContext(Dispatchers.Main) {
        val client = transport ?: return@withContext false
        if (!scanning || !ready || busy) return@withContext false
        if (routes.containsKey(target.id)) return@withContext true
        val request = MiPlayHandshake(target.id)
        handshake = request
        busy = true; error = null; connectingId = target.id
        try {
            val result = request.connect(
                checkOnline = { confirmTarget(client, request) },
                prepare = {
                    com.lladlam.melox.usb.MeloXUsbAudioSession.stop()
                    if (DlnaSession.active) DlnaSession.disconnect(resumeLocal = true)
                },
                play = { client.play(miPlayGroupIds(routes.keys, target.id)) },
                stop = { client.stop(target.id) },
                phase = {
                    phase = it
                    Log.i("MeloXMiPlay", "Output connection phase=$it")
                },
            )
            Log.i("MeloXMiPlay", "Output connection result=$result")
            when (result) {
                MiPlayHandshake.Result.Connected -> {
                    // PCM receivers can coexist with the mirror. Queue-sync sessions cannot.
                    if (MeloXLanRuntime.isHostingTogether()) MeloXLanRuntime.stopHostTogether()
                    if (MeloXLanRuntime.isGuestTogether()) MeloXLanRuntime.stopGuestTogether()
                    routes[target.id] = devices.firstOrNull { it.id == target.id } ?: target
                    client.queryVolume(target.id)
                }
                MiPlayHandshake.Result.Offline -> error = "音箱已离线或设备标识已更新，请重新搜索后选择。"
                MiPlayHandshake.Result.Rejected -> error = "妙播未能建立连接。请检查音箱是否被占用，或尝试系统输出。"
                MiPlayHandshake.Result.TimedOut -> error = "等待音箱连接超时，请检查网络后重试。"
                MiPlayHandshake.Result.Cancelled -> Unit
            }
            result == MiPlayHandshake.Result.Connected
        } finally {
            handshake = null; connectingId = null; busy = false
        }
    }

    fun cancelConnection() { handshake?.cancel() }

    fun disconnect() {
        cancelConnection()
        routes.keys.toList().forEach { remove(it) }
    }

    fun remove(id: String, notify: Boolean = true) {
        disconnects.remove(id)?.cancel()
        if (routes.remove(id) == null) return
        levels.remove(id)
        volumeQueue.remove(id)
        if (!volumeQueue.hasWork) volumeJob?.cancel()
        if (notify) transport?.stop(id)
    }

    fun changeVolume(value: Float) = changeVolume(null, value)

    fun changeVolume(id: String?, value: Float) {
        val client = transport ?: return
        val targets = miPlayVolumeTargets(routes.keys, id)
        val percent = volumeQueue.set(targets, value) ?: return
        targets.forEach { levels[it] = percent / 100f }
        if (volumeJob?.isActive == true) return
        volumeJob = scope.launch {
            while (client === transport && volumeQueue.hasWork) {
                volumeQueue.tick(
                    now = SystemClock.elapsedRealtime(),
                    send = client::volume,
                    query = client::queryVolume,
                    unconfirmed = { levels.remove(it) },
                )
                delay(100)
            }
        }
    }
}
