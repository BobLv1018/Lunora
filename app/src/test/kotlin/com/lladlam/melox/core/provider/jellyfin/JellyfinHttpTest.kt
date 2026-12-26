package com.lladlam.melox.core.provider.jellyfin

import com.lladlam.melox.core.music.model.MusicAlbumSummary
import com.lladlam.melox.core.music.model.MusicPlaylistSummary
import com.lladlam.melox.core.music.model.MusicResourceId
import com.lladlam.melox.core.music.model.MusicSource
import com.lladlam.melox.core.music.model.MusicTrack
import com.lladlam.melox.core.music.provider.loadAllAlbumTracks
import com.lladlam.melox.core.music.provider.loadAllPlaylistTracks
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.Collections
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test

class JellyfinHttpTest {
    @Test
    fun keystoreGeneratedIvKeepsTheExistingSessionLayout() {
        val key = javax.crypto.KeyGenerator.getInstance("AES").apply { init(128) }.generateKey()
        val data = """{"serverUrl":"https://library.test","userName":"本地用户"}""".toByteArray()
        val first = sealJellyfinSession(data, key)
        val second = sealJellyfinSession(data, key)
        assertEquals(data.size + 12 + 16, first.size)
        assertFalse(first.copyOf(12).contentEquals(second.copyOf(12)))
        assertArrayEquals(data, openJellyfinSession(second, key))
        val legacy = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
        legacy.init(javax.crypto.Cipher.DECRYPT_MODE, key,
            javax.crypto.spec.GCMParameterSpec(128, first.copyOfRange(0, 12)))
        assertArrayEquals(data, legacy.doFinal(first.copyOfRange(12, first.size)))
        assertTrue(runCatching { openJellyfinSession(second.copyOf(8), key) }.isFailure)
    }

