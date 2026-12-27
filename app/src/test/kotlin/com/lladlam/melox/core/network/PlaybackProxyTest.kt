package com.lladlam.melox.core.network

import java.io.IOException
import java.net.Proxy
import java.net.ServerSocket
import java.net.InetAddress
import java.net.URI
import java.net.SocketAddress
import java.net.ProxySelector
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.*
import org.junit.Test

class PlaybackProxyTest {
    private val config = PlaybackProxy("127.0.0.1", 7890, listOf("localhost", "*.lan"), null)

    @Test fun staticProxyAndExclusions() {
        assertEquals(Proxy.Type.HTTP, config.route("music.example")?.type())
        assertEquals(Proxy.NO_PROXY, config.route("LOCALHOST"))
        assertEquals(Proxy.NO_PROXY, config.route("speaker.Lan"))
        assertNotEquals(Proxy.NO_PROXY, config.route("speaker.lan.example"))
        assertNull(config.copy(port = -1).route("example.org"))
    }

    @Test fun platformHandlesPacAndChangesWithoutRestart() {
        var snapshot: PlaybackProxy? = config
        val platform = object : ProxySelector() {
            override fun select(uri: URI) = listOf(Proxy.NO_PROXY)
            override fun connectFailed(uri: URI, sa: SocketAddress, ioe: IOException) = Unit
        }
        val selector = PlaybackProxySelector({ snapshot }, { platform })
        val url = URI("https://stream.invalid/")
        assertEquals(Proxy.Type.HTTP, selector.select(url).single().type())
        snapshot = config.copy(pac = "https://proxy.invalid/proxy.pac")
        assertEquals(Proxy.NO_PROXY, selector.select(url).single())
        snapshot = null
        assertEquals(Proxy.NO_PROXY, selector.select(url).single())
    }

    @Test fun restrictedMediaUsesProxyTunnelForHttps() {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { proxy ->
            proxy.soTimeout = 4000
            val line = FutureTask {
                proxy.accept().use { socket ->
                    socket.soTimeout = 3000
                    val first = socket.getInputStream().bufferedReader().readLine()
                    socket.getOutputStream().write("HTTP/1.1 502 Bad Gateway\r\nContent-Length: 0\r\n\r\n".toByteArray())
                    first
                }
            }
            Thread(line).start()
            val base = OkHttpClient.Builder().callTimeout(4, TimeUnit.SECONDS)
                .proxySelector(PlaybackProxySelector({ config.copy(port = proxy.localPort) })).build()
            val client = RestrictedHttpClient.create(base)
            val request = Request.Builder().url("https://stream.invalid/sample").build()
            assertThrows(IOException::class.java) { client.newCall(request).execute().close() }
            assertEquals("CONNECT stream.invalid:443 HTTP/1.1", line.get(5, TimeUnit.SECONDS))
        }
    }
}
