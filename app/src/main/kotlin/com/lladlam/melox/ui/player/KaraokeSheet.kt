package com.lladlam.melox.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lladlam.melox.playback.karaoke.Karaoke
import com.lladlam.melox.playback.karaoke.AcceleratorWorker
import kotlinx.coroutines.launch
import com.lladlam.melox.ui.glass.MeloXGlassIconButton
import com.lladlam.melox.ui.glass.MeloXGlassToggle
import com.lladlam.melox.ui.glass.MeloXIosListRow
import com.lladlam.melox.ui.glass.MeloXSymbol
import com.lladlam.melox.ui.glass.MeloXSymbolIcon
import com.lladlam.melox.ui.settings.SettingsGlassGroup
import com.lladlam.melox.ui.theme.isMeloXDarkTheme
import kotlin.math.roundToInt

internal val LocalOpenKaraoke = compositionLocalOf<(() -> Unit)?> { null }

@Composable
internal fun KaraokeSettingsEntry() {
    var open by rememberSaveable { mutableStateOf(false) }
    val mix by Karaoke.settings.collectAsState()
    SettingsGlassGroup {
        MeloXIosListRow(
            title = "人声分离",
            subtitle = if (mix.enabled) "人声 ${mix.vocals}% · 伴奏 ${mix.backing}%" else "卡拉 OK · 分别调节人声和伴奏",
            subtitleMaxLines = 3,
            leading = { MeloXSymbolIcon(MeloXSymbol.Microphone, color = MaterialTheme.colorScheme.primary) },
            showTopSeparator = false,
            onClick = { open = true },
        )
    }
    if (open) KaraokeSheet { open = false }
}

private enum class MixPreset(val label: String, val vocals: Int, val backing: Int) {
    Backing("纯伴奏", 0, 100),
    Sing("跟唱", 34, 100),
    Vocals("只听人声", 100, 0),
    Original("原曲", 100, 100),
}

