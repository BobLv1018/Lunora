package com.lladlam.melox.ui.account

import android.content.Context
import android.os.SystemClock
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.lladlam.melox.core.account.NeteaseSessionStore
import com.lladlam.melox.core.music.model.MusicSource
import com.lladlam.melox.core.music.provider.*
import com.lladlam.melox.core.network.NeteaseSearchClient
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private data class BadgeEntry(val scope: String, val at: Long, val label: String?)
private val entries = java.util.concurrent.ConcurrentHashMap<MusicSource, BadgeEntry>()
private val locks = MusicSource.entries.associateWith { Mutex() }

private suspend fun loadBadge(app: Context, source: MusicSource, epoch: Long): String? =
    locks.getValue(source).withLock {
        if (!ProviderAccountManager(app).state(source).loggedIn) {
            entries.remove(source)
            return@withLock null
        }
        val scope = MeloXMusicProviders.catalogScope(app, source) + "/" + epoch
        val saved = entries[source]?.takeIf { it.scope == scope }
        if (saved != null && SystemClock.elapsedRealtime() - saved.at < 120_000L) return@withLock saved.label
        val label = if (source == MusicSource.Netease) {
            val data = NeteaseSearchClient().accountProfile(NeteaseSessionStore.readCookie(app))
            if (data.vipType > 0) "网易云 VIP" else null
        } else {
            val provider = MeloXMusicProviders.create(app).require(source) as? UserLibraryCapability
            provider?.accountSummary()?.membership
        }
        if (ProviderAccountChanges.current(source) != epoch ||
            MeloXMusicProviders.catalogScope(app, source) + "/" + epoch != scope) return@withLock null
        entries[source] = BadgeEntry(scope, SystemClock.elapsedRealtime(), label)
        label
    }

@Composable
internal fun serviceMembership(source: MusicSource, revision: Int): String? {
    when (source) {
        MusicSource.Netease, MusicSource.QQMusic, MusicSource.KugouLite,
        MusicSource.Kugou, MusicSource.Bilibili, MusicSource.Spotify -> Unit
        else -> return null
    }
    val app = LocalContext.current.applicationContext
    val epochs by ProviderAccountChanges.epochs.collectAsState()
    val epoch = epochs[source] ?: ProviderAccountChanges.current(source)
    return key(source, revision, epoch) {
        produceState<String?>(null) {
            value = try {
                withTimeoutOrNull(8500L) { withContext(Dispatchers.IO) { loadBadge(app, source, epoch) } }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { null }
        }.value
    }
}
