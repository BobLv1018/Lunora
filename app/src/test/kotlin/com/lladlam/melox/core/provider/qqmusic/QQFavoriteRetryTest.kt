package com.lladlam.melox.core.provider.qqmusic

import com.lladlam.melox.core.music.model.*
import kotlinx.coroutines.runBlocking
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class QQFavoriteRetryTest {
    private val track = MusicTrack(MusicResourceId(MusicSource.QQMusic, "mid"), "fixture", emptyList(),
        providerMetadata = ProviderTrackMetadata.QQMusic("mid", numericSongId = 42L))
    private fun api(
        session: () -> QQMusicSession = { QQMusicSession("", "42", "mock") },
        reply: (JSONObject) -> String,
    ): QQMusicFavoriteClient {
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val body = okio.Buffer()
            chain.request().body!!.writeTo(body)
            val result = reply(JSONObject(body.readUtf8()))
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body(result.toResponseBody()).build()
        }.build()
        return QQMusicFavoriteClient(session, http)
    }

    @Test fun explicitRejectionUsesWebPlaylistWithMatchingSong() = runBlocking {
        for (favorite in listOf(true, false)) {
            val clients = mutableListOf<Int>()
            val writer = api { body ->
                clients += body.getJSONObject("comm").getInt("ct")
                val request = body.getJSONObject("req_0")
                assertEquals(if (favorite) "AddSonglist" else "DelSonglist", request.getString("method"))
                val param = request.getJSONObject("param")
                assertEquals(201, param.getInt("dirId"))
                val row = param.getJSONArray("v_songInfo").getJSONObject(0)
                assertEquals(42L, row.getLong("songId"))
                assertEquals(13, row.getInt("songType"))
                if (clients.size == 1) """{"req_0":{"code":80105}}""" else """{"req_0":{"code":0,"data":{"retCode":0}}}"""
            }
            writer.setFavorite(track, favorite)
            assertEquals(listOf(11, 20), clients)
        }
    }

    @Test fun ambiguousResultsDoNotRepeatWrite() = runBlocking {
        var writes = 0
        val writer = api { writes++; """{"req_0":{}}""" }
        assertTrue(runCatching { writer.setFavorite(track, true) }.isFailure)
        assertEquals(1, writes)
    }

    @Test fun nestedRejectionUsesCompatibilityEvenAfterOuterSuccess() = runBlocking {
        var writes = 0
        val client = api {
            if (++writes == 1) """{"code":0,"req_0":{"code":0,"data":{"retCode":0,"items":[{"code":"80105"}]}}}"""
            else """{"req_0":{"code":"0","data":{"retcode":"0"}}}"""
        }
        client.setFavorite(track, true)
        assertEquals(2, writes)
    }

    @Test fun malformedConfirmationDoesNotRetryOrPretendSuccess() = runBlocking {
        for (body in listOf(
            """{"req_0":{"code":0}}""",
            """{"req_0":{"code":0,"data":null}}""",
            """{"req_0":{"code":0,"data":{"retcode":"invalid"}}}""",
            """{"code":"invalid","req_0":{"code":0,"data":{"retCode":0}}}""",
            """{"req_0":{"code":0.5,"data":{}}}""",
        )) {
            var writes = 0
            val client = api { writes++; body }
            val failure = runCatching { client.setFavorite(track, true) }.exceptionOrNull()
            assertTrue(failure is java.io.IOException)
            assertEquals(1, writes)
        }
    }

    @Test fun accountSwitchAbortsCompatibilityRetry() = runBlocking {
        var session = QQMusicSession("", "42", "mock")
        var writes = 0
        val client = api({ session }) {
            writes++
            session = QQMusicSession("", "43", "other")
            """{"req_0":{"code":80105}}"""
        }
        assertTrue(runCatching { client.setFavorite(track, true) }.isFailure)
        assertEquals(1, writes)
        assertTrue(runCatching { client.setFavorite(track, false, expectedUin = "42") }.isFailure)
        assertEquals(1, writes)
    }

    @Test fun sameAccountCanRenewBeforeCompatibilityWrite() = runBlocking {
        var session = QQMusicSession("", "42", "old")
        val seen = mutableListOf<String>()
        val client = api({ session }) { body ->
            seen += body.getJSONObject("comm").getString("authst")
            session = session.copy(musicKey = "renewed")
            if (seen.size == 1) """{"code":80105}""" else """{"req_0":{"code":0,"data":{"retCode":0}}}"""
        }
        client.setFavorite(track, false)
        assertEquals(listOf("old", "renewed"), seen)
    }

    @Test fun noDuplicateAfterAnUncertainWebResponse() = runBlocking {
        var writes = 0
        val client = api {
            if (++writes == 1) """{"req_0":{"code":80105}}""" else throw java.net.SocketTimeoutException()
        }
        assertTrue(runCatching { client.setFavorite(track, false) }.exceptionOrNull() is java.net.SocketTimeoutException)
        assertEquals(2, writes)
    }

    @Test fun expiredLoginIsNotReplayedAtAnotherEndpoint() = runBlocking {
        var calls = 0
        val client = api { calls++; """{"code":0,"req_0":{"code":2001}}""" }
        val failure = runCatching { client.setFavorite(track, false) }.exceptionOrNull()
        assertTrue(failure is java.io.IOException && failure.message.orEmpty().contains("登录"))
        assertEquals(1, calls)
    }

    @Test fun ambiguousLookupCannotPickAnotherTrack() {
        val client = api { error("no network expected") }
        val rows = JSONObject("""{"tracks":[{"id":3},{"id":9,"mid":"different"},{"mid":"target","id":"7"}]}""")
        assertEquals(7L, client.parseWriteRef(rows, "target")?.songId)
        assertNull(client.parseWriteRef(rows, "absent"))
        assertEquals(3L, client.parseWriteRef(JSONObject("""{"tracks":[{"id":3}]}"""), "target")?.songId)
    }
}
