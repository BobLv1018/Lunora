package com.lladlam.melox.core.provider.qqmusic

import com.lladlam.melox.core.music.model.AudioQualityTier
import com.lladlam.melox.core.music.model.MusicResourceId
import com.lladlam.melox.core.music.model.MusicSource
import com.lladlam.melox.core.music.model.MusicTrack
import com.lladlam.melox.core.music.model.PlaybackResolution
import com.lladlam.melox.core.music.model.ProviderTrackMetadata
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QQMusicPlayerIntegrationTest {
    private val track = MusicTrack(
        id = MusicResourceId(MusicSource.QQMusic, "song"),
        title = "test",
        artists = emptyList(),
        providerMetadata = ProviderTrackMetadata.QQMusic("song", "media", 123L),
    )
    private val account = { QQMusicSessionStore.parse("uin=o1234; login_type=2; music_key=test") }

    // Terminate every request inside the test process, including unexpected ones.
    private fun client(replay: (JSONObject) -> JSONObject) = OkHttpClient.Builder()
        .addInterceptor { chain ->
            val request = chain.request()
            val buffer = Buffer()
            requireNotNull(request.body).writeTo(buffer)
            val payload = JSONObject(buffer.readUtf8())
            val comm = payload.getJSONObject("comm")
            assertEquals("1234", comm.getString("qq"))
            assertEquals(2, comm.getInt("tmeLoginType"))
            assertEquals("test", comm.getString("authst"))
            val data = replay(payload.getJSONObject("req_0"))
            val response = JSONObject().put("req_0", JSONObject().put("code", 0).put("data", data))
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(response.toString().toResponseBody()).build()
        }
        .build()

    @Test fun staleEditionRefreshesExactlyOnceAtSameQuality() = runBlocking {
        val actions = mutableListOf<String>()
        val http = client { req ->
            val method = req.getString("method")
            actions += method
            if (method == "CgiGetTrackInfo") {
                JSONObject("""{"track_info":{"mid":"song","file":{"media_mid":"fresh"}}}""")
            } else {
                val file = req.getJSONObject("param").getJSONArray("filename").getString(0)
                if (file.contains("fresh")) JSONObject("""{"midurlinfo":[{"result":0,"purl":"M800fresh.mp3"}]}""")
                else JSONObject("""{"midurlinfo":[{"result":0,"purl":""}]}""")
            }
        }
        val result = QQMusicPlaybackVkeyClient(account, http).resolve(track, AudioQualityTier.High)
        assertEquals(listOf("UrlGetVkey", "CgiGetTrackInfo", "UrlGetVkey"), actions)
        assertEquals(AudioQualityTier.High, (result as PlaybackResolution.Playable).actualQuality)
    }

    @Test fun standardAndLosslessHistoryLookUpMissingFileId() = runBlocking {
        for (tier in listOf(AudioQualityTier.Standard, AudioQualityTier.Lossless)) {
            val actions = mutableListOf<String>()
            val http = client { req ->
                actions += req.getString("method")
                if (req.getString("method") == "CgiGetTrackInfo") {
                    JSONObject("""{"tracks":[{"songMid":"song","file":{"media_mid":"actual"}}]}""")
                } else {
                    val name = req.getJSONObject("param").getJSONArray("filename").getString(0)
                    assertEquals(if (tier == AudioQualityTier.Lossless) "F000actual.flac" else "M500actual.mp3", name)
                    JSONObject("""{"sip":["//cdn.example/"],"midurlinfo":[{"result":0,"purl":"/$name?sig=a%2Bb"}]}""")
                }
            }
            val item = track.copy(providerMetadata = ProviderTrackMetadata.QQMusic("song"))
            val result = QQMusicPlaybackVkeyClient(account, http).resolve(item, tier) as PlaybackResolution.Playable
            assertTrue(result.url.startsWith("https://cdn.example/"))
            assertTrue(result.url.endsWith("?sig=a%2Bb"))
            assertEquals(listOf("CgiGetTrackInfo", "UrlGetVkey"), actions)
            assertEquals(tier, result.actualQuality)
        }
    }

    @Test fun authorizationAndConnectivityFailuresRemainDistinct() = runBlocking {
        var count = 0
        val blocked = client { count++; JSONObject("""{"midurlinfo":[{"result":104013}]}""") }
        val result = QQMusicPlaybackVkeyClient(account, blocked).resolve(track, AudioQualityTier.Master)
        assertTrue((result as PlaybackResolution.Unavailable).reason.orEmpty().contains("104013"))
        assertEquals(1, count)
        val offline = client { throw java.net.UnknownHostException("test offline") }
        val error = runCatching { QQMusicPlaybackVkeyClient(account, offline).resolve(track, AudioQualityTier.High) }
        assertTrue(error.exceptionOrNull() is java.net.UnknownHostException)
    }

    @Test fun cdnRelativeAndMalformedReplies() {
        assertEquals("https://stream.example/a.mp3", qqStreamUrl("//stream.example/a.mp3", listOf("https://ignore.example")))
        assertEquals("https://stream.example/dir/b.mp3", qqStreamUrl("/b.mp3", listOf("http://stream.example/dir/")))
        assertEquals(null, qqStreamUrl("null", emptyList()))
        assertEquals(null, qqStreamUrl("file:///a.mp3", emptyList()))
    }

    @Test fun favoriteAndRemoveUseTheQueuedSongId() = runBlocking {
        val actions = mutableListOf<String>()
        val http = client { request ->
            actions += request.getString("method")
            val param = request.getJSONObject("param")
            assertEquals(201, param.getInt("dirId"))
            assertEquals(123L, param.getJSONArray("v_songInfo").getJSONObject(0).getLong("songId"))
            JSONObject().put("retCode", 0)
        }
        val writer = QQMusicFavoriteClient(account, http)
        writer.setFavorite(track, true)
        writer.setFavorite(track, false)
        assertEquals(listOf("AddSonglist", "DelSonglist"), actions)
    }

    @Test fun hiResIsRequestedBeforeOrdinaryLossless() = runBlocking {
        val files = mutableListOf<String>()
        val http = client { request ->
            val param = request.getJSONObject("param")
            assertEquals(1, param.getInt("loginflag"))
            files += param.getJSONArray("filename").getString(0)
            if (files.size == 1) JSONObject("""{"midurlinfo":[{"result":104003}]}""")
            else JSONObject("""{"midurlinfo":[{"result":0,"purl":"F000media.flac"}]}""")
        }
        val result = QQMusicPlaybackVkeyClient(account, http).resolve(track, AudioQualityTier.HiResolution)
        assertEquals(listOf("RS01media.flac", "F000media.flac"), files)
        assertEquals(AudioQualityTier.Lossless, (result as PlaybackResolution.Playable).actualQuality)
    }

    @Test fun returnedFileAndEntitlementAreRespected() = runBlocking {
        val http = client { JSONObject("""{"midurlinfo":[{"result":0,"purl":"M800media.mp3?token=fake"}]}""") }
        val result = QQMusicPlaybackVkeyClient(account, http).resolve(track, AudioQualityTier.Master)
        assertEquals(AudioQualityTier.High, (result as PlaybackResolution.Playable).actualQuality)
        val denied = client { JSONObject("""{"midurlinfo":[{"result":104003}]}""") }
        val blocked = QQMusicPlaybackVkeyClient(account, denied).resolve(track, AudioQualityTier.Lossless)
        assertTrue((blocked as PlaybackResolution.Unavailable).reason.orEmpty().contains("104003"))
    }

    @Test fun masterFromHistoryResolvesTheMediaIdForTheRightRelease() = runBlocking {
        val requests = mutableListOf<String>()
        val http = client { request ->
            requests += request.getString("method")
            if (requests.size == 1) {
                assertEquals("song", request.getJSONObject("param").getJSONArray("mids").getString(0))
                JSONObject("""{"tracks":[{"mid":"other","file":{"media_mid":"wrong"}},{"mid":"song","fileInfo":{"mediaMid":"release"}}]}""")
            } else {
                assertEquals("AI00release.flac", request.getJSONObject("param").getJSONArray("filename").getString(0))
                JSONObject("""{"midurlinfo":[{"result":0,"purl":"AI00release.flac?token=test"}]}""")
            }
        }
        val oldTrack = track.copy(providerMetadata = ProviderTrackMetadata.QQMusic("song"))
        val result = QQMusicPlaybackVkeyClient(account, http).resolve(oldTrack, AudioQualityTier.Master)
        assertEquals(listOf("CgiGetTrackInfo", "UrlGetVkey"), requests)
        assertEquals(AudioQualityTier.Master, (result as PlaybackResolution.Playable).actualQuality)
        assertEquals("flac", result.format)
    }

    @Test fun legacyPlaybackPathNoLongerDowngradesMasterToLossless() = runBlocking {
        val files = mutableListOf<String>()
        val http = client { request ->
            files += request.getJSONObject("param").getJSONArray("filename").getString(0)
            JSONObject("""{"midurlinfo":[{"result":0,"purl":"AI00media.flac"}]}""")
        }
        val result = QQMusicApiClient(account, http).resolvePlayback(track, AudioQualityTier.Master)
        assertEquals(listOf("AI00media.flac"), files)
        assertEquals(AudioQualityTier.Master, (result as PlaybackResolution.Playable).actualQuality)
    }

    @Test fun masterDenialKeepsAuthorizedHiResAndReportsIt() = runBlocking {
        val files = mutableListOf<String>()
        val http = client { request ->
            files += request.getJSONObject("param").getJSONArray("filename").getString(0)
            if (files.size == 1) JSONObject("""{"midurlinfo":[{"result":104003}]}""")
            else JSONObject("""{"midurlinfo":[{"result":0,"purl":"RS01media.flac"}]}""")
        }
        val result = QQMusicPlaybackVkeyClient(account, http).resolve(track, AudioQualityTier.Master)
        assertEquals(listOf("AI00media.flac", "RS01media.flac"), files)
        assertEquals(AudioQualityTier.HiResolution, (result as PlaybackResolution.Playable).actualQuality)
    }

    @Test fun masterHintsIgnoreZeroSizeAndNullMediaFields() {
        val item = JSONObject("""{"media_mid":"null","strMediaMid":"legacy","file":{"size_flac":25,"size_new":[{"file":"AI00media.flac","size":1024}]}}""")
        assertEquals("legacy", qqMediaMid(item))
        assertEquals(AudioQualityTier.Master, qqMusicQualityHint(item)?.tier)
        item.getJSONObject("file").getJSONArray("size_new").getJSONObject(0).put("size", 0)
        assertEquals(AudioQualityTier.Lossless, qqMusicQualityHint(item)?.tier)
    }
}
