package com.lladlam.melox.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lladlam.melox.playback.karaoke.Karaoke
import com.lladlam.melox.ui.glass.MeloXSymbol
import com.lladlam.melox.ui.glass.MeloXSymbolIcon
import com.lladlam.melox.ui.glass.playerControlGlass
import com.lladlam.melox.ui.layout.currentPaneSizeDp
import kotlin.math.roundToInt

/** Keep wrapping stable while controls fade. Gain changes invalidate only the rail. */
@Composable
internal fun BoxScope.karaokeLyricsInset(visible: Boolean, bottom: Dp): Dp {
    val open = LocalOpenKaraoke.current ?: return 0.dp
    val pane = currentPaneSizeDp()
    val density = LocalDensity.current
    if (pane.width < 350.dp || pane.height < 610.dp || density.fontScale > 1.35f) return 0.dp
    val settings = Karaoke.settings.collectAsState()
    val enabled by remember(settings) { derivedStateOf { settings.value.enabled } }
    if (!enabled) return 0.dp
    if (visible && !LocalLyricsIdleBlocked.current && WindowInsets.ime.getBottom(density) == 0) {
        VocalRail(Modifier.align(Alignment.BottomEnd).padding(bottom = bottom + 8.dp), open)
    }
    return 50.dp
}

@Composable
private fun VocalRail(modifier: Modifier, open: () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val settings by Karaoke.settings.collectAsState()
    val gain = settings.vocals
    fun adjust(percent: Int): Boolean {
        val current = Karaoke.settings.value
        val next = percent.coerceIn(0, 150)
        if (!current.enabled || current.vocals == next) return false
        Karaoke.update(current.copy(vocals = next))
        return true
    }
    Column(
        modifier.width(46.dp).clip(CircleShape).playerControlGlass(Color.White.copy(.14f))
            .background(Color.Black.copy(.32f)),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (expanded) {
            Box(
                Modifier.fillMaxWidth().weight(1f, fill = false).height(104.dp)
                    .semantics {
                        contentDescription = "人声音量"
                        stateDescription = "$gain%"
                        progressBarRangeInfo = ProgressBarRangeInfo(gain.toFloat(), 0f..150f, 149)
                        setProgress { adjust(it.roundToInt()) }
                    }.pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown()
                            down.consume()
                            fun setAt(y: Float) = adjust(((1f - y / size.height.coerceAtLeast(1)) * 150f).roundToInt())
                            setAt(down.position.y)
                            while (true) {
                                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                if (change.isConsumed || !change.pressed) break
                                change.consume()
                                setAt(change.position.y)
                            }
                        }
                    }.drawBehind {
                        val y = size.height * (1f - gain / 150f)
                        drawRect(Color(0xFF92D1FF), Offset(0f, y), Size(size.width, size.height - y))
                        drawLine(Color.White.copy(.86f), Offset(10.dp.toPx(), size.height / 3f),
                            Offset(size.width - 10.dp.toPx(), size.height / 3f), strokeWidth = 2.dp.toPx())
                    },
            )
        }
        Box(
            Modifier.size(46.dp).clip(CircleShape)
                .clickable(role = Role.Button) { expanded = !expanded },
            contentAlignment = Alignment.Center,
        ) {
            MeloXSymbolIcon(MeloXSymbol.Microphone, color = Color.White, iconSize = 20.sp,
                contentDescription = if (expanded) "收起人声滑块" else "调节人声")
        }
        Box(
            Modifier.fillMaxWidth().height(44.dp)
                .clickable(role = Role.Button, onClickLabel = "打开人声分离", onClick = open),
            contentAlignment = Alignment.Center,
        ) {
            Text("$gain%", color = Color.White, fontSize = 11.sp, maxLines = 1)
        }
    }
}
