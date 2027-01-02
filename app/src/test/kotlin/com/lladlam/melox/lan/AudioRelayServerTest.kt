package com.lladlam.melox.lan

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioRelayServerTest {
    private fun ip(address: String) = InetAddress.getByName(address) as Inet4Address

    @Test fun onlyPeersOnTheLocalSubnetAreEligible() {
        val net = RelaySubnet(ip("192.168.2.134"), 25)
        assertEquals("192.168.2.255", net.broadcast.hostAddress)
        assertTrue(net.accepts(ip("192.168.2.129")))
        for (address in listOf("192.168.2.134", "192.168.2.255", "192.168.2.128", "192.168.2.17", "127.0.0.1")) {
            assertFalse(net.accepts(ip(address)))
        }
    }

    @Test fun localPlayerHandshakeApprovalPcmStopAndReconnect() {
        // Local sockets only. Nothing is advertised or sent to a LAN device.
        val loop = ip("127.0.0.1")
        val events = LinkedBlockingQueue<AudioRelayState>()
        val peer = loop.hostAddress!!
        fun nextState() = events.poll(3, TimeUnit.SECONDS) ?: error("Timed out waiting for state")
        DatagramSocket(0, loop).use { receiver ->
            receiver.soTimeout = 2500
            fun packet(): ByteArray {
                val p = DatagramPacket(ByteArray(1500), 1500)
                receiver.receive(p)
                return p.data.copyOf(p.length)
            }
            val time = { System.nanoTime() / 1_000_000L }
            AudioRelayServer(RelaySubnet(loop, 8), "15", time, { true }, {}, receiver.localPort) {
                events.offer(it)
            }.use { server ->
                ServerSocket(0, 1, loop).use { listener ->
                    fun connect(): Socket {
                        val client = Socket(loop, listener.localPort)
                        client.soTimeout = 3000
                        server.accept(listener.accept())
                        assertArrayEquals(AudioRelayWire.hello("15"), AudioRelayWire.read(client.getInputStream()))
                        client.getOutputStream().write(byteArrayOf(10, 74, 8, 18, 2, 8, 1, 34, 2, 8, 1))
                        assertArrayEquals(byteArrayOf(18, 2, 8, 1, 26, 0, 34, 2, 8, 1),
                            AudioRelayWire.read(client.getInputStream()))
                        return client
                    }
                    lateinit var previous: AudioRelayState
                    connect().use { client ->
                        previous = nextState()
                        assertEquals(peer, previous.pending)
                        server.decide(previous.copy(pending = "192.168.2.129"), true)
                        server.onPcm(ByteArray(3840) { 7 }, 48000, 2)
                        val empty = packet()
                        assertTrue(empty.size < 32)
                        assertEquals(0, empty.last().toInt())
                        server.decide(previous, true)
                        assertEquals(peer, nextState().peer)
                        val data = ByteArray(3840) { (1 + it % 90).toByte() }
                        server.onPcm(data, 48000, 2)
                        val frame = generateSequence { packet() }.take(8).first { it.size > 960 }
                        assertArrayEquals(data.copyOf(960), frame.copyOfRange(frame.size - 963, frame.size - 3))
                        AudioRelayWire.write(client.getOutputStream(), AudioRelayWire.ping(42))
                        assertArrayEquals(byteArrayOf(178.toByte(), 1, 2, 8, 42), AudioRelayWire.read(client.getInputStream()))
                        AudioRelayWire.write(client.getOutputStream(), byteArrayOf(98, 0))
                        assertEquals("", nextState().peer)
                    }
                    connect().use { client ->
                        val second = nextState()
                        assertEquals(peer, second.pending)
                        server.decide(previous, true)
                        server.decide(second, false)
                        assertEquals("", nextState().pending)
                        assertEquals(-1, client.getInputStream().read())
                    }
                }
            }
        }
    }
}
