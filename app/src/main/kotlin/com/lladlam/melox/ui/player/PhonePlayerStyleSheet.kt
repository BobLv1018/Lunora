package com.lladlam.melox.ui.player

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lladlam.melox.ui.glass.MeloXGlassIconButton
import com.lladlam.melox.ui.glass.MeloXSymbol
import com.lladlam.melox.ui.settings.MeloXPlayerShell
import com.lladlam.melox.ui.settings.PhoneCoverChoices

/** The same actions menus also appear in search and library, outside of playback. */
internal val LocalOpenPlayerStyle = compositionLocalOf<(() -> Unit)?> { null }

@Composable
internal fun PhonePlayerStyleSheet(
    selected: MeloXPlayerShell,
    onDismiss: () -> Unit,
    onSelect: (MeloXPlayerShell) -> Unit,
) {
    SongGlassSheet(onDismiss) {
        Column(
            Modifier.fillMaxWidth().semantics { paneTitle = "播放器样式" }
                .verticalScroll(rememberScrollState()).padding(bottom = 16.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "播放器样式", modifier = Modifier.weight(1f).semantics { heading() },
                    fontSize = 22.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface,
                )
                MeloXGlassIconButton(
                    MeloXSymbol.Xmark, onDismiss, Modifier.size(48.dp), contentDescription = "关闭播放器样式",
                )
            }
            PhoneCoverChoices(selected, onSelect)
        }
    }
}
