package com.lladlam.melox.core.provider.qqmusic

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Test

class QQMusicFavoriteClientTest {
    @Test
    fun renamedDirectoryWinsOverAnotherPlaylistWithTheDefaultTitle() = runBlocking {
        val result = """{"req_0":{"code":0,"data":{"v_playlist":[
            {"Playlist":{"basic":{"id":"90","title":"我喜欢","dirId":88}}},
            {"Playlist":{"basic":{"id":0,"tid":"91","title":"My stars"},"dir_id":"201"}}
        ]}}}"""
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body(result.toResponseBody()).build()
        }.build()
        val api = QQMusicApiClient({ QQMusicSession("", "42", "mock") }, http)
        assertEquals("91", api.likedPlaylist { it == "我喜欢" }?.id?.value)
    }

    @Test
    fun handlesLegacyListsWithoutADirectoryId() = runBlocking {
        val result = """{"req_0":{"code":0,"data":{"v_playlist":[{"basic":{"tid":81,"title":"Liked"}}]}}}"""
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body(result.toResponseBody()).build()
        }.build()
        val api = QQMusicApiClient({ QQMusicSession("", "42", "mock") }, http)
        assertEquals("81", api.likedPlaylist { it == "Liked" }?.id?.value)
    }

    @Test
    fun favoriteUsesFixedLikedDirectory201() {
        assertEquals(201, QQ_LIKED_DIRECTORY_ID)
    }

    @Test
    fun favoriteAndUnfavoriteUseCurrentWriteMethods() {
        assertEquals("AddSonglist", qqFavoriteWriteMethod(true))
        assertEquals("DelSonglist", qqFavoriteWriteMethod(false))
    }
}
