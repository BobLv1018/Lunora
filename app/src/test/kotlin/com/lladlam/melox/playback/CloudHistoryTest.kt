package com.lladlam.melox.playback

import com.lladlam.melox.core.music.model.*
import com.lladlam.melox.core.provider.qqmusic.QQMusicApiClient
import com.lladlam.melox.core.provider.qishui.QishuiParsing
import okhttp3.OkHttpClient
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CloudHistoryTest {
    @Test fun secondsMillisMicrosAndIsoUseTheSameClock() {
        val instant = 1_704_067_200_000L
        for (raw in listOf(instant / 1000, instant, instant * 1000))
            assertEquals(instant, RecentPlay.timestamp(raw))
        assertEquals(instant, RecentPlay.timestamp("2024-01-01T00:00:00Z"))
        assertEquals(0L, RecentPlay.timestamp("not a date"))
        assertEquals(0L, RecentPlay.timestamp(Long.MAX_VALUE))
        assertEquals(0L, RecentPlay.timestamp(42))
    }

    @Test fun localMusicNeverUsesCloud() {
        assertFalse(PlaybackHistory.supportsCloud(SourceId.fromBuiltIn(MusicSource.Local)))
        assertTrue(PlaybackHistory.supportsCloud(SourceId.fromBuiltIn(MusicSource.QQMusic)))
        assertTrue(PlaybackHistory.supportsCloud(SourceId.fromBuiltIn(MusicSource.Netease)))
    }

    @Test fun qishuiKeepsOrderAndDoesNotInventMissingDates() {
        val data = JSONObject("""{"media_resources":[
            {"entity":{"track_wrapper":{"track":{"id":"88","name":"A"}}},"play_time":1704067200},
            {"media":{"track":{"id":"99","name":"B"}}}
        ]}""")
        val rows = QishuiParsing.recentPlays(data)
        assertEquals(listOf("88","99"), rows.map { it.track.id.value })
        assertEquals(1704067200000L, rows.first().playedAt)
        assertEquals(0L, rows.last().playedAt)
        assertTrue(QishuiParsing.recentPlays(JSONObject("""{"media_resources":[]}""")).isEmpty())
    }

    @Test fun qqHistoryKeepsPlayableIdsAndSkipsUnavailableRows() {
        val api = QQMusicApiClient(httpClient = OkHttpClient())
        val response = JSONObject("""{"code":0,"data":{"songList":[
            {"mid":"ABC","id":99,"name":"Song","singer":[{"name":"Artist"}],"lastTime":1704067200},
            {},{"song":{"songmid":"DEF","songname":"Another"}}
        ]}}""")
        val rows = api.parseRecentPlays(response)
        assertEquals(listOf("ABC", "DEF"), rows.map { it.track.id.value })
        assertEquals(1704067200000L, rows.first().playedAt)
        assertEquals(0L, rows.last().playedAt)
        assertTrue(api.parseRecentPlays(JSONObject("""{"code":-300}""")).isEmpty())
        assertTrue(runCatching { api.parseRecentPlays(JSONObject("""{"code":403}""")) }.isFailure)
    }
}
