package com.lladlam.melox.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lladlam.melox.R
import com.lladlam.melox.ui.glass.MeloXGlassButton
import com.lladlam.melox.lan.*
import com.lladlam.melox.miplay.MiPlaySession
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
internal fun LanGroupControls(start: (Int, suspend () -> Boolean) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val count = MeloXLanSession.selected.size
    val busy = MeloXLanSession.busy || MiPlaySession.busy || com.lladlam.melox.dlna.DlnaSession.busy
    val enabled = count > 0 && !busy && MeloXLanRuntime.received == null
    val speakers = MiPlaySession.outputs.size
    val active = LanCastGroup.members
    val applied = active.isNotEmpty() && active.map { it.client.device.deviceId }.toSet() == MeloXLanSession.selected.toSet()
    var advanced by remember { mutableStateOf(false) }
    var relay by remember { mutableStateOf(true) }
    val secondary = Color.White.copy(alpha = .78f)
    Column(Modifier.fillMaxWidth().padding(top = 10.dp).clip(RoundedCornerShape(22.dp))
        .background(Color.Black.copy(alpha = .22f)).padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("已选 $count 台" + if (active.isNotEmpty()) "  ·  正在播放到 ${active.size} 台" else "",
            color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
        Text(if (speakers > 0) "一起听会保留已连接的 " + speakers + " 台小米音箱。投放、投送或同步队列会断开妙播。"
            else "投放只让选中的设备出声。一起听时本机也出声，还能加入小米妙播音箱。",
            color = secondary, fontSize = 12.sp, lineHeight = 17.sp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RoomAction("投放", enabled, Modifier.weight(1f), active = applied && !LanCastGroup.playHere) {
                start(R.string.lan_cast_failed) { MeloXLanSession.stream(false) }
            }
            RoomAction("一起听", enabled, Modifier.weight(1f), active = applied && LanCastGroup.playHere) {
                start(R.string.lan_together_failed) { MeloXLanSession.stream(true) }
            }
        }
        if (active.isNotEmpty() && !applied) Text("选择已改变，点上方模式应用到新组合。", color = secondary, fontSize = 12.sp)
        if (count == 1) {
            Text("投送把网易云歌曲与进度交给对方播放，本机暂停。对方需要播放权限。",
                color = secondary, fontSize = 12.sp, lineHeight = 17.sp)
            RoomAction("投送到一台设备", enabled, Modifier.fillMaxWidth()) {
                start(R.string.lan_transfer_failed) { MeloXLanSession.transfer() }
            }
        }
        Text(if (advanced) "收起队列同步 ▴" else "更多 · 网易云队列同步 ▾", fontSize = 13.sp, color = secondary,
            modifier = Modifier.clickable { advanced = !advanced }.padding(vertical = 10.dp))
        if (advanced) {
            Text(if (relay) "✓ 由本机提供音频" else "使用各自账号播放", color = Color.White, fontSize = 13.sp,
                modifier = Modifier.clickable(role = Role.Checkbox) { relay = !relay }.padding(vertical = 10.dp))
            Text("兼容设备按播放队列校准进度。此模式各端独立调音量。", color = secondary, fontSize = 12.sp)
            RoomAction("同步队列", enabled, Modifier.fillMaxWidth()) {
                start(R.string.lan_together_failed) { MeloXLanSession.together(context, relay) }
            }
        }
        if (active.isNotEmpty()) {
            Spacer(Modifier.height(2.dp))
            Text(if (speakers > 0) "Lunora 设备音量" else "投放音量", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            Text(if (speakers > 0) "仅调整 Lunora 接收端。小米音箱音量在上方单独控制。" else "总音量按比例调节所有接收端，保留各台的相对音量。", color = secondary, fontSize = 12.sp)
            LanGainRow(if (speakers > 0) "全部 Lunora" else "全部设备", LanCastGroup.master)
            active.forEach { output -> key(output.client) {
                LanGainRow(output.client.device.name, output.trim) {
                    scope.launch { MeloXLanSession.remove(output) }
                }
            } }
        }
        if (MeloXLanSession.mode != MeloXLanOutputMode.Local) {
            RoomAction(if (speakers > 0) "全部结束并切回本机" else "结束并切回本机", !busy, Modifier.fillMaxWidth()) {
                scope.launch { MeloXLanSession.useLocal() }
            }
        }
        MeloXLanSession.notice?.let { Text(it, color = Color(0xFFFFD9AB), fontSize = 12.sp) }
    }
}

@Composable
private fun RoomAction(label: String, enabled: Boolean, modifier: Modifier, active: Boolean = false, onClick: () -> Unit) {
    // The output sheet is always dark, even when the rest of the app uses a light palette.
    MeloXGlassButton(onClick, modifier.heightIn(min = 44.dp), enabled = enabled,
        surfaceColor = if (active) Color(0xFFE2F2FF) else Color(0xFF354C62),
        contentPadding = PaddingValues(vertical = 10.dp, horizontal = 10.dp)) {
        val ink = if (active) Color(0xFF102D4A) else Color.White
        Text(if (active) "✓ $label" else label, color = ink.copy(alpha = if (enabled) 1f else .66f),
            fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
    }
}

@Composable
private fun LanGainRow(name: String, gain: LanLevel, remove: (() -> Unit)? = null) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, color = Color.White, fontSize = 13.sp)
        Text("${gain.percent}%", fontSize = 13.sp, color = Color.White)
        if (remove != null) Text("移出", color = Color(0xFFFFC4C8), fontSize = 12.sp,
            modifier = Modifier.clickable(enabled = !MeloXLanSession.busy, role = Role.Button, onClick = remove)
                .padding(start = 14.dp, top = 10.dp, bottom = 10.dp))
    }
    OutputPanelSlider(gain.percent / 100f, "$name 投放音量",
        { gain.set((it * 100f).roundToInt()) }, {}, volume = true)
}
