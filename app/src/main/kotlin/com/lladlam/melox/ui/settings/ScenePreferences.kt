package com.lladlam.melox.ui.settings

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lladlam.melox.ui.artwork.MoonlitCover
import com.lladlam.melox.ui.glass.MeloXGlassToggle
import com.lladlam.melox.ui.glass.MeloXIosListRow
import com.lladlam.melox.ui.glass.MeloXSettingsDropdown
import com.lladlam.melox.ui.glass.MeloXSymbol
import com.lladlam.melox.ui.glass.MeloXSymbolIcon
import com.lladlam.melox.ui.layout.LocalLunoraViewport
import com.lladlam.melox.ui.layout.LocalTelevisionShell
import com.lladlam.melox.ui.layout.MeloXDeviceProfile
import com.lladlam.melox.ui.layout.rememberMeloXWindowInfo
import com.lladlam.melox.ui.player.*
import com.lladlam.melox.ui.onboarding.LanyinMotionGlobal
import com.lladlam.melox.ui.onboarding.LanyinMotionTier
import com.lladlam.melox.ui.theme.isMeloXDarkTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
internal fun RecordPreferences() {
    val context = LocalContext.current
    val shell = MeloXSettingsRuntime.playerShell
    val phone = rememberMeloXWindowInfo().deviceProfile == MeloXDeviceProfile.Phone &&
        LocalLunoraViewport.current?.tabletRail != true && LocalTelevisionShell.current != true
    val style = recordStyle()
    val select: (MeloXPlayerShell) -> Unit = {
        if (it.isCoverLayout) selectPhonePlayerShell(context, it)
        else if (it != shell) MeloXSettingsPreferences.setString(context, "player_shell", it.name)
    }
    SettingsGlassGroup {
        val original = listOf(MeloXPlayerShell.AppleMusic, MeloXPlayerShell.Classic)
        if (phone) {
            val colors = MaterialTheme.colorScheme
            Text("播放器布局", color = colors.onSurface, fontSize = 17.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 8.dp))
            PhoneCoverChoices(shell, select)
            Row(Modifier.fillMaxWidth().selectableGroup().padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("原有布局", color = colors.onSurfaceVariant, fontSize = 13.sp, modifier = Modifier.weight(1f))
                for (option in original) {
                    val active = option == shell
                    Box(Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(16.dp))
                        .background(if (active) colors.primaryContainer else colors.onSurface.copy(.045f))
                        .selectable(active, role = Role.RadioButton, onClick = { select(option) }),
                        contentAlignment = Alignment.Center) {
                        Text(option.title, textAlign = TextAlign.Center, fontSize = 14.sp,
                            color = if (active) colors.onPrimaryContainer else colors.onSurface)
                    }
                }
            }
        } else {
            MeloXSettingsDropdown(
                title = "播放器布局",
                selected = if (shell.isCoverLayout) MeloXPlayerShell.AppleMusic else shell,
                items = original.map { it to it.title },
                onSelected = select,
                grouped = true,
            )
        }
        if (!phone || !shell.isCoverLayout) MeloXSettingsDropdown(
            title = "唱片样式", selected = style,
            items = RecordStyle.entries.map { it to it.title },
            onSelected = { MeloXSettingsPreferences.setString(context, RECORD_STYLE, it.name) },
            grouped = true,
        )
        if (style != RecordStyle.Cover) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                RecordArtwork(null, Modifier.size(70.dp), playing = false, preview = true, style = style,
                    placeholder = remember { MoonlitCover() })
                Text(if (MeloXSettingsRuntime.reduceMotion || !MeloXSettingsRuntime.artworkMotionEnabled)
                    "当前已减少动态效果或关闭封面动画，唱片保持静止。"
                    else "播放时渐渐转动，暂停后缓缓停下。进入歌词页会自动收起外圈。",
                    modifier = Modifier.weight(1f).padding(start = 16.dp), fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            val spin = booleanSetting(RECORD_SPIN, true)
            SceneSwitch("播放时旋转", RECORD_SPIN, spin)
            if (spin) {
                PreferenceFloatSlider(context, "旋转周期", RECORD_PERIOD, 22f, 8f..48f, 19) {
                    "${it.roundToInt()} 秒 / 圈"
                }
            }
        }
    }
}

