package com.lladlam.melox.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lladlam.melox.lan.MeloXLanRuntime
import com.lladlam.melox.ui.glass.MeloXGlassDialog

private fun castTime(ms: Long): String {
    val seconds = ms.coerceAtLeast(0) / 1000
    return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}

private fun castSource(value: String?) = when (value?.lowercase()) {
    "netease" -> "网易云音乐"
    "qq", "qqmusic" -> "QQ 音乐"
    "local" -> "本地音乐"
    "bilibili" -> "哔哩哔哩"
    "kugou" -> "酷狗音乐"
    else -> value?.take(28).orEmpty()
}

/** Deliberately separate from the paused local Media3 queue. No remote artwork URLs are opened. */
@Composable
internal fun LanReceiverSheet() {
    val incoming = MeloXLanRuntime.received ?: return
    var open by rememberSaveable(incoming.id) { mutableStateOf(true) }
    val track = incoming.track
    val title = track.title.ifBlank { "正在接收音频" }
    val mode = if (incoming.together) "一起听" else "正在投放"
    val colors = MaterialTheme.colorScheme
    val accent = colors.primary
    val ink = colors.onSurface
    val hint = ink.copy(alpha = .73f)
    if (!open) {
        Box(Modifier.fillMaxSize().safeDrawingPadding().padding(top = 8.dp, start = 36.dp, end = 36.dp),
            contentAlignment = Alignment.TopCenter) {
            Text("$mode  ·  $title", color = colors.onPrimary, fontSize = 13.sp, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.clip(CircleShape).background(accent)
                    .clickable(role = Role.Button) { open = true }.padding(horizontal = 18.dp, vertical = 12.dp))
        }
    }
    MeloXGlassDialog(visible = open, onDismiss = { open = false }, maxHeightFraction = .9f, scrollBody = true) {
        Text("$mode  ·  来自 ${incoming.sender}", fontSize = 14.sp, fontWeight = FontWeight.Medium,
            color = ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Column(Modifier.fillMaxWidth().padding(vertical = 14.dp).clip(RoundedCornerShape(20.dp))
            .background(Brush.linearGradient(listOf(accent.copy(alpha = .16f), accent.copy(alpha = .04f))))
            .padding(16.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(title, color = ink, fontSize = 23.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold,
                maxLines = 3, overflow = TextOverflow.Ellipsis)
            if (track.artist.isNotBlank()) Text(track.artist, color = ink, fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (track.album.isNotBlank()) Text(track.album, color = hint, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (track.durationMs > 0L) {
                val progress = (track.positionMs.toFloat() / track.durationMs).coerceIn(0f, 1f)
                Box(Modifier.fillMaxWidth().padding(top = 12.dp).height(5.dp).clip(CircleShape).background(hint.copy(alpha = .16f))) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(progress).background(accent))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(castTime(track.positionMs), fontSize = 12.sp, color = hint)
                    Text(if (track.ended) "已结束" else if (!track.playing) "已暂停" else if (track.ready) "播放中" else "缓冲中",
                        color = ink, fontSize = 12.sp)
                    Text(castTime(track.durationMs), fontSize = 12.sp, color = hint)
                }
            }
        }
        val details = listOfNotNull(castSource(track.source).takeIf { it.isNotBlank() },
            if (track.index in 0 until track.queueLength) "队列 ${track.index + 1} / ${track.queueLength}" else null,
            "投放音量 ${incoming.level}%")
        Text(details.joinToString("  ·  "), color = hint, fontSize = 13.sp)
        Text("PCM 16 bit  ·  ${incoming.format.sampleRate} Hz  ·  " +
            if (incoming.format.channels == 1) "单声道" else "立体声", color = hint, fontSize = 12.sp,
            modifier = Modifier.padding(top = 4.dp, bottom = 12.dp))
        if (incoming.together) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                LanOutputAction("上一首", track.canPrevious, Modifier.weight(1f)) { MeloXLanRuntime.controlSender("previous") }
                LanOutputAction(if (track.playing) "暂停" else "播放", true, Modifier.weight(1f)) {
                    MeloXLanRuntime.controlSender(if (track.playing) "pause" else "play")
                }
                LanOutputAction("下一首", track.canNext, Modifier.weight(1f)) { MeloXLanRuntime.controlSender("next") }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LanOutputAction("收起", true, Modifier.weight(1f)) { open = false }
            LanOutputAction("停止接收", true, Modifier.weight(1f), colors.error) { MeloXLanRuntime.stopReceiving() }
        }
    }
}
