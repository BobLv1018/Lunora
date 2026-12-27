package lab

import com.lladlam.melox.lan.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import java.io.DataInputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import java.util.UUID
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Empty::class)
class LanGroupTest {
    private fun prefs(): MeloXLanPreferences {
        val key = KeyPairGenerator.getInstance("EC").run {
            initialize(ECGenParameterSpec("secp256r1"))
            generateKeyPair()
        }
        return MeloXLanPreferences(RuntimeEnvironment.getApplication(), UUID.randomUUID().toString()) { key }
    }

    /** Real TCP and protocol participants, no player, media, microphone, speakers or discovery broadcasts. */
    private class Receiver(scope: CoroutineScope, val identity: MeloXLanPreferences) : MeloXLanHost {
        @Volatile var info: LanReception? = null
        private val port = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).apply { soTimeout = 4000 }
        private var socket: Socket? = null
        private val token = UUID.randomUUID().toString()
        val server = MeloXLanServer(this, identity, scope, onReception = { info = it }, discoverable = false)
        val device = MeloXLanDevice(identity.deviceId, "test", "android", address = "127.0.0.1", port = server.start())
        fun accept(): DataInputStream {
            val link = port.accept().apply { soTimeout = 4000 }
            socket = link
            return DataInputStream(link.getInputStream()).apply {
                assertEquals(token, String(ByteArray(readInt()).also { readFully(it) }))
            }
        }
        override fun snapshot() = MeloXLanPlayback()
        override fun queueSnapshot() = emptyList<MeloXLanTrack>()
        override fun currentTrack(): MeloXLanTrack? = null
        override fun control(command: String, positionMs: Long?, volume: Int?) = false
        override fun transfer(track: MeloXLanTrack, queue: List<MeloXLanTrack>, positionMs: Long) = false
        override fun startCast(format: MeloXLanCastFormat) = MeloXLanCastHandshake(port.localPort, format, token)
        override fun stopCast() { socket?.close() }
        override fun startTogether(queue: List<MeloXLanTrack>, index: Int, positionMs: Long, playing: Boolean,
            relay: MeloXLanRelay?, sameDevice: Boolean) = false
        override fun stopTogether() = Unit
        override fun applyTogetherState(positionMs: Long, playing: Boolean, index: Int) = Unit
        override suspend fun prepareTogetherRound(queue: List<MeloXLanTrack>?, index: Int, positionMs: Long,
            relay: MeloXLanRelay?, sameDevice: Boolean) = false
        override fun commitTogetherRound(startAtLocalMs: Long, positionMs: Long, playing: Boolean) = Unit
        override fun setTogetherBarrier(enabled: Boolean) = Unit
        fun close() { server.stop(); port.close(); socket?.close() }
    }

    private suspend fun until(predicate: () -> Boolean) = withTimeout(4000L) {
        while (!predicate()) delay(20)
    }

    @Test fun rememberOnlyByConsentAndRevokeEitherEnd() = runBlocking {
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val host = Receiver(scope, prefs())
        val phone = prefs()
        fun newClient() = MeloXLanClient(host.device, phone, scope)
        try {
            val once = newClient()
            assertEquals(MeloXLanConnectResult.PinRequired, once.connect())
            assertEquals(MeloXLanConnectResult.Connected, once.connect(host.identity.pin, false))
            once.close()
            assertNull(host.identity.peerKey(phone.deviceId))
            val pairing = newClient()
            assertEquals(MeloXLanConnectResult.Connected, pairing.connect(host.identity.pin))
            pairing.close()
            host.identity.regeneratePin()
            val remembered = newClient()
            assertEquals(MeloXLanConnectResult.Connected, remembered.connect())
            assertTrue(remembered.trusted)
            host.identity.removeTrusted(phone.deviceId)
            host.server.revoke(phone.deviceId)
            until { !remembered.isConnected }
            assertEquals(MeloXLanConnectResult.PinRequired, newClient().connect())
            phone.removeTrusted(host.identity.deviceId)
            assertNull(phone.peerKey(host.identity.deviceId))
        } finally { host.close(); scope.cancel() }
    }

    @Test fun dualStreamIndependentLevelsAndDetach() = runBlocking {
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val phone = prefs()
        val a = Receiver(scope, prefs())
        val b = Receiver(scope, prefs())
        val first = MeloXLanClient(a.device, phone, scope)
        val second = MeloXLanClient(b.device, phone, scope)
        val other = MeloXLanClient(a.device, prefs(), scope)
        try {
            assertEquals(MeloXLanConnectResult.Connected, first.connect(a.identity.pin))
            assertEquals(MeloXLanConnectResult.Connected, second.connect(b.identity.pin))
            assertEquals(MeloXLanConnectResult.Connected, other.connect(a.identity.pin, false))
            assertTrue(LanCastGroup.add(first, requireNotNull(first.startCast()), false, deferActivation = true))
            assertFalse(MeloXCastAudioTap.isActive())
            assertTrue(LanCastGroup.add(second, requireNotNull(second.startCast()), false, deferActivation = true))
            assertFalse(MeloXCastAudioTap.isActive())
            assertTrue(LanCastGroup.activate(LanCastGroup.revision, false))
            val left = a.accept()
            val right = b.accept()
            assertNull(other.startCast())
            assertFalse(other.stopCast())
            assertFalse(first.stopCast("stale"))
            assertEquals(2, LanCastGroup.members.size)
            assertTrue(MeloXCastAudioTap.muteLocalOutput)
            LanCastGroup.master.set(50)
            val output = requireNotNull(LanCastGroup.find(first))
            output.trim.set(50)
            val frame = byteArrayOf(0, 4, 0, -4)
            MeloXCastAudioTap.offer(frame)
            fun read(data: DataInputStream, expected: Int) {
                assertEquals(4, data.readInt())
                assertArrayEquals(byteArrayOf(0, expected.toByte(), 0, (-expected).toByte()), ByteArray(4).also { data.readFully(it) })
            }
            read(left, 1)
            read(right, 2)
            assertEquals(4, frame[1].toInt())
            LanCastGroup.localOutput(true)
            until { a.info?.together == true && a.info?.level == 25 && b.info?.level == 50 }
            assertFalse(MeloXCastAudioTap.muteLocalOutput)
            LanCastGroup.localOutput(false)
            assertTrue(LanCastGroup.remove(output))
            assertTrue(first.stopCast(output.handshake.token))
            assertNull(a.info)
            assertTrue(MeloXCastAudioTap.muteLocalOutput)
            MeloXCastAudioTap.offer(frame)
            read(right, 2)
            LanCastGroup.stopAll()
            until { b.info == null }
            assertFalse(MeloXCastAudioTap.muteLocalOutput)
            assertFalse(MeloXCastAudioTap.isActive())
        } finally {
            LanCastGroup.stopAll()
            LanCastGroup.master.set(100)
            first.close(); second.close(); other.close()
            a.close(); b.close(); scope.cancel()
        }
    }

    @Test fun detailsAndControlOnlyReachThePairedSender() = runBlocking {
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val host = Receiver(scope, prefs())
        val commands = java.util.concurrent.ConcurrentLinkedQueue<String>()
        val client = MeloXLanClient(host.device, prefs(), scope, onRequest = {
            commands.add(it.optString("command"))
            org.json.JSONObject().put("ok", true)
        })
        try {
            assertEquals(MeloXLanConnectResult.Connected, client.connect(host.identity.pin))
            assertNotNull(client.startCast())
            val info = MeloXLanPlayback(title = "测试曲目", artist = "测试歌手", album = "测试专辑",
                trackId = "private-id", artworkUrl = "file:///not-shared", durationMs = 60000L, positionMs = 13000L)
            val event = LanCastGroup.event(info, true, 72)
            assertFalse(event.toString().contains("private-id"))
            assertFalse(event.toString().contains("not-shared"))
            assertTrue(client.sendEvent(event))
            until { host.info?.track?.title == info.title }
            assertEquals(13000L, host.info?.track?.positionMs)
            host.server.sendCastControl("pause")
            until { commands.peek() == "pause" }
            client.close()
            until { host.info == null }
        } finally { host.close(); scope.cancel() }
    }

    @Test fun volumeLimitsAndSmoothMute() {
        val level = LanLevel()
        level.set(500)
        assertEquals(100, level.percent)
        val pcm = ByteArray(2048) { if (it % 2 == 0) 0 else 40 }
        val gain = LanPcmGain(2, 48000)
        assertSame(pcm, gain.apply(pcm, 100))
        val muted = gain.apply(pcm, 0)
        assertTrue(muted[1] > 0)
        assertEquals(muted[1], muted[3])
        assertEquals(0, muted.last().toInt())
        assertEquals(40, pcm.last().toInt())
    }
    @Test
    @Config(qualifiers = "zh-rCN-w360dp-h800dp-port-mdpi")
    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    fun groupPanelShowsAllSlidersAtPhoneWidth() = runBlocking {
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val phone = prefs()
        val rooms = listOf(Receiver(scope, prefs()), Receiver(scope, prefs()))
        val clients = rooms.mapIndexed { index, room ->
            MeloXLanClient(room.device.copy(name = listOf("书房平板", "客厅电视 · 远处的扬声器")[index]), phone, scope)
        }
        try {
            clients.forEachIndexed { index, client ->
                assertEquals(MeloXLanConnectResult.Connected, client.connect(rooms[index].identity.pin, false))
                assertTrue(LanCastGroup.add(client, requireNotNull(client.startCast()), true))
                MeloXLanSession.connections.add(client)
                MeloXLanSession.selected.add(client.device.deviceId)
            }
            LanCastGroup.master.set(67)
            LanCastGroup.members.last().trim.set(80)
            val checks = Checks()
            checks.render("lanGroup", after = { activity ->
                checks.waitUntil(activity) { nodes ->
                    nodes.count { it.config.contains(androidx.compose.ui.semantics.SemanticsProperties.ProgressBarRangeInfo) } == 3
                }
            }) {
                androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.fillMaxSize()
                    .background(androidx.compose.ui.graphics.Color(0xFF293949)).padding(16.dp)) {
                    com.lladlam.melox.ui.player.LanGroupControls { _, _ -> }
                }
            }
            assertEquals(MeloXLanOutputMode.Together, MeloXLanSession.mode)
        } finally {
            MeloXLanSession.connections.clear()
            MeloXLanSession.selected.clear()
            LanCastGroup.stopAll(false)
            LanCastGroup.master.set(100)
            clients.forEach { it.close() }
            rooms.forEach { it.close() }
            scope.cancel()
        }
    }
    @Test fun selectingAnotherRoomDoesNotInterruptTheFirstAndStopIsScoped() = runBlocking {
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val first = Receiver(scope, prefs())
        val second = Receiver(scope, prefs())
        val app = RuntimeEnvironment.getApplication()
        val session = MeloXLanSession
        val test = async(Dispatchers.Main.immediate) {
            assertEquals(MeloXLanConnectResult.Connected, session.connect(app, first.device, first.identity.pin, false))
            assertTrue(session.stream(false))
            val prior = LanCastGroup.members.single()
            assertEquals(MeloXLanConnectResult.Connected, session.connect(app, second.device, second.identity.pin, false))
            assertSame(prior, LanCastGroup.members.single())
            assertTrue(session.stream(true))
            assertEquals(2, LanCastGroup.members.size)
            assertSame(prior, LanCastGroup.members.first())
            assertFalse(MeloXCastAudioTap.muteLocalOutput)
            session.toggle(first.device.deviceId)
            assertEquals(2, LanCastGroup.members.size)
            assertTrue(session.stream(false))
            assertTrue(MeloXCastAudioTap.muteLocalOutput)
            assertEquals(second.device.deviceId, session.device?.deviceId)
            assertNull(first.info)
            assertTrue(second.server.stopCastSession())
        }
        try {
            val main = org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
            withTimeout(20_000L) {
                while (!test.isCompleted) {
                    main.idle()
                    delay(10)
                }
                test.await()
            }
            until { !LanCastGroup.active }
            assertFalse(MeloXCastAudioTap.muteLocalOutput)
        } finally {
            session.disconnect()
            first.close()
            second.close()
            scope.cancel()
        }
    }
}
