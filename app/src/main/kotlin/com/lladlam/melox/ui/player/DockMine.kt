package com.lladlam.melox.ui.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lladlam.melox.core.account.NeteaseAccountProfile
import com.lladlam.melox.core.music.model.MusicSource
import com.lladlam.melox.ui.tabLabel
import com.lladlam.melox.ui.LocalHeartTab
import com.lladlam.melox.core.provider.qqmusic.QQMusicSessionStore
import com.lladlam.melox.ui.AppTab
import com.lladlam.melox.ui.account.MeloXAccountActivity
import com.lladlam.melox.ui.discovery.LocalWelcomeAvatar
import com.lladlam.melox.ui.discovery.WelcomeAvatar
import com.lladlam.melox.ui.discovery.WelcomeProfile
import com.lladlam.melox.ui.glass.MeloXSymbol
import com.lladlam.melox.ui.glass.MeloXSymbolIcon
import com.lladlam.melox.ui.meloXMorphOrigin
import com.lladlam.melox.ui.provider.MeloXProviderServicesActivity
import com.lladlam.melox.ui.provider.MusicServiceIcon
import com.lladlam.melox.ui.settings.MeloXSettingsRuntime

internal const val DOCK_ACCOUNT_ORIGIN = "dock_account"

// Reuse the launcher's account-scoped data. Opening Mine never starts a profile request.
@Composable
internal fun DockMineContent(
    ink: Color, netease: NeteaseAccountProfile?, selected: AppTab, pages: List<AppTab>,
    onOpenNetease: (Long) -> Unit, onOpenQQ: (String) -> Unit, onSelect: (AppTab) -> Unit,
) {
    val context = LocalContext.current
    val welcome = LocalWelcomeAvatar.current
    val source = welcome?.source ?: MusicSource.Netease.takeIf { netease != null }
    val account = netease?.takeIf { source == MusicSource.Netease }
    val profile = account?.let { WelcomeProfile(it.nickname, it.avatarUrl) } ?: welcome?.profile
    val loading = welcome != null && profile == null && source == null
    val name = profile?.name?.takeIf { source != null && it.isNotBlank() }
        ?: source?.displayName ?: if (loading) "正在读取账户" else "默认用户"
    val shape = RoundedCornerShape(16.dp)
    val wash = ink.copy(alpha = .065f)
    val duration = if (MeloXSettingsRuntime.reduceMotion) 0 else 210
    var expanded by remember(pages) { mutableStateOf(false) }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 14.dp)) {
        Row(Modifier.fillMaxWidth()
            .meloXMorphOrigin(key = DOCK_ACCOUNT_ORIGIN, sourceCornerRadius = 16.dp, pressScale = .985f)
            .clip(shape).background(wash)
            .clickable(role = Role.Button, onClickLabel = if (source == null) "登录音乐账号" else "查看账户") {
                when {
                    account != null -> onOpenNetease(account.userId)
                    source == MusicSource.QQMusic -> {
                        val qq = QQMusicSessionStore.read(context)
                        if (qq.isLoggedIn) onOpenQQ(qq.uin) else MeloXProviderServicesActivity.launch(context)
                    }
                    else -> MeloXProviderServicesActivity.launch(context)
                }
            }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(56.dp)) { WelcomeAvatar(profile, large = false) }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val membership = if (account != null) {
                    if (account.vipType > 0) "网易云 VIP" else null
                } else profile?.membership
                membership?.let { com.lladlam.melox.ui.account.MembershipBadge(it) }
                Text(name, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = ink,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (source != null) MusicServiceIcon(source, Modifier.size(16.dp))
                    Text(when {
                        source != null -> if (name == source.displayName) "已登录" else source.displayName + " · 已登录"
                        loading -> "音乐服务"
                        else -> "登录音乐账号"
                    }, color = ink.copy(alpha = .72f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                account?.signature?.takeIf { it.isNotBlank() && !it.equals("null", true) }?.let {
                    Text(it, color = ink.copy(alpha = .62f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            MeloXSymbolIcon(MeloXSymbol.ChevronRight, Modifier.size(20.dp), ink.copy(alpha = .56f), iconSize = 15.sp)
        }
        if (pages.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            val angle by animateFloatAsState(if (expanded) 90f else 0f, tween(duration), label = "mine chevron")
            Column(Modifier.fillMaxWidth().clip(shape).background(wash)) {
                Row(Modifier.fillMaxWidth().height(50.dp)
                    .semantics { stateDescription = if (expanded) "已展开" else "已收起" }
                    .clickable(role = Role.Button) { expanded = !expanded }
                    .padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    MeloXSymbolIcon(MeloXSymbol.Ellipsis, Modifier.size(22.dp), ink, iconSize = 20.sp)
                    Text("更多", Modifier.weight(1f).padding(start = 10.dp), color = ink,
                        fontWeight = FontWeight.Medium, fontSize = 16.sp)
                    Text(pages.size.toString(), color = ink.copy(alpha = .58f), fontSize = 13.sp)
                    Spacer(Modifier.width(6.dp))
                    MeloXSymbolIcon(MeloXSymbol.ChevronRight, Modifier.size(20.dp).graphicsLayer { rotationZ = angle },
                        ink.copy(alpha = .56f), iconSize = 15.sp)
                }
                AnimatedVisibility(expanded,
                    enter = fadeIn(tween(duration)) + expandVertically(tween(duration), expandFrom = Alignment.Top),
                    exit = fadeOut(tween(duration)) + shrinkVertically(tween(duration), shrinkTowards = Alignment.Top)) {
                    Column(Modifier.padding(horizontal = 4.dp, vertical = 6.dp)) {
                        pages.chunked(3).forEach { row ->
                            Row(Modifier.fillMaxWidth()) {
                                row.forEach { tab ->
                                    DockTab(tab.tabLabel(), if (LocalHeartTab.current && tab == AppTab.Swipe) MeloXSymbol.HeartPulse else tab.dockSymbol(), selected == tab, ink,
                                        Modifier.weight(1f).height(64.dp)) { onSelect(tab) }
                                }
                                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
            }
        }
    }
}
