package com.lladlam.melox.ui.player

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lladlam.melox.R
import com.lladlam.melox.dlna.DlnaDevice
import com.lladlam.melox.dlna.isXiaomiSpeaker
import com.lladlam.melox.dlna.DlnaDiscovery
import com.lladlam.melox.dlna.DlnaSession
import com.lladlam.melox.miplay.MiPlaySession
import kotlin.math.roundToInt
import com.lladlam.melox.usb.MeloXUsbAudioSession
import androidx.compose.runtime.DisposableEffect
import com.lladlam.melox.lan.AudioRelayHost
import com.lladlam.melox.lan.MeloXLanConnectResult
import com.lladlam.melox.lan.MeloXLanDevice
import com.lladlam.melox.lan.MeloXLanOutputMode
import com.lladlam.melox.lan.MeloXLanPermissions
import com.lladlam.melox.lan.MeloXLanRuntime
import com.lladlam.melox.lan.MeloXLanSession
import com.lladlam.melox.ui.glass.MeloXGlassButton
import com.lladlam.melox.ui.glass.MeloXGlassButtonStyle
import com.lladlam.melox.ui.glass.MeloXGlassDialog
import com.lladlam.melox.ui.glass.MeloXGlassTextField
import com.lladlam.melox.ui.glass.MeloXShapes
import com.lladlam.melox.ui.glass.MeloXSymbol
import com.lladlam.melox.ui.glass.MeloXSymbolIcon
import com.lladlam.melox.ui.glass.MeloXSystemColors
import com.lladlam.melox.ui.glass.meloXLiquidButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.lladlam.melox.lan.LanPeers
import com.lladlam.melox.lan.validLanAddress
import kotlinx.coroutines.launch

