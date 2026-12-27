package com.lladlam.melox.ui.account

import android.content.Context
import android.os.SystemClock
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.lladlam.melox.core.account.*
import com.lladlam.melox.core.music.model.MusicSource
import com.lladlam.melox.core.music.provider.*
import com.lladlam.melox.core.network.MeloXHttpClient
import com.lladlam.melox.core.network.NeteaseSearchClient
import com.lladlam.melox.core.provider.qqmusic.QQMusicApiClient
import com.lladlam.melox.core.provider.qqmusic.QQMusicSessionStore
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private data class BadgeEntry(
    val scope: String, val epoch: Long, val checkedAt: Long, val status: AccountMembership?,
    val label: String?, val retryAt: Long,
)

private class BadgeSlot {
    val mutex = Mutex()
    val state = MutableStateFlow<BadgeEntry?>(null)
}

private val slots = MusicSource.entries.associateWith { BadgeSlot() }

private suspend fun <T> attempt(block: suspend () -> T): T? = try {
    block()
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    null
}

// Catalogue/profile responses may omit paid status entirely. Query only the current
// signed-in account and never use this display data to grant streaming access.
private suspend fun fetchBadge(app: Context, source: MusicSource): Pair<AccountMembership?, String?> {
    val http = MeloXHttpClient.shared.newBuilder().callTimeout(4, TimeUnit.SECONDS).build()
    return when (source) {
        MusicSource.Netease -> {
            val cookie = NeteaseSessionStore.readCookie(app)
            val owner = NeteaseSessionStore.historyOwner(app)?.first
            val api = NeteaseSearchClient(http)
            val state = attempt { api.vipStatus(cookie, owner) } ?: attempt {
                val profile = api.accountProfile(cookie)
                if ((owner?.toLongOrNull() ?: profile.userId) != profile.userId) null
                else profile.membershipLabel?.let { AccountMembership(true, superVip = it.endsWith("SVIP")) }
            }
            state to "网易云 VIP"
        }
        MusicSource.QQMusic -> {
            val session = QQMusicSessionStore.read(app)
            val api = QQMusicApiClient({ session }, http)
            val state = attempt { api.vipStatus(session) } ?: attempt {
                val profile = api.accountProfile(session)
                if (profile.vip) AccountMembership(true, superVip = profile.superVip) else null
            }
            state to "QQ 音乐 VIP"
        }
        MusicSource.KugouLite -> {
            val provider = MeloXMusicProviders.create(app).require(source) as com.lladlam.melox.core.provider.kugou.KugouLiteProvider
            val vip = provider.vipStatus()
            val expiry = vip.expiresAtEpochSeconds.takeIf { it in 1..9_999_999_999L }?.times(1000L)
            AccountMembership(vip.isVip || vip.superVip, expiry, vip.superVip) to if (vip.superVip) "SVIP" else "VIP"
        }
        MusicSource.Bilibili -> {
            val session = com.lladlam.melox.core.provider.bilibili.BilibiliSessionStore.read(app)
            val provider = com.lladlam.melox.core.provider.bilibili.BilibiliProvider({ session }, http,
                apiCache = com.lladlam.melox.core.provider.bilibili.BilibiliApiCache.shared(app),
                sessionRevisionProvider = { com.lladlam.melox.core.provider.bilibili.BilibiliSessionStore.revision(app) })
            provider.membership() to "大会员"
        }
        else -> {
            val provider = MeloXMusicProviders.create(app).require(source) as? UserLibraryCapability
            val account = provider?.accountSummary() ?: return null to null
            val active = ProviderAccountManager(app).state(source).accountId
            if (!active.isNullOrBlank() && active != account.id) return null to null
            AccountMembership(account.membership != null) to account.membership
        }
    }
}

private suspend fun BadgeSlot.refresh(app: Context, source: MusicSource, epoch: Long) = mutex.withLock {
    if (ProviderAccountChanges.current(source) != epoch) return@withLock
    if (!ProviderAccountManager(app).state(source).loggedIn) {
        state.value = null
        return@withLock
    }
    val scope = MeloXMusicProviders.catalogScope(app, source)
    val previous = state.value?.takeIf { it.scope == scope && it.epoch == epoch }
    if (previous == null) state.value = null
    if (previous != null && SystemClock.elapsedRealtime() < previous.retryAt) return@withLock
    val result = withTimeoutOrNull(8500L) { attempt { fetchBadge(app, source) } }
    currentCoroutineContext().ensureActive()
    if (ProviderAccountChanges.current(source) != epoch ||
        MeloXMusicProviders.catalogScope(app, source) != scope) return@withLock
    val now = SystemClock.elapsedRealtime()
    val status = result?.first
    // Keep the last confirmed status only for a bounded outage on this exact session.
    state.value = when {
        status != null -> BadgeEntry(scope, epoch, now, status, result.second, now + 120_000L)
        previous != null && now - previous.checkedAt < 600_000L -> previous.copy(retryAt = now + 30_000L)
        else -> BadgeEntry(scope, epoch, now, null, null, now + 30_000L)
    }
}

@Composable
internal fun serviceMembership(source: MusicSource, revision: Int = 0, fallback: String? = null): String? {
    when (source) {
        MusicSource.Netease, MusicSource.QQMusic, MusicSource.KugouLite,
        MusicSource.Kugou, MusicSource.Bilibili, MusicSource.Spotify, MusicSource.Qishui -> Unit
        else -> return null
    }
    val app = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val epochs by ProviderAccountChanges.epochs.collectAsState()
    val epoch = epochs[source] ?: 0L
    val slot = slots.getValue(source)
    val latest by key(source) { slot.state.collectAsState() }
    var wallTime by remember(source, epoch) { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(source, revision, epoch, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (isActive) {
                wallTime = System.currentTimeMillis()
                withContext(Dispatchers.IO) { attempt { slot.refresh(app, source, epoch) } }
                wallTime = System.currentTimeMillis()
                val entry = slot.state.value?.takeIf { it.epoch == epoch }
                if (entry == null) {
                    // A credential refresh can invalidate a response without changing the account.
                    if (withContext(Dispatchers.IO) { attempt { ProviderAccountManager(app).state(source).loggedIn } } != true) break
                    delay(5_000L)
                    continue
                }
                val due = entry.retryAt - SystemClock.elapsedRealtime()
                val expiry = listOfNotNull(entry.status?.expiresAt, entry.status?.superUntil)
                    .filter { it > wallTime }.minOrNull()?.minus(wallTime)
                delay(minOf(due, expiry ?: due).coerceAtLeast(1000L))
            }
        }
    }
    val entry = latest?.takeIf { it.epoch == epoch }
    val status = entry?.status ?: return fallback?.takeIf {
        remember(source, epoch) { ProviderAccountManager(app).state(source).loggedIn }
    }
    if (!status.visibleAt(wallTime)) return null
    if (status.superVip && (status.superUntil == null || status.superUntil > wallTime)) {
        return when (source) {
            MusicSource.Bilibili -> "超级大会员"
            MusicSource.QQMusic -> "QQ 音乐 SVIP"
            MusicSource.Netease -> "网易云 SVIP"
            else -> entry.label
        }
    }
    return entry.label
}
