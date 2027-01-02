package com.lladlam.melox.lan

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.os.SystemClock
import java.net.BindException
import java.net.Inet4Address
import kotlin.concurrent.thread
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal object AudioRelayHost {
    private val mutable = MutableStateFlow(AudioRelayState())
    val state = mutable.asStateFlow()
    @Volatile private var server: AudioRelayServer? = null
    private var generation = 0L

    private data class Link(val network: Network, val subnet: RelaySubnet)

    // Never expose a wildcard listener on cellular/VPN. A changed network invalidates approval,
    // even when the next router hands out the same private address.
    @Suppress("DEPRECATION")
    private fun findLink(manager: ConnectivityManager, existing: Network? = null): Link? {
        val networks = if (existing != null) listOf(existing)
            else (listOfNotNull(manager.activeNetwork) + manager.allNetworks).distinct()
        for (net in networks) {
            val caps = manager.getNetworkCapabilities(net) ?: continue
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue
            if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
                !caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) continue
            for (local in manager.getLinkProperties(net)?.linkAddresses.orEmpty()) {
                val ip = local.address as? Inet4Address ?: continue
                if (ip.isSiteLocalAddress && local.prefixLength in 1..30) {
                    return Link(net, RelaySubnet(ip, local.prefixLength))
                }
            }
        }
        return null
    }

    @Synchronized
    fun start(context: Context) {
        if (mutable.value.enabled) return
        val app = context.applicationContext
        if (!MeloXLanPermissions.has(app)) {
            mutable.value = AudioRelayState(error = "请先允许访问局域网。")
            return
        }
        val token = ++generation
        mutable.value = AudioRelayState(enabled = true)
        thread(name = "Lunora-AudioRelay", isDaemon = true) {
            var error = ""
            var local: AudioRelayServer? = null
            try {
                val manager = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
                val link = findLink(manager)
                if (link == null) {
                    error = "请连接 Wi-Fi 或有线局域网后重试。"
                    return@thread
                }
                val candidate = AudioRelayServer(
                    link.subnet, Build.VERSION.RELEASE, SystemClock::elapsedRealtime,
                    { MeloXLanPermissions.has(app) && findLink(manager, link.network) == link },
                    { link.network.bindSocket(it) },
                ) { next -> publish(token, next) }
                local = candidate
                synchronized(this) {
                    if (token != generation) return@thread
                    server = candidate
                }
                candidate.serve()
            } catch (_: BindException) {
                error = "共享端口被占用，请先关闭本机的其他 AudioRelay 服务。"
            } catch (_: SecurityException) {
                error = "请允许访问局域网后重新开启共享。"
            } catch (_: Exception) {
                error = "局域网已变化或连接不可用，请重新开启共享。"
            } finally {
                local?.close()
                synchronized(this) {
                    if (token == generation) {
                        server = null
                        publish(token, AudioRelayState(error = error))
                    }
                }
            }
        }
    }

    @Synchronized
    private fun publish(token: Long, next: AudioRelayState) {
        if (generation != token) return
        mutable.value = next
        MeloXCastAudioTap.setAudioRelayActive(next.peer.isNotEmpty())
    }

    fun stop() {
        val old = synchronized(this) {
            val previous = server
            server = null
            publish(++generation, AudioRelayState())
            previous
        }
        // No lock inversion with publish() from the network thread.
        old?.close()
    }

    fun approve(request: AudioRelayState) { server?.decide(request, true) }
    fun reject(request: AudioRelayState) { server?.decide(request, false) }
    fun onPcm(bytes: ByteArray, sampleRate: Int, channels: Int) { server?.onPcm(bytes, sampleRate, channels) }
    fun onFlush() { server?.flush() }
    fun onUnsupportedFormat() { server?.unsupportedFormat() }
}