/** Always composed by the app host; only discovery is scoped to panel visibility. */
@Composable
internal fun MeloXLanOutputPanel(
    visible: Boolean,
    state: MeloXPlaybackUiState,
    outputName: String,
    onLocalOptions: () -> Unit,
    onDismiss: () -> Unit,
    systemSpeakers: @Composable () -> Unit = {},
) {
    val uiResources = LocalResources.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val searching = visible && lifecycle.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
    var addressDialog by remember(visible) { mutableStateOf(false) }
    var address by remember(visible) { mutableStateOf("") }
    var directed by remember(visible) { mutableStateOf<String?>(null) }
    var scanMessage by remember(visible) { mutableStateOf<String?>(null) }
    var reveal by remember(visible) { mutableStateOf(false) }
    LaunchedEffect(reveal, searching) {
        if (reveal && searching) delay(30_000L)
        reveal = false
    }
    var refreshTick by remember { mutableIntStateOf(0) }
    var scanningDlna by remember { mutableStateOf(false) }
    var pinTarget by remember { mutableStateOf<MeloXLanDevice?>(null) }
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var rememberDevice by remember { mutableStateOf(true) }
    var permissionGranted by remember { mutableStateOf(MeloXLanPermissions.has(context)) }
    val peers = remember(visible, permissionGranted) { LanPeers() }
    var devices by remember(visible, permissionGranted, directed) { mutableStateOf<List<MeloXLanDevice>>(emptyList()) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        permissionGranted = it
    }
    val known = remember(visible, permissionGranted) { linkedMapOf<String, Pair<DlnaDevice, Long>>() }
    var renderers by remember(visible, permissionGranted) { mutableStateOf<List<DlnaDevice>>(emptyList()) }
    DisposableEffect(searching) {
        if (searching) {
            permissionGranted = MeloXLanPermissions.has(context)
            MeloXUsbAudioSession.refreshDevices(context)
            MiPlaySession.setPanelVisible(context, true)
        }
        onDispose { if (searching) MiPlaySession.setPanelVisible(context, false) }
    }
    LaunchedEffect(visible, permissionGranted, searching) {
        if (!searching) pin = ""
        if (!visible || !permissionGranted) {
            pinTarget = null
            pin = ""
            error = null
            addressDialog = false
            directed = null
        }
    }
    LaunchedEffect(searching, permissionGranted, refreshTick, directed) {
        if (!searching || !permissionGranted) return@LaunchedEffect
        MeloXLanRuntime.ensureStarted(context)
        val target = directed
        if (target != null) devices = emptyList()
        scanMessage = if (target != null) "正在查找 $target…" else "正在搜索附近的 Lunora…"
        while (true) {
            try {
                val found = MeloXLanRuntime.scan(context, target = target)
                devices = peers.update(found, android.os.SystemClock.elapsedRealtime(), target)
                scanMessage = when {
                    target != null && devices.isEmpty() -> "未收到回复，请检查 IP 和对方接收开关"
                    devices.isEmpty() -> "暂未发现设备，请确认对方已开启接收"
                    else -> null
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                devices = peers.update(emptyList(), android.os.SystemClock.elapsedRealtime(), target)
                scanMessage = uiResources.getString(R.string.lan_scan_failed)
            }
            if (target != null) break
            delay(2_000L)
        }
    }

    LaunchedEffect(searching, permissionGranted, refreshTick) {
        if (!searching || !permissionGranted) return@LaunchedEffect
        scanningDlna = true
        try {
            while (true) {
                try {
                    DlnaDiscovery.scan(context).collect { found ->
                        known[found.id] = found to android.os.SystemClock.elapsedRealtime()
                        renderers = known.values.map { it.first }
                    }
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (failure: Exception) {
                    android.util.Log.w("MeloXMiPlay", "DLNA scan failed: ${failure.javaClass.simpleName}")
                }
                val now = android.os.SystemClock.elapsedRealtime()
                known.entries.removeAll { now - it.value.second > 45_000L }
                renderers = known.values.map { it.first }
                scanningDlna = false
                delay(5_000)
            }
        } finally { scanningDlna = false }
    }

    fun refreshSpeakers() {
        permissionGranted = MeloXLanPermissions.has(context)
        directed = null
        refreshTick++
        if (MiPlaySession.available) MiPlaySession.refresh(context)
    }

    fun connect(device: MeloXLanDevice, suppliedPin: String? = null) {
        if (MeloXLanSession.busy || MiPlaySession.busy || DlnaSession.busy) return
        error = null
        scope.launch {
            try {
                when (MeloXLanSession.connect(context, device, suppliedPin, rememberDevice)) {
                    MeloXLanConnectResult.Connected -> { pinTarget = null; pin = "" }
                    MeloXLanConnectResult.PinRequired -> {
                        if (suppliedPin == null) rememberDevice = true
                        pinTarget = device
                        pin = ""
                        if (suppliedPin != null) error = "配对码不正确，请查看对方设备上的最新配对码"
                    }
                    MeloXLanConnectResult.Failed -> { error = uiResources.getString(R.string.lan_connect_failed) }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) { error = uiResources.getString(R.string.lan_connect_failed) }
        }
    }

    fun startAction(failure: Int, action: suspend () -> Boolean) {
        if (MeloXLanSession.busy || MiPlaySession.busy || DlnaSession.busy) return
        error = null
        scope.launch {
            try {
                if (!action()) error = MeloXLanSession.notice ?: uiResources.getString(failure)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) { error = uiResources.getString(failure) }
        }
    }

    val routeBusy = MeloXLanSession.busy || MiPlaySession.busy || DlnaSession.busy
    fun joinSpeaker(renderer: com.lladlam.melox.miplay.MiPlayDevice, includeSelected: Boolean) {
        error = null
        scope.launch {
            try {
                if (!MeloXLanSession.joinSpeaker(renderer, includeSelected)) error = MeloXLanSession.notice
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) { error = uiResources.getString(R.string.lan_together_failed) }
        }
    }
    val mixed = MeloXLanSession.mixedLabel
    val connection = MeloXLanSession.client
    val peer = MeloXLanSession.device
    val mode = MeloXLanSession.mode
    val guestTogether = MeloXLanRuntime.guestTogether
    val connected = connection != null && peer != null
    val shownDevices = if (!permissionGranted) emptyList() else
        (MeloXLanSession.connections.map { it.device } + devices)
            .filter { directed == null || it.address == directed }.distinctBy { it.deviceId }
    MeloXAudioOutputPlaybackPanel(
        visible = visible,
        state = state,
        outputName = MeloXUsbAudioSession.device?.productName ?: mixed ?: MiPlaySession.label ?: DlnaSession.device?.name ?: outputName,
        localSelected = mode == MeloXLanOutputMode.Local && !DlnaSession.active && !MiPlaySession.active && !MeloXUsbAudioSession.active,
        onOutputClick = {
            if (routeBusy) return@MeloXAudioOutputPlaybackPanel
            if (MeloXUsbAudioSession.active) scope.launch { MeloXUsbAudioSession.stop() }
            else if (mixed != null) scope.launch { MeloXLanSession.useLocal() }
            else if (MiPlaySession.active) MiPlaySession.disconnect()
            else if (DlnaSession.active) scope.launch { DlnaSession.disconnect() }
            else if (mode == MeloXLanOutputMode.Local) onLocalOptions()
            else scope.launch { MeloXLanSession.useLocal() }
        },
        onDismiss = onDismiss,
        actions = {
            if (MiPlaySession.available) {
                Text(stringResource(R.string.miplay_devices), color = Color.White.copy(alpha = .60f),
                    fontSize = 11.sp, modifier = Modifier.padding(top = 8.dp, bottom = 6.dp))
                val outputs = MiPlaySession.outputs
                val discovered = MiPlaySession.devices
                val xiaomiDevices = androidx.compose.runtime.remember(outputs, discovered) {
                    com.lladlam.melox.miplay.miPlayDisplayRows(outputs, discovered)
                }
                val selectedCount = MeloXLanSession.selected.size
                val canJoin = MiPlaySession.ready && !routeBusy && MeloXLanRuntime.received == null
                if (xiaomiDevices.isNotEmpty()) {
                    val hint = when {
                        mixed != null -> "Lunora 与小米音箱正在一起听，音量分组调节。"
                        MeloXLanRuntime.received != null -> "请先结束本机接收，再加入小米音箱。"
                        mode == MeloXLanOutputMode.Cast -> "小米音箱连接成功后，当前投放会切换为一起听。"
                        selectedCount > 0 -> "点音箱名称连接妙播，点「一起听」也会加入选中的 " + selectedCount + " 台 Lunora 设备。"
                        else -> "可逐台加入小米音箱，也能与下方的 Lunora 设备一起听。"
                    }
                    Text(hint, color = Color.White.copy(.86f), fontSize = 12.sp, lineHeight = 17.sp)
                    Text("手机是否同时出声由系统决定，不同设备可能有延迟。", color = Color.White.copy(.72f),
                        fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(bottom = 8.dp))
                }
                if (outputs.size > 1) {
                    val allReported = outputs.all { MiPlaySession.level(it.id) != null }
                    val mean = MiPlaySession.volume?.takeIf { allReported }
                    val status = mean?.let { "平均 ${(it * 100).roundToInt()}% · 拖动统一设置" } ?: "等待各台音量回报"
                    Text("全部音箱 · $status", color = Color.White, fontSize = 13.sp)
                    OutputPanelSlider(mean ?: 0f, "全部音箱音量", { MiPlaySession.changeVolume(it) }, {},
                        enabled = mean != null, volume = true)
                    Spacer(Modifier.height(10.dp))
                }
                xiaomiDevices.forEach { renderer ->
                    val active = MiPlaySession.isConnected(renderer.id)
                    val foreground = if (active) Color.Black else Color.White
                    Row(
                        Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(RoundedCornerShape(22.dp))
                            .meloXLiquidButton(shape = RoundedCornerShape(22.dp),
                                surfaceColor = if (active) Color(0xFFFFFDEB) else Color.Black.copy(alpha = .40f))
                            .semantics { selected = active }
                            .clickable(enabled = if (active) !routeBusy else canJoin, role = Role.Button) {
                                error = null
                                if (active) MiPlaySession.remove(renderer.id) else joinSpeaker(renderer, includeSelected = false)
                            }.padding(horizontal = 18.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MeloXSymbolIcon(if (active) MeloXSymbol.CheckCircle else MeloXSymbol.Devices, Modifier.size(24.dp), if (active) MeloXSystemColors.Red else foreground)
                        Column(Modifier.weight(1f).padding(start = 16.dp)) {
                            Text(renderer.name, color = foreground, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val subtitle = if (MiPlaySession.connectingId == renderer.id) MiPlaySession.phase.label
                                else if (active) "已连接 · 轻点移出" else renderer.room.ifBlank { "轻点加入" }
                            Text(subtitle, color = foreground.copy(alpha = .70f), fontSize = 11.sp)
                        }
                        if (!active) LanOutputAction("一起听", canJoin, Modifier.padding(start = 6.dp), Color.White) {
                            joinSpeaker(renderer, includeSelected = true)
                        }
                    }
                    if (active) androidx.compose.runtime.key(renderer.id) {
                        val level = MiPlaySession.level(renderer.id)
                        Text(renderer.name + (level?.let { "  ${(it * 100).roundToInt()}%" } ?: " · 等待音量回报"),
                            color = Color.White, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        OutputPanelSlider(level ?: 0f, renderer.name + "音量",
                            { MiPlaySession.changeVolume(renderer.id, it) }, {}, enabled = level != null, volume = true)
                        Spacer(Modifier.height(10.dp))
                    }
                }
                if (xiaomiDevices.isEmpty() && MiPlaySession.error == null) {
                    Text(
                        if (MiPlaySession.emptyResult) "妙播暂未发现音箱，仍在监听设备。"
                        else stringResource(R.string.miplay_searching),
                        color = Color.White.copy(alpha = .75f), fontSize = 12.sp)
                }
                MiPlaySession.error?.let { Text(it, color = Color(0xFFFFB4AB), fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp)) }
                if (MiPlaySession.busy) {
                    LanOutputAction("取消连接", true, Modifier.fillMaxWidth(), onClick = MiPlaySession::cancelConnection)
                } else if (!MiPlaySession.active) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LanOutputAction("重新搜索", !MiPlaySession.busy && !scanningDlna, Modifier.weight(1f), onClick = ::refreshSpeakers)
                        if (android.os.Build.VERSION.SDK_INT >= 34) {
                            LanOutputAction("系统输出", !MiPlaySession.busy, Modifier.weight(1f)) {
                                // The system sheet may close immediately if no audio session is active.
                                if (!openMiPlaySystemOutputs(context)) onLocalOptions()
                            }
                        }
                    }
                }
                if (MiPlaySession.active && !routeBusy) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LanOutputAction("刷新音箱和音量", true, Modifier.weight(1f)) { MiPlaySession.refresh(context) }
                        LanOutputAction(stringResource(R.string.miplay_disconnect), true, Modifier.weight(1f)) {
                            MiPlaySession.disconnect()
                        }
                    }
                }
            }
            if (!MiPlaySession.busy) systemSpeakers()
            if (guestTogether) {
                LanOutputAction(stringResource(R.string.lan_together_stop), !MeloXLanSession.busy, Modifier.fillMaxWidth()) {
                    MeloXLanRuntime.stopGuestTogether()
                }
                Spacer(Modifier.height(12.dp))
            }
        },
        devices = {
            if (!permissionGranted) {
                Spacer(Modifier.height(8.dp))
                LanOutputAction("允许搜索局域网设备", true, Modifier.fillMaxWidth()) {
                    permissionLauncher.launch(MeloXLanPermissions.permission())
                }
            }
            UsbAudioOutputRows(onDismiss)
            AudioRelayOutputRows(permissionGranted)
            if (permissionGranted) {
                Text("附近的 Lunora · 可多选", color = Color.White, fontSize = 14.sp,
                    modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
                scanMessage?.let { Text(it, color = Color.White.copy(alpha = .72f), fontSize = 12.sp) }
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LanOutputAction("按 IP 查找", !MeloXLanSession.busy, Modifier.weight(1f)) { addressDialog = true }
                    LanOutputAction(if (directed == null) "刷新设备" else "恢复自动搜索", !MeloXLanSession.busy,
                        Modifier.weight(1f), onClick = ::refreshSpeakers)
                }
            }
            shownDevices.forEach { device ->
                Spacer(Modifier.height(8.dp))
                val active = device.deviceId in MeloXLanSession.selected
                val running = com.lladlam.melox.lan.LanCastGroup.members.any { it.client.device.deviceId == device.deviceId }
                val linked = MeloXLanSession.connections.any { it.device.deviceId == device.deviceId && it.isConnected }
                val paired = MeloXLanRuntime.isPaired(context, device.deviceId)
                val foreground = if (active) Color.Black else Color.White
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp))
                        .meloXLiquidButton(
                            shape = RoundedCornerShape(22.dp),
                            surfaceColor = if (active) Color(0xFFFFFDEB) else Color.Black.copy(alpha = .40f),
                        )
                        .semantics { selected = active }
                        .clickable(enabled = !routeBusy, role = Role.Button) {
                            error = null
                            if (linked) MeloXLanSession.toggle(device.deviceId) else connect(device)
                        }
                        .padding(horizontal = 18.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MeloXSymbolIcon(if (active) MeloXSymbol.CheckCircle else MeloXSymbol.Devices, Modifier.size(24.dp), if (active) Color(0xFF4786FF) else foreground)
                    Column(Modifier.weight(1f).padding(start = 16.dp)) {
                        Text(device.name, color = foreground, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            device.platform + (if (running && mode == MeloXLanOutputMode.Together) " · 一起听" else if (running) " · 正在投放" else if (linked) " · 已连接" else "") +
                                (if (paired) " · 已记住" else "") + (if (active) " · 已选" else ""),
                            color = foreground.copy(alpha = .74f), fontSize = 12.sp,
                        )
                    }
                }
            }
            if (connected && !guestTogether) LanGroupControls(::startAction)
            else if (shownDevices.isNotEmpty()) Text("轻点设备即可连接，选好后可一起听或投放。", color = Color.White.copy(.8f),
                fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
            Text(
                stringResource(R.string.dlna_devices), color = Color.White.copy(alpha = .60f),
                fontSize = 11.sp, modifier = Modifier.padding(top = 14.dp, bottom = 6.dp),
            )
            val dlnaDevices = (listOfNotNull(DlnaSession.device) + renderers.sortedByDescending { it.isXiaomiSpeaker() }).distinctBy { it.id }
            dlnaDevices.forEach { renderer ->
                val active = DlnaSession.device?.id == renderer.id
                val foreground = if (active) Color.Black else Color.White
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(RoundedCornerShape(22.dp))
                        .meloXLiquidButton(shape = RoundedCornerShape(22.dp),
                            surfaceColor = if (active) Color(0xFFFFFDEB) else Color.Black.copy(alpha = .40f))
                        .semantics { selected = active }
                        .clickable(enabled = !DlnaSession.busy && !MeloXLanSession.busy && !MiPlaySession.busy, role = Role.Button) {
                            scope.launch {
                                if (active || DlnaSession.cast(context, renderer)) onDismiss()
                            }
                        }.padding(horizontal = 18.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MeloXSymbolIcon(if (active) MeloXSymbol.CheckCircle else MeloXSymbol.Devices, Modifier.size(24.dp), if (active) MeloXSystemColors.Red else foreground)
                    Column(Modifier.weight(1f).padding(start = 16.dp)) {
                        Text(renderer.name, color = foreground, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(listOf(renderer.manufacturer, renderer.model).filter { it.isNotBlank() }.distinct().joinToString(" · "),
                            color = foreground.copy(alpha = .55f), fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            if (permissionGranted && dlnaDevices.isEmpty()) Text(
                stringResource(if (scanningDlna) R.string.dlna_searching else R.string.dlna_empty),
                color = Color.White.copy(alpha = .45f), fontSize = 11.sp,
            )
            if (DlnaSession.active) LanOutputAction(stringResource(R.string.dlna_disconnect), !DlnaSession.busy, Modifier.fillMaxWidth()) {
                scope.launch { DlnaSession.disconnect() }
            }
            DlnaSession.error?.let { Text(it, color = Color(0xFFFFB4AB), fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp)) }
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                if (permissionGranted && MeloXLanRuntime.receiving()) {
                    Text(if (reveal) "本机配对码 · ${MeloXLanRuntime.pin(context)}" else "查看本机配对码",
                        color = Color.White.copy(alpha = .82f), fontSize = 12.sp,
                        modifier = Modifier.clickable { reveal = !reveal }.padding(vertical = 12.dp))
                }
                if (connected) {
                    Text(
                        stringResource(R.string.lan_close_device), color = Color.White.copy(alpha = .75f), fontSize = 11.sp,
                        modifier = Modifier.clip(MeloXShapes.capsule).clickable(enabled = !MeloXLanSession.busy) { MeloXLanSession.disconnect() }.padding(10.dp),
                    )
                }
            }
            error?.takeUnless { it == MeloXLanSession.notice && connected }?.let { Text(it, color = Color(0xFFFFB4AB), fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp)) }
        },
    )

    if (visible && addressDialog) MeloXGlassDialog(visible = true, onDismiss = { addressDialog = false }) {
        Text("按 IP 查找 Lunora", fontWeight = FontWeight.Bold)
        Text("输入对方「设置 → 局域网秒播」中的局域网 IPv4 地址，无需端口。", fontSize = 13.sp,
            modifier = Modifier.padding(vertical = 10.dp))
        MeloXGlassTextField(value = address,
            onValueChange = { if (it.trim().length <= 15) address = it.trim() },
            placeholder = { Text("192.168.1.10") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii))
        if (address.isNotEmpty() && !validLanAddress(address)) Text("请填写有效的私有 IPv4 地址", fontSize = 12.sp)
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LanOutputAction("取消", true, Modifier.weight(1f)) { addressDialog = false }
            LanOutputAction("查找", validLanAddress(address), Modifier.weight(1f)) {
                directed = address
                addressDialog = false
                refreshTick++
            }
        }
    }

    MeloXGlassDialog(visible = visible && pinTarget != null, onDismiss = { pinTarget = null; pin = "" }) {
        Text(stringResource(R.string.lan_pin_title), fontWeight = FontWeight.Bold)
        Text("在 ${pinTarget?.name.orEmpty()} 的「设置 → 局域网秒播」中查看配对码", fontSize = 12.sp, modifier = Modifier.padding(vertical = 8.dp))
        MeloXGlassTextField(
            value = pin,
            onValueChange = { pin = it.filter { c -> c in '0'..'9' }.take(4) },
            placeholder = { Text(stringResource(R.string.lan_pin_hint_short)) },
            visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
        )
        Row(Modifier.fillMaxWidth().clickable(role = Role.Checkbox, enabled = !MeloXLanSession.busy) {
            rememberDevice = !rememberDevice
        }, verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.material3.Checkbox(checked = rememberDevice, onCheckedChange = null,
                modifier = Modifier.padding(12.dp))
            Text("记住此设备，下次免输配对码", fontSize = 13.sp)
        }
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LanOutputAction(stringResource(R.string.action_cancel), !MeloXLanSession.busy, Modifier.weight(1f)) { pinTarget = null; pin = "" }
            LanOutputAction(stringResource(R.string.lan_connect), !MeloXLanSession.busy && pin.length == 4, Modifier.weight(1f)) { pinTarget?.let { connect(it, pin) } }
        }
        error?.let { Text(it, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp)) }
    }
}