@Composable
internal fun PhoneCoverChoices(selected: MeloXPlayerShell, select: (MeloXPlayerShell) -> Unit) {
    val colors = MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
        val columns = if (maxWidth >= 400.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)) 4 else 2
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (row in MeloXPlayerShell.coverLayouts.chunked(columns)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (layout in row) {
                        val active = selected == layout
                        val shape = RoundedCornerShape(16.dp)
                        Box(
                            Modifier.weight(1f).clip(shape)
                                .background(if (active) colors.primary.copy(.10f) else colors.onSurface.copy(.045f))
                                .then(if (active) Modifier.border(1.5.dp, colors.primary, shape) else Modifier)
                                .selectable(active, role = Role.RadioButton, onClick = { select(layout) }),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(Modifier.padding(horizontal = 4.dp, vertical = 10.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                CoverLayoutSample(layout)
                                Text(layout.title, fontSize = 14.sp, lineHeight = 18.sp, textAlign = TextAlign.Center,
                                    color = if (active) colors.primary else colors.onSurface,
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal)
                            }
                            if (active) {
                                MeloXSymbolIcon(MeloXSymbol.Check,
                                    Modifier.align(Alignment.TopEnd).padding(7.dp).size(18.dp)
                                        .background(colors.primary, CircleShape).padding(3.dp),
                                    color = colors.onPrimary, iconSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }
    }
    val hint = when (selected) {
        MeloXPlayerShell.Standard -> "方形封面下方显示当前歌词和可用译文。"
        MeloXPlayerShell.ImmersiveCover -> "封面铺满上方，向下渐变到歌曲信息。"
        MeloXPlayerShell.Vinyl -> "黑胶唱片支持随音乐转动，暂停时缓缓停下。"
        MeloXPlayerShell.AlbumCover -> "大封面搭配专辑配色，跟随应用切换深浅色。"
        else -> "当前使用${selected.title}布局，点按上方预览切换手机竖屏样式。"
    }
    Text(hint, color = colors.onSurfaceVariant, fontSize = 13.sp, lineHeight = 19.sp,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
}

/** Previews use drawn artwork and never open another playback session or request an image. */
@Composable
private fun CoverLayoutSample(layout: MeloXPlayerShell) {
    val immersive = layout == MeloXPlayerShell.ImmersiveCover
    val vinyl = layout == MeloXPlayerShell.Vinyl
    val album = layout == MeloXPlayerShell.AlbumCover
    val lightAlbum = album && !isMeloXDarkTheme()
    val sleeve = remember(layout) {
        MoonlitCover(when (layout) {
            MeloXPlayerShell.ImmersiveCover -> "D"
            MeloXPlayerShell.Vinyl -> "C"
            MeloXPlayerShell.AlbumCover -> "B"
            else -> "A"
        })
    }
    val base = when {
        immersive -> Color(0xff15555a)
        vinyl -> Color(0xff75433b)
        album -> if (lightAlbum) Color(0xffe3f3eb) else Color(0xff0c2726)
        else -> Color(0xff383562)
    }
    val ink = if (lightAlbum) Color(0xff183c35) else Color.White
    val bottom = when {
        album -> if (lightAlbum) Color(0xffa6dbd1) else Color(0xff154a47)
        immersive -> Color(0xff0f4148)
        else -> Color(0xff141426)
    }
    Box(Modifier.width(52.dp).aspectRatio(.55f).clip(RoundedCornerShape(8.dp))
        .background(Brush.verticalGradient(listOf(base, bottom)))) {
        when {
            immersive -> Box(Modifier.fillMaxWidth().fillMaxHeight(.56f)) {
                Image(sleeve, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                    .45f to Color.Transparent, 1f to base)))
            }
            vinyl -> RecordArtwork(null, Modifier.offset(8.dp, 15.dp).size(44.dp),
                playing = false, preview = true, style = RecordStyle.Vinyl, placeholder = sleeve)
            album -> {
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 3.dp),
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    repeat(2) { Spacer(Modifier.size(4.dp).background(ink.copy(.18f), CircleShape)) }
                }
                Image(sleeve, null, Modifier.offset(5.dp, 10.dp).size(42.dp).clip(RoundedCornerShape(3.dp)))
            }
            else -> Image(sleeve, null, Modifier.offset(7.dp, 14.dp).size(38.dp).clip(RoundedCornerShape(4.dp)))
        }
        Column(Modifier.align(if (immersive || album) Alignment.BottomStart else Alignment.TopStart)
            .padding(start = 6.dp, top = 5.dp, bottom = 34.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Spacer(Modifier.size(26.dp, 2.dp).background(ink))
            Spacer(Modifier.size(16.dp, 1.dp).background(ink.copy(.6f)))
        }
        if (layout == MeloXPlayerShell.Standard) {
            Spacer(Modifier.offset(6.dp, 56.dp).size(32.dp, 1.dp).background(Color.White.copy(.7f)))
        }
        // All styles share the progress, transport, volume and shortcut rows.
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(if (lightAlbum) .65f else .25f))))
            .padding(horizontal = 6.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(.32f))) {
                Spacer(Modifier.fillMaxWidth(.4f).fillMaxHeight().background(Color.White))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                for (size in listOf(5, 7, 5)) {
                    Spacer(Modifier.size(size.dp).background(Color.White.copy(.73f), CircleShape))
                }
            }
            Spacer(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(.46f)))
            Row(Modifier.fillMaxWidth(.84f), horizontalArrangement = Arrangement.SpaceBetween) {
                repeat(4) { Spacer(Modifier.size(4.dp).background(Color.White.copy(.50f), CircleShape)) }
            }
        }
    }
}

