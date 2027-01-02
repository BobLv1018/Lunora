package com.lladlam.melox.lan

import java.io.Closeable
import java.io.EOFException
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ProtocolException
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.LockSupport
import kotlin.concurrent.thread

internal data class AudioRelayState(
    val enabled: Boolean = false,
    val address: String = "",
    val pending: String = "",
    val requestId: Long = 0,
    val peer: String = "",
    val streaming: Boolean = false,
    val error: String = "",
)

internal data class RelaySubnet(val address: Inet4Address, val prefix: Int) {
    init { require(prefix in 1..30) }

    private val mask = -1 shl (32 - prefix)
    private fun InetAddress.bits() = address.fold(0) { acc, byte -> (acc shl 8) or (byte.toInt() and 255) }
    private val base = address.bits() and mask
    private val last = base or mask.inv()
    val broadcast: InetAddress = InetAddress.getByAddress(ByteArray(4) { (last ushr (24 - it * 8)).toByte() })

    fun accepts(peer: InetAddress) = peer is Inet4Address && peer != address &&
        peer.isSiteLocalAddress && peer.bits() and mask == base && peer.bits() != base && peer.bits() != last
}

/** One explicit approval per TCP session. Discovery alone never attaches to the audio pipeline. */
internal class AudioRelayServer(
    private val subnet: RelaySubnet,
    osVersion: String,
    private val millis: () -> Long,
    private val interfaceAvailable: () -> Boolean,
    private val bindNetwork: (DatagramSocket) -> Unit,
    private val audioPort: Int = AudioRelayWire.PORT,
    private val publish: (AudioRelayState) -> Unit,
) : Closeable {
    private val hello = AudioRelayWire.hello(osVersion)
    private val idle = AudioRelayState(enabled = true, address = subnet.address.hostAddress.orEmpty())
    private val server = ServerSocket()
    @Volatile private var closed = false
    @Volatile private var session: Session? = null
    @Volatile private var approved: Session? = null
    @Volatile private var hasAudio = false
    @Volatile private var unsupported = false
    private var status = idle

    private fun update(next: AudioRelayState) {
        if (!closed && status != next) {
            status = next
            publish(next)
        }
    }

    fun serve() {
        server.use {
            if (closed) return
            server.reuseAddress = true
            server.soTimeout = 500
            server.bind(InetSocketAddress(subnet.address, AudioRelayWire.PORT), 1)
            publish(idle)
            DatagramSocket(null).use { udp ->
                bindNetwork(udp)
                udp.broadcast = true
                udp.bind(InetSocketAddress(subnet.address, 0))
                val bytes = AudioRelayWire.announcement(hello)
                val packet = DatagramPacket(bytes, bytes.size, subnet.broadcast, AudioRelayWire.DISCOVERY_PORT)
                var checkAt = 0L
                var advertiseAt = 0L
                while (!closed) {
                    val now = millis()
                    if (now >= checkAt) {
                        if (!interfaceAvailable()) throw IOException("Network changed")
                        checkAt = now + 1000
                    }
                    if (session == null && now >= advertiseAt) {
                        // Some routers or VPNs block broadcasts. Manual IPv4 entry still works.
                        try { udp.send(packet) } catch (_: IOException) {
                            synchronized(this) {
                                if (session == null) update(idle.copy(error = "自动发现不可用，请手动输入上方地址。"))
                            }
                        }
                        advertiseAt = now + 2000
                    }
                    session?.checkDeadline(now)
                    val client = try { server.accept() } catch (_: SocketTimeoutException) { continue }
                    if (subnet.accepts(client.inetAddress)) accept(client) else client.close()
                }
            }
        }
    }

    @Synchronized
    internal fun accept(client: Socket) {
        if (closed || session != null) {
            client.close()
            return
        }
        val pending = Session(client)
        session = pending
        thread(name = "Lunora-RelayControl", isDaemon = true) { pending.run() }
    }

    @Synchronized
    fun decide(request: AudioRelayState, allow: Boolean) {
        val current = session ?: return
        val peer = request.pending
        if (closed || current.socket.isClosed || peer.isBlank() || request != status || millis() >= current.deadline) return
        if (!allow) {
            current.close()
            update(idle)
            return
        }
        hasAudio = false
        unsupported = false
        approved = current
        update(idle.copy(peer = peer))
    }

    fun onPcm(bytes: ByteArray, rate: Int, channels: Int) {
        val target = approved ?: return
        if (rate !in 8000..384000) {
            unsupportedFormat()
            return
        }
        target.pcm.offer(bytes, rate, channels)
        target.lastAudio = millis()
        unsupported = false
        hasAudio = true
    }

    fun flush() { approved?.pcm?.flush() }
    fun unsupportedFormat() { unsupported = true }

    @Synchronized
    override fun close() {
        closed = true
        approved = null
        session?.close()
        runCatching { server.close() }
    }

    private inner class Session(val socket: Socket) : Closeable {
        val pcm = AudioRelayPcm()
        @Volatile var lastAudio = 0L
        @Volatile var deadline = millis() + 5000
        @Volatile var lastControl = millis()
        @Volatile var messages = false
        private val address = socket.inetAddress.hostAddress.orEmpty()
        private val outputLock = Any()
        @Volatile private var pump: Thread? = null
        @Volatile private var failure = ""

        fun checkDeadline(now: Long) = synchronized(this@AudioRelayServer) {
            if (session !== this || closed) return@synchronized
            if (!socket.isClosed && approved !== this && now >= deadline) {
                failure = "请求已超时，请在接收端重新选择 Lunora 并在 30 秒内允许。"
                close()
            } else if (!socket.isClosed && messages && now - lastControl > 12_000) {
                failure = "接收设备已离线，请重新连接。"
                close()
            }
            if (approved === this) {
                update(idle.copy(
                    peer = address,
                    streaming = hasAudio && !unsupported && now - lastAudio < 1000,
                    error = if (unsupported) "当前输出格式无法共享，请使用 16 位单声道或立体声 PCM 输出。" else "",
                ))
            }
        }

        private fun write(frame: ByteArray) = synchronized(outputLock) {
            AudioRelayWire.write(socket.getOutputStream(), frame)
        }

        fun run() {
            var error = ""
            try {
                socket.tcpNoDelay = true
                socket.keepAlive = true
                socket.soTimeout = 5000
                val input = socket.getInputStream().buffered()
                write(hello)
                val profile = AudioRelayWire.negotiate(AudioRelayWire.read(input))
                write(AudioRelayWire.features(profile))
                messages = profile.messages
                socket.soTimeout = if (messages) 12_000 else 0
                lastControl = millis()
                deadline = lastControl + 30_000
                synchronized(this@AudioRelayServer) {
                    if (closed || socket.isClosed) return
                    update(idle.copy(pending = address, requestId = requests.incrementAndGet()))
                }
                pump = thread(name = "Lunora-RelayAudio", isDaemon = true) {
                    try {
                        DatagramSocket(null).use { udp ->
                            bindNetwork(udp)
                            udp.bind(InetSocketAddress(subnet.address, 0))
                            pumpAudio(udp)
                        }
                    } catch (_: IOException) {
                        if (!socket.isClosed) failure = "音频发送失败，请检查局域网连接及接收端的 UDP 59100 端口。"
                    } catch (_: SecurityException) {
                        failure = "无法发送音频，请检查局域网权限。"
                    } finally { close() }
                }
                var window = millis()
                var controls = 0
                while (!closed && !socket.isClosed) {
                    val frame = AudioRelayWire.read(input)
                    lastControl = millis()
                    if (lastControl - window >= 1000) {
                        window = lastControl
                        controls = 0
                    }
                    if (++controls > 64) throw ProtocolException("Too many requests")
                    AudioRelayWire.control(frame)?.let { write(it) }
                }
            } catch (_: EOFException) {
                // Normal peer disconnect.
            } catch (_: ProtocolException) {
                error = "接收端协议不兼容，请使用 AudioRelay 0.26.1 的 Player 模式。"
            } catch (_: IOException) {
                if (!socket.isClosed) error = "连接已中断，请在接收端重新连接。"
            } finally {
                close()
                synchronized(this@AudioRelayServer) {
                    if (session === this) {
                        approved = null
                        session = null
                        update(idle.copy(error = failure.ifBlank { error }))
                    }
                }
            }
        }

        private fun pumpAudio(udp: DatagramSocket) {
            val payload = ByteArray(AudioRelayPcm.SIZE)
            val buffer = ByteArray(1200)
            val packet = DatagramPacket(buffer, buffer.size, socket.inetAddress, audioPort)
            var next = System.nanoTime()
            var pingAt = millis() + 2000
            var tick = 0L
            while (!closed && !socket.isClosed) {
                val wait = next - System.nanoTime()
                if (wait > 0L) {
                    LockSupport.parkNanos(wait)
                    continue
                }
                val now = millis()
                if (messages && now >= pingAt) {
                    write(AudioRelayWire.ping(now))
                    pingAt = now + 2000
                }
                val active = approved === this && hasAudio && now - lastAudio < 800
                if (active) pcm.render(payload)
                // No audio before approval. Empty StreamData keeps the peer alive on pause.
                packet.length = AudioRelayWire.audio(buffer, ++tick, now, payload, if (active) payload.size else 0)
                if (closed || socket.isClosed) break
                udp.send(packet)
                val period = if (active) AudioRelayPcm.PERIOD_NS else 100_000_000L
                next = if (wait < -period * 3) System.nanoTime() + period else next + period
            }
        }

        override fun close() {
            runCatching { socket.close() }
            pump?.let { LockSupport.unpark(it) }
        }
    }

    private companion object {
        val requests = AtomicLong()
    }
}