@Composable
private fun AudioRelayOutputRows(permissionGranted: Boolean) {
    val context = LocalContext.current
    val relay = AudioRelayHost.state.collectAsState().value
    val request = relay.pending
    val detail = Color.White.copy(alpha = .80f)
    Column(
        Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text("AudioRelay · 共享本机音乐", color = Color.White, fontWeight = FontWeight.Medium, fontSize = 15.sp)
        Text(
            when {
                !permissionGranted -> "请先允许访问局域网设备。"
                relay.peer.isNotBlank() && relay.streaming -> "正在向 ${relay.peer} 发送音频"
                relay.peer.isNotBlank() -> "${relay.peer} 已连接，等待本机播放"
                relay.enabled && relay.address.isBlank() -> "正在启动共享…"
                relay.enabled -> "在接收端 AudioRelay 0.26.1 的 Player 中选择 Lunora，或输入 ${relay.address}。请在这里确认连接。"
                else -> "在另一台设备的 AudioRelay 0.26.1 → Player 中连接本机，需在这里手动允许。"
            },
            color = detail, fontSize = 12.sp, lineHeight = 17.sp,
        )
        Text("音频以明文传输，请仅在可信局域网内开启。", color = detail, fontSize = 12.sp, lineHeight = 17.sp)
        if (relay.error.isNotBlank()) Text(relay.error, color = Color(0xFFFFB4AB), fontSize = 12.sp, lineHeight = 17.sp)
        if (relay.enabled && request.isNotBlank()) {
            Text("$request 请求收听本机音乐，请在 30 秒内确认。", color = Color.White, fontSize = 14.sp)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LanOutputAction("拒绝", true, Modifier.weight(1f), Color.White) { AudioRelayHost.reject(relay) }
                LanOutputAction("允许", permissionGranted, Modifier.weight(1f), Color.White) { AudioRelayHost.approve(relay) }
            }
        }
        if (relay.enabled) {
            LanOutputAction("停止共享", true, Modifier.fillMaxWidth(), Color.White) { AudioRelayHost.stop() }
        } else if (permissionGranted) {
            LanOutputAction("开启共享", true, Modifier.fillMaxWidth(), Color.White) { AudioRelayHost.start(context.applicationContext) }
        }
    }
}

@Composable
internal fun LanOutputAction(label: String, enabled: Boolean, modifier: Modifier, textColor: Color = Color.Unspecified, onClick: () -> Unit) {
    MeloXGlassButton(onClick = onClick, enabled = enabled, modifier = modifier, style = MeloXGlassButtonStyle.Bordered, shape = MeloXShapes.capsule) {
        Text(label, color = textColor, fontSize = 12.sp, maxLines = 1)
    }
}
