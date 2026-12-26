package com.lladlam.melox.ui.podcast

import com.lladlam.melox.core.network.NeteaseUniversalSearchClient
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

class PodcastLibraryTest {
    @Test fun retainSourceUntilReturnCompletes() {
        val layer = PodcastLayer<Long>()
        layer.open(10L, "station")
        layer.close()
        layer.close()
        layer.open(11L, "other")
        assertFalse(layer.visible)
        assertEquals("station", layer.origin)
        assertEquals(10L, layer.item)
        layer.finish()
        assertNull(layer.item)
        assertNull(layer.origin)
        layer.open(11L, "other")
        layer.finish()
        assertTrue(layer.visible)
        assertEquals("other", layer.origin)
    }

    @Test fun closeStationKeepsEpisode() {
        val episode = PodcastLayer<Long>()
        val station = PodcastLayer<Long>()
        episode.open(3L, "episode")
        station.open(4L, "station-link")
        station.close()
        station.finish()
        assertTrue(episode.visible)
        assertEquals("episode", episode.origin)
        assertNull(station.item)
    }

    private val client = NeteaseUniversalSearchClient(cookieProvider = { "" })

    @Test fun mergeByEpisodeAcrossCloudAndDevice() {
        val records = client.parseRecentPrograms(JSONObject("""{"data":{"list":[
            {"playTime":1,"data":{"id":12,"name":"old"}},
            {"playTime":3,"data":{"program":{"id":12,"name":"new","radio":{"id":32,"name":"radio"},
                "mainSong":{"id":55,"name":"audio"}}}},
            {"playTime":2,"data":{"id":13,"radio":{"id":32}}},
            {"data":{"id":0}},{}
        ]}}"""))
        val episodes = recentEpisodes(records)
        assertEquals(listOf(12L, 13L), episodes.map { it.id })
        assertEquals("new", episodes.first().name)
        assertEquals("radio", episodes.first().radioName)
        assertEquals(55L, episodes.first().playbackSong?.id)
        assertNull(episodes.last().playbackSong)
    }

    @Test fun emptyHistory() {
        assertTrue(client.parseRecentPrograms(JSONObject("""{"data":{"list":[]}}""")).isEmpty())
    }

    @Test fun stationHistoryUsesLatestPlayAndSkipsMissingIds() {
        val rows = client.parseRecentStations(JSONObject("""{"data":{"list":[
            {"playTime":1,"data":{"id":2,"name":"old"}},
            {"playTime":2,"data":{"radio":{"id":3}}},
            {"playTime":3,"data":{"djRadio":{"id":2,"name":"new"}}},{}
        ]}}"""))
        assertEquals(listOf(2L, 3L), rows.map { it.id })
        assertEquals("new", rows.first().name)
    }

    @Test fun nestedSubscriptionPageCountsSkippedRows() {
        val page = client.parseSubscribedPodcasts(JSONObject("""{"data":{"total":5,"list":[
            {},{"radio":{"id":11,"name":"station"}}]}}"""), 2)
        assertEquals(2, page.consumed)
        assertTrue(page.hasMore)
        assertTrue(page.values.single().subscribed)
        assertEquals(11L, page.values.single().id)
    }

    @Test(expected = IllegalStateException::class)
    fun malformedSubscriptionsNotShownAsEmpty() {
        client.parseSubscribedPodcasts(JSONObject("""{"code":200,"count":3}"""), 0)
    }

    @Test fun readLibraryViaAccountRoutes() = runBlocking {
        var account = "first"
        var page = 0
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            assertTrue(request.header("Cookie").orEmpty().contains("MUSIC_U=$account"))
            val body = when (request.url.encodedPath) {
                "/weapi/play-record/voice/list" -> """{"code":200,"data":{"list":[{"data":{"voice":{"id":8}}}]}}"""
                "/weapi/play-record/djradio/list" -> """{"code":200,"data":{"list":[{"data":{"id":9}}]}}"""
                "/weapi/djradio/get/subed" -> when (++page) {
                    1 -> """{"code":200,"count":3,"djRadios":[{"id":9},{"id":10}]}"""
                    2 -> """{"code":200,"hasMore":false,"djRadios":[{"id":10},{"id":11}]}"""
                    else -> """{"code":200,"count":0,"djRadios":[]}"""
                }
                else -> error("unexpected path")
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(body.toResponseBody()).build()
        }.build()
        val api = NeteaseUniversalSearchClient({ "MUSIC_U=$account" }, http)
        assertEquals(8L, api.recentPodcastPrograms().single().second.id)
        assertEquals(9L, api.recentPodcastStations().single().id)
        assertEquals(listOf(9L, 10L, 11L), api.allSubscribedPodcasts().map { it.id })
        account = "second"
        assertTrue(api.allSubscribedPodcasts().isEmpty())
    }

    @Test fun failedProgramReadDoesNotBlockStationHistory() = runBlocking {
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val body = if (chain.request().url.encodedPath.contains("voice")) """{"code":301}"""
                else """{"code":200,"data":{"list":[{"data":{"id":5}}]}}"""
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(body.toResponseBody()).build()
        }.build()
        val api = NeteaseUniversalSearchClient({ "MUSIC_U=test" }, http)
        assertTrue(runCatching { api.recentPodcastPrograms() }.isFailure)
        assertEquals(5L, api.recentPodcastStations().single().id)
    }

    @Test(expected = IllegalStateException::class)
    fun missingHistoryIsAnError() {
        client.parseRecentPrograms(JSONObject("""{"code":301}"""))
    }
}
