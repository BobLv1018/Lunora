package com.lladlam.melox.core.provider.qqmusic

import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QQMusicHomeFeedTest {
    @Test fun independentSectionsStartTogetherAndSurviveOneFailure() = runBlocking {
        val started = CountDownLatch(3)
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val body = Buffer().also { request.body!!.writeTo(it) }.readUtf8()
            started.countDown()
            assertTrue("Home sections started sequentially", started.await(5, TimeUnit.SECONDS))
            val data = when {
                "GetRecommendFeed" in body -> """{"list":[{"id":"1","title":"Mix"}]}"""
                "GetAll" in body -> """{"group":[{"toplist":[{"topId":"2","title":"Hot"}]}]}"""
                "get_new_song_info" in body -> throw IOException("New songs unavailable")
                else -> error("Unexpected request")
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body("""{"req_0":{"code":0,"data":$data}}""".toResponseBody()).build()
        }.build()
        val feed = QQMusicApiClient(httpClient = http).homeFeed()
        assertEquals("Mix", feed.recommendedPlaylists.single().title)
        assertEquals("Hot", feed.rankings.single().title)
        assertTrue(feed.newSongs.isEmpty())
    }

    @Test fun zeroLimitsSkipUnusedRequests() = runBlocking {
        val calls = AtomicInteger()
        val http = OkHttpClient.Builder().addInterceptor {
            calls.incrementAndGet()
            throw IOException("Offline")
        }.build()
        val api = QQMusicApiClient(httpClient = http)
        api.homeFeed(0, 0, 0)
        assertEquals(0, calls.get())
        api.homeFeed(1, 0, 1)
        assertEquals(2, calls.get())
    }
}