@Composable
internal fun ScenePreferences() {
    val context = LocalContext.current
    val app = context.applicationContext
    val scope = rememberCoroutineScope()
    val defaultDark = isMeloXDarkTheme()
    var scene by rememberSaveable { mutableStateOf(BackgroundScene.Home) }
    var dark by rememberSaveable { mutableStateOf(defaultDark) }
    // Bind a picker result to the slot that requested it, including across recreation.
    var pickingScene by rememberSaveable { mutableStateOf<BackgroundScene?>(null) }
    var pickingDark by rememberSaveable { mutableStateOf(false) }
    val slot = sceneSlot(scene, dark)
    val name = stringSetting(slot.key)
    var busy by remember { mutableStateOf(false) }
    fun save(slotAtSelection: SceneSlot, uri: Uri?) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                SceneGallery.replace(app, slotAtSelection, uri)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                Toast.makeText(app, "背景保存失败，请检查空间或选择 18 MB 以内的图片", Toast.LENGTH_LONG).show()
            } finally {
                busy = false
            }
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val destination = pickingScene?.let { SceneSlot(it, pickingDark) }
        pickingScene = null
        if (uri != null && destination != null) save(destination, uri)
    }
    Text("分场景背景", modifier = Modifier.padding(start = 8.dp, bottom = 8.dp),
        fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    SettingsGlassGroup {
        MeloXSettingsDropdown(title = "页面", selected = scene, grouped = true,
            items = BackgroundScene.entries.map { it to it.label }, onSelected = { scene = it })
        MeloXSettingsDropdown(title = "外观", selected = dark, grouped = true,
            items = listOf(false to "浅色", true to "深色"), onSelected = { dark = it })
        key(slot) {
            if (name.isNotEmpty()) {
                val whiteInk = dark || (scene == BackgroundScene.Player && MeloXSettingsRuntime.playerShell != MeloXPlayerShell.Classic)
                Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp).height(136.dp)
                    .clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center) {
                    SceneWallpaper(slot, name, preview = true)
                    Text(if (scene == BackgroundScene.Home) "音乐，正合此刻" else "Lunora",
                        fontSize = 22.sp, color = if (whiteInk) Color.White else Color.Black,
                        fontWeight = FontWeight.SemiBold)
                }
            }
            MeloXIosListRow(
                title = when {
                    busy -> "正在处理图片…"
                    name.isEmpty() -> "选择背景图片"
                    else -> "更换图片"
                },
                onClick = {
                    if (!busy && pickingScene == null) {
                    pickingScene = slot.scene
                    pickingDark = slot.dark
                    try {
                        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    } catch (_: android.content.ActivityNotFoundException) {
                        pickingScene = null
                        Toast.makeText(app, "设备没有可用的图片选择器", Toast.LENGTH_SHORT).show()
                    }
                }
                },
            )
            if (name.isNotEmpty()) {
                PreferenceFloatSlider(context, "图片不透明度", slot.opacity, 1f, 0f..1f, 19) { percent(it) }
                PreferenceFloatSlider(context, "遮罩强度", slot.mask, slot.defaultMask, 0f..1f, 19) { percent(it) }
                val low = LanyinMotionGlobal.tier == LanyinMotionTier.Low
                PreferenceFloatSlider(context, "背景模糊", slot.blur, slot.defaultBlur,
                    if (low) 0f..10f else 0f..32f, if (low) 9 else 15) { "${it.roundToInt()} dp" }
                if (android.os.Build.VERSION.SDK_INT >= 33 && !low) {
                    SceneSwitch("玻璃折射", slot.glass, booleanSetting(slot.glass, false))
                } else {
                    val hint = if (android.os.Build.VERSION.SDK_INT < 33) "背景实时折射需要 Android 13 或更高版本。"
                        else "当前性能档将背景模糊限制在 10 dp，暂停全屏折射。"
                    Text(hint, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
                }
                MeloXIosListRow(title = "恢复此场景默认背景", onClick = { save(slot, null) })
            }
        }
    }
    Text("每个页面的深浅色图片单独保存。未设置时沿用首页色彩或下方的播放器背景。", fontSize = 13.sp,
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun SceneSwitch(title: String, key: String, checked: Boolean) {
    val context = LocalContext.current
    MeloXIosListRow(
        title = title,
        trailing = {
            MeloXGlassToggle(checked = checked, onCheckedChange = {
                MeloXSettingsPreferences.setBoolean(context, key, it)
            })
        },
        showTopSeparator = true,
    )
}

private fun percent(value: Float) = "${(value * 100).roundToInt()}%"
