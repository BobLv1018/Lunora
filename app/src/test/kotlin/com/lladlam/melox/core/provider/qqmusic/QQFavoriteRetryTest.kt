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
    private fun api(reply: (JSONObject) -> String): QQMusicFavoriteClient {
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val body = okio.Buffer()
            chain.request().body!!.writeTo(body)
            val result = reply(JSONObject(body.readUtf8()))
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body(result.toResponseBody()).build()
        }.build()
        return QQMusicFavoriteClient({ QQMusicSession("", "42", "mock") }, http)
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
}