    @Test
    fun catalogArtworkNeverSerializesTheSessionOrChangesUsersMidPage() = runBlocking {
        val session = JellyfinSession("https://music.test/server", "secret-fixture", "a")
        var current = session
        var calls = 0
        var replace = false
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            if (replace) current = session.copy(userId = "b")
            val items = (0..99).joinToString(",") { """{"Id":"id-$it","Name":"Song $it"}""" }
            okhttp3.Response.Builder().request(chain.request()).protocol(okhttp3.Protocol.HTTP_1_1)
                .code(200).message("OK").body("""{"Items":[$items]}""".toResponseBody()).build()
        }.build()
        val provider = JellyfinProvider({ calls++; current }, client)
        val rows = provider.searchSongs("test", 1, 100).items
        assertEquals(100, rows.size)
        assertTrue("Reading sessions per row $calls", calls < 5)
        assertFalse(session.toString().contains(session.accessToken))
        assertTrue(rows.all { row ->
            val art = row.artworkUrl ?: return@all false
            art.startsWith("lunora-jellyfin://") && !art.contains("api_key") && !art.contains(session.accessToken)
        })
        assertNotEquals(session.artwork("id-0"), session.copy(userId = "b").artwork("id-0"))
        assertNull(session.artwork("not/a/resource"))
        replace = true
        assertTrue(runCatching { provider.searchSongs("test", 1, 100) }.exceptionOrNull() is IllegalStateException)
    }

    @Test
    fun loginAndAccountCallsDoNotFollowRedirectsOrCacheCredentials() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val attempts = java.util.concurrent.atomic.AtomicInteger(0)
        server.createContext("/") { exchange ->
            exchange.requestBody.readBytes()
            if (exchange.requestURI.path == "/login-again") {
                attempts.incrementAndGet()
                exchange.sendResponseHeaders(401, -1)
            } else {
                exchange.responseHeaders.add("Location", "/login-again")
                exchange.sendResponseHeaders(307, -1)
            }
            exchange.close()
        }
        server.start()
        try {
            val base = "http://127.0.0.1:${server.address.port}"
            val client = JellyfinApiClient(OkHttpClient(), trustUserServer = true)
            assertTrue(runCatching { client.authenticate(base, "a", "test") }.isFailure)
            assertTrue(runCatching { client.get(JellyfinSession(base, "t", "a", trustUserServer = true), "/items") }.isFailure)
            assertEquals(0, attempts.get())
        } finally {
            server.stop(0)
        }
    }

    /** Local ephemeral key, loopback only. No reachable server or trust-store changes required. */
    @Test
    fun privateHttpsLoginRequiresBothExplicitTrustAndCorrectHost() {
        val dir = java.nio.file.Files.createTempDirectory("lunora-local-https")
        val path = dir.resolve("fixture.p12")
        val password = java.util.UUID.randomUUID().toString()
        val keytool = java.io.File(System.getProperty("java.home"), "bin/keytool" +
            if (java.io.File.separatorChar == '\\') ".exe" else "")
        val ssl = javax.net.ssl.SSLContext.getInstance("TLS")
        val publicCertificate = try {
            val tool = ProcessBuilder(
                keytool.absolutePath, "-genkeypair", "-storetype", "PKCS12", "-keystore", path.toString(),
                "-alias", "fixture", "-keyalg", "EC", "-groupname", "secp256r1", "-storepass", password,
                "-validity", "1", "-dname", "CN=localhost", "-ext", "SAN=dns:localhost",
            ).redirectErrorStream(true).start()
            try {
                assertTrue(tool.waitFor(30, java.util.concurrent.TimeUnit.SECONDS))
                assertEquals(tool.inputStream.bufferedReader().readText(), 0, tool.exitValue())
            } finally { if (tool.isAlive) tool.destroyForcibly() }
            val keys = java.security.KeyStore.getInstance("PKCS12")
            java.nio.file.Files.newInputStream(path).use { keys.load(it, password.toCharArray()) }
            val managers = javax.net.ssl.KeyManagerFactory.getInstance(javax.net.ssl.KeyManagerFactory.getDefaultAlgorithm())
                .apply { init(keys, password.toCharArray()) }
            ssl.init(managers.keyManagers, null, null)
            readJellyfinCertificate(keys.getCertificate("fixture").encoded.inputStream())
        } finally {
            java.nio.file.Files.deleteIfExists(path)
            java.nio.file.Files.deleteIfExists(dir)
        }

        val server = com.sun.net.httpserver.HttpsServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.httpsConfigurator = com.sun.net.httpserver.HttpsConfigurator(ssl)
        val paths = java.util.concurrent.CopyOnWriteArrayList<String>()
        server.createContext("/") { exchange ->
            exchange.requestBody.readBytes()
            paths.add(exchange.requestURI.path)
            val reply = when (exchange.requestURI.path) {
                "/music/Users/AuthenticateByName" -> """{"AccessToken":"sample","User":{"Id":"1"}}"""
                "/music/System/Info/Public" -> """{"Id":"server"}"""
                "/music/Items" -> if (exchange.requestHeaders.getFirst("X-Emby-Token") == "sample") """{"TotalRecordCount":4}""" else "{}"
                "/music/move" -> {
                    exchange.responseHeaders.add("Location", "https://127.0.0.1:${server.address.port}/other")
                    exchange.sendResponseHeaders(302, -1)
                    exchange.close()
                    return@createContext
                }
                else -> "{}"
            }.toByteArray()
            exchange.sendResponseHeaders(200, reply.size.toLong())
            exchange.responseBody.use { it.write(reply) }
            exchange.close()
        }
        server.start()
        try {
            val base = "https://localhost:${server.address.port}/music"
            val http = OkHttpClient.Builder().proxy(java.net.Proxy.NO_PROXY).dns(object : Dns {
                override fun lookup(hostname: String) = listOf(InetAddress.getByName("127.0.0.1"))
            }).build()
            assertTrue(runCatching { JellyfinApiClient(http).publicServerInfo(base) }.exceptionOrNull() is javax.net.ssl.SSLException)
            val client = JellyfinApiClient(http, certificate = publicCertificate)
            val wrongHost = base.replace("localhost", "127.0.0.1")
            assertTrue(runCatching { client.publicServerInfo(wrongHost) }.exceptionOrNull() is javax.net.ssl.SSLPeerUnverifiedException)
            assertTrue(paths.isEmpty())
            val account = client.authenticate(base, "a", "local")
            assertEquals(4, client.get(account, "/Items").getInt("TotalRecordCount"))
            val transport = JellyfinTransport(http, media = true).client(base, false, publicCertificate)
            val move = okhttp3.Request.Builder().url("$base/move").build()
            assertTrue(runCatching { transport.newCall(move).execute().close() }.exceptionOrNull() is java.io.IOException)
            assertEquals(listOf("/music/Users/AuthenticateByName", "/music/System/Info/Public", "/music/Items", "/music/move"), paths)
        } finally { server.stop(0) }
    }

    @Test
    fun writesAreNotReplayedAfterLostResponses() {
        var attempts = 0
        val transport = OkHttpClient.Builder().addInterceptor(com.lladlam.melox.core.network.RetryInterceptor())
            .addInterceptor { chain ->
                attempts++
                okhttp3.Response.Builder().request(chain.request()).protocol(okhttp3.Protocol.HTTP_1_1)
                    .code(502).message("No response").body("".toResponseBody()).build()
            }.build()
        val session = JellyfinSession("https://example.invalid/base", "token", "user")
        val client = JellyfinApiClient(transport)
        assertTrue(runCatching { client.post(session, "/Playlists") }.isFailure)
        assertEquals(1, attempts)
        assertTrue(runCatching { client.delete(session, "/Playlists/123") }.isFailure)
        assertEquals(2, attempts)
        assertTrue(runCatching { client.authenticate(session.baseUrl, "user", "sample") }.isFailure)
        assertEquals(3, attempts)
    }

    @Test
    fun mediaPrefetchFromAnOldAccountIsNotSentAfterLogoutOrServerSwitch() {
        var session = JellyfinSession("https://example.invalid/music", "token", "user")
        var calls = 0
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            calls++
            assertNull(request.header("Referer"))
            okhttp3.Response.Builder().request(request).protocol(okhttp3.Protocol.HTTP_1_1)
                .code(200).message("OK").body("sample".toResponseBody()).build()
        }.build()
        val factory = JellyfinMediaCalls({ session }, http)
        val incoming = okhttp3.Request.Builder().url("https://example.invalid/music/Audio/abc/universal")
            .header("X-Emby-Token","token").header("Referer","https://example.invalid/").build()
        val old = session
        fun attempt() = runCatching { factory.newCall(incoming).execute().use { it.isSuccessful } }.getOrDefault(false)
        assertTrue(attempt())
        for (invalid in listOf(JellyfinSession(), old.copy(accessToken = "changed"),
            old.copy(serverUrl = old.baseUrl + "s"), old.copy(serverUrl = "https://other.invalid/music"))) {
            session = invalid
            assertFalse(attempt())
        }
        assertEquals(1, calls)
    }

    @Test
    fun customCertificatesAreBoundToAValidHttpsEndpoint() {
        val factory = javax.net.ssl.TrustManagerFactory.getInstance(javax.net.ssl.TrustManagerFactory.getDefaultAlgorithm())
        factory.init(null as java.security.KeyStore?)
        val trusted = factory.trustManagers.filterIsInstance<javax.net.ssl.X509TrustManager>().first()
            .acceptedIssuers.first { runCatching { it.checkValidity() }.isSuccess }
        val input = readJellyfinCertificate(trusted.encoded.inputStream())
        val transport = JellyfinTransport(OkHttpClient())
        val base = "https://library.test/server/"
        val scoped = transport.client(base, false, input)
        assertSame(scoped, transport.client(base, false, input))
        assertNotSame(scoped, transport.client("https://library.test:8443/server", false, input))
        assertFalse(scoped.followRedirects)
        assertNotNull(scoped.sslSocketFactory)
        assertEquals(OkHttpClient().hostnameVerifier, scoped.hostnameVerifier)
        assertTrue(runCatching { transport.client("http://library.test", true, input) }.isFailure)
        assertTrue(runCatching { transport.client("https://library.test/?a=1", false, null) }.isFailure)
        assertTrue(runCatching { transport.client("https://user:pass@library.test", false, null) }.isFailure)
        assertTrue(runCatching { readJellyfinCertificate(ByteArray(65537).inputStream()) }.isFailure)
        assertTrue(runCatching { readJellyfinCertificate("invalid".byteInputStream()) }.isFailure)
    }

    @Test
    fun authorizedHttpLoginAndSubsequentSessionRequestsUseOriginalHost() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val requests = Collections.synchronizedList(mutableListOf<Triple<String, String?, String?>>())
        server.createContext("/") { exchange ->
            requests.add(Triple(exchange.requestURI.path, exchange.requestHeaders.getFirst("Host"), exchange.requestHeaders.getFirst("X-Emby-Token")))
            exchange.requestBody.readBytes()
            val body = when (exchange.requestURI.path) {
                "/Users/AuthenticateByName" -> """{"User":{"Id":"user","Name":"test"},"AccessToken":"token"}"""
                "/System/Info/Public" -> """{"Id":"server","ServerName":"Jellyfin"}"""
                else -> """{"Items":[]}"""
            }.toByteArray()
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.start()
        try {
            val base = OkHttpClient.Builder().dns(Dns { listOf(InetAddress.getByName("127.0.0.1")) }).build()
            val url = "http://jellyfin.test:${server.address.port}"
            val session = JellyfinApiClient(base, trustUserServer = true).authenticate(url, "test", "password")
            assertTrue(session.trustUserServer)
            JellyfinApiClient(base).get(session, "/Users/user/Items")
            assertEquals(3, requests.size)
            assertTrue(requests.all { it.second == "jellyfin.test:${server.address.port}" })
            assertEquals("token", requests.last().third)
            assertTrue(runCatching { JellyfinApiClient(base).authenticate(url, "test", "password") }.isFailure)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun rollbackEditsUseMemberIdsWhenTheSameTrackOccursTwice() = runBlocking {
        val calls = mutableListOf<String>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            synchronized(calls) { calls += "${request.method} ${request.url.encodedPath} ${request.url.query.orEmpty()}" }
            val body = if (request.method == "GET") {
                """{"Items":[{"Id":"audio","Name":"Track","PlaylistItemId":"first"},{"Id":"audio","Name":"Track","PlaylistItemId":"second"}]}"""
            } else "{}"
            okhttp3.Response.Builder().request(request).protocol(okhttp3.Protocol.HTTP_1_1)
                .code(200).message("OK").body(body.toResponseBody()).build()
        }.build()
        val session = JellyfinSession("https://jellyfin.test", "fixture", "user")
        val provider = JellyfinProvider({ session }, client)
        val playlist = MusicPlaylistSummary(MusicResourceId(MusicSource.Jellyfin, "playlist"), "Playlist")
        val detail = provider.playlistDetail(playlist, 1, 100)
        assertEquals(listOf("first", "second"), detail.memberIds)
        assertEquals(detail.tracks[0].id, detail.tracks[1].id)
        provider.movePlaylistMember(playlist, "second", "first", before = true)
        provider.removePlaylistMember(playlist, "second")
        assertEquals(listOf(
            "POST /Playlists/playlist/Items/second/Move/0 ",
            "DELETE /Playlists/playlist/Items EntryIds=second&UserId=user",
        ), calls.filterNot { it.startsWith("GET ") })
    }

    @Test
    fun favoriteStateUsesTheSignedInUserAndRejectsMissingState() = runBlocking {
        var body = """{"UserData":{"IsFavorite":true}}"""
        val session = JellyfinSession("https://jellyfin.test", "fixture", "user")
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            assertEquals("/Users/user/Items/audio", request.url.encodedPath)
            assertEquals("fixture", request.header("X-Emby-Token"))
            okhttp3.Response.Builder().request(request).protocol(okhttp3.Protocol.HTTP_1_1)
                .code(200).message("OK").body(body.toResponseBody()).build()
        }.build()
        val provider = JellyfinProvider({ session }, client)
        val track = MusicTrack(MusicResourceId(MusicSource.Jellyfin, "audio"), "Track", emptyList())
        assertTrue(provider.isFavorite(track))
        body = """{"UserData":{"IsFavorite":false}}"""
        assertFalse(provider.isFavorite(track))
        body = "{}"
        assertTrue(runCatching { provider.isFavorite(track) }.exceptionOrNull() is IllegalStateException)
    }

    @Test
    fun legacyCollectionsContinueWithoutServerTotals() = runBlocking {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val start = requireNotNull(request.url.queryParameter("StartIndex")).toInt()
            val limit = requireNotNull(request.url.queryParameter("Limit")).toInt()
            val items = (start until minOf(start + limit, 101)).joinToString(",") { index ->
                """{"Id":"song-$index","PlaylistItemId":"member-$index"}"""
            }
            okhttp3.Response.Builder().request(request).protocol(okhttp3.Protocol.HTTP_1_1)
                .code(200).message("OK").body("""{"Items":[$items]}""".toResponseBody()).build()
        }.build()
        val provider = JellyfinProvider({ JellyfinSession("https://jellyfin.test", "fixture", "user") }, client)
        val playlist = MusicPlaylistSummary(MusicResourceId(MusicSource.Jellyfin, "playlist"), "Playlist")
        val detail = provider.loadAllPlaylistTracks(playlist, pageSize = 100)
        assertEquals(101, detail.tracks.size)
        assertEquals("member-100", detail.memberIds?.last())
        val album = MusicAlbumSummary(MusicResourceId(MusicSource.Jellyfin, "album"), "Album")
        assertEquals(101, provider.loadAllAlbumTracks(album).tracks.size)
    }

}