@Composable
internal fun KaraokeSheet(onDismiss: () -> Unit) {
    val mix by Karaoke.settings.collectAsState()
    val status by Karaoke.status.collectAsState()
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var probeResult by remember { mutableStateOf<String?>(null) }
    SongGlassSheet(onDismiss) {
        val ink = MaterialTheme.colorScheme.onSurface
        val blue = if (isMeloXDarkTheme()) Color(0xFF78C8FF) else Color(0xFF1477CF)
        val purple = if (isMeloXDarkTheme()) Color(0xFFDAAEFF) else Color(0xFF9551CC)
        Column(
            Modifier.fillMaxWidth().semantics { paneTitle = "人声分离" }
                .verticalScroll(rememberScrollState()).padding(start = 18.dp, end = 18.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "人声分离", Modifier.weight(1f).semantics { heading() },
                    color = ink, fontSize = 23.sp, fontWeight = FontWeight.Bold,
                )
                MeloXGlassIconButton(MeloXSymbol.Xmark, onDismiss, Modifier.size(48.dp), contentDescription = "关闭人声分离面板")
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(Modifier.size(46.dp).background(blue.copy(alpha = .17f), CircleShape), Alignment.Center) {
                    MeloXSymbolIcon(MeloXSymbol.Microphone, color = blue)
                }
                Column(Modifier.weight(1f)) {
                    Text("卡拉 OK", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = ink)
                    Text(status, fontSize = 13.sp, lineHeight = 19.sp, color = ink.copy(alpha = .75f))
                }
                MeloXGlassToggle(
                    mix.enabled, { Karaoke.update(Karaoke.settings.value.copy(enabled = it)) },
                    modifier = Modifier.semantics { contentDescription = "卡拉 OK" },
                )
            }
            GainSlider("人声", MeloXSymbol.Microphone, mix.vocals, blue) {
                Karaoke.update(Karaoke.settings.value.copy(enabled = true, vocals = it))
            }
            GainSlider("伴奏", MeloXSymbol.MusicNote, mix.backing, purple) {
                Karaoke.update(Karaoke.settings.value.copy(enabled = true, backing = it))
            }
            BoxWithConstraints(Modifier.fillMaxWidth().selectableGroup()) {
                val cols = if (maxWidth >= 292.dp * LocalDensity.current.fontScale) 4 else 2
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (group in MixPreset.entries.chunked(cols)) {
                        Row(
                            Modifier.fillMaxWidth().background(ink.copy(alpha = .07f), CircleShape).padding(3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            for (preset in group) {
                                val selected = (mix.enabled || preset == MixPreset.Original) &&
                                    mix.vocals == preset.vocals && mix.backing == preset.backing
                                Box(
                                    Modifier.weight(1f).heightIn(min = 44.dp).clip(CircleShape)
                                        .background(if (selected) blue.copy(alpha = .24f) else Color.Transparent)
                                        .selectable(selected, role = Role.RadioButton) {
                                            Karaoke.update(Karaoke.settings.value.copy(
                                                enabled = preset != MixPreset.Original,
                                                vocals = preset.vocals,
                                                backing = preset.backing,
                                            ))
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(preset.label, color = ink, fontSize = 14.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
                                }
                            }
                        }
                    }
                }
            }
            Text(
                if (mix.enabled) "刻度线为原始音量 100%。关闭开关会保留当前配比。"
                else "拖动滑块或选择分离预设即可开启。刻度线为 100%。",
                fontSize = 13.sp, lineHeight = 19.sp, color = ink.copy(alpha = .72f),
            )
            Row(
                Modifier.fillMaxWidth().background(ink.copy(alpha = .07f), RoundedCornerShape(22.dp)).padding(16.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("优先使用 NPU", color = ink, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                    Text("优先使用手机开放的神经网络加速器，不支持时使用 CPU。轻量模型估算人声，单声道或居中乐器较多时可能有残留。",
                        color = ink.copy(alpha = .72f), fontSize = 13.sp, lineHeight = 19.sp)
                    TextButton(enabled = !checking, onClick = {
                        checking = true
                        probeResult = null
                        scope.launch {
                            try { probeResult = AcceleratorWorker.checkDevice() }
                            finally { checking = false }
                        }
                    }) { Text(if (checking) "正在自检…" else "检测硬件加速") }
                    probeResult?.let {
                        Text("自检结果 · $it", color = ink, fontSize = 13.sp, lineHeight = 19.sp)
                    }
                }
                MeloXGlassToggle(
                    mix.preferNpu, { Karaoke.update(Karaoke.settings.value.copy(preferNpu = it)) },
                    modifier = Modifier.semantics { contentDescription = "优先使用 NPU" },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GainSlider(
    label: String, icon: MeloXSymbol, value: Int, tint: Color, onGain: (Int) -> Unit,
) {
    val ink = MaterialTheme.colorScheme.onSurface
    // Use Slider's gesture, accessibility and key handling with a full-width capsule track.
    Slider(
        value = value.toFloat(), valueRange = 0f..150f, steps = 149,
        onValueChange = { onGain(it.roundToInt().coerceIn(0, 150)) },
        modifier = Modifier.fillMaxWidth().semantics {
            contentDescription = label
            stateDescription = "$value%"
        },
        thumb = { Spacer(Modifier.size(0.dp)) },
        track = {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 58.dp).clip(CircleShape)
                    .background(ink.copy(alpha = .09f)).drawBehind {
                        val rtl = layoutDirection == LayoutDirection.Rtl
                        val fill = size.width * value / 150f
                        val tick = size.width * (if (rtl) 1f else 2f) / 3f
                        drawRect(tint.copy(alpha = .36f), Offset(if (rtl) size.width - fill else 0f, 0f),
                            Size(fill, size.height))
                        drawLine(ink.copy(alpha = .30f), Offset(tick, size.height * .33f),
                            Offset(tick, size.height * .67f), strokeWidth = 2.dp.toPx())
                    }.clearAndSetSemantics { }.padding(horizontal = 18.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                MeloXSymbolIcon(icon, color = ink, iconSize = 20.sp)
                Text(label, Modifier.weight(1f), color = ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text("$value%", color = ink, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }
        },
    )
}
