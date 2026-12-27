package com.lladlam.melox.core.provider.lxuser

import com.lladlam.melox.core.music.model.*
import org.junit.Assert.*
import org.junit.Test

class LxCatalogAdapterTest {
    @Test fun declaredVariantsRetainOnlyKnownActions() {
        assertEquals("recommend", lxActionName("getRecommendSongs"))
        assertEquals("search", lxActionName("searchMusic"))
        assertEquals("musicUrl", lxActionName("musicURL"))
        assertNull(lxActionName("unknown"))
        val args = lxCatalogArgs(mapOf("keyword" to "fixture", "limit" to 5))
        assertEquals("fixture", args["searchText"])
        assertEquals(5, args["pageSize"])
    }

    @Test fun qqNestedRowsRetainArtistAndFileIdentity() {
        val result = lxCatalogTracks("""{"data":{"result":{"songs":[{"track_info":{
            "mid":"abc","songid":27,"songname":"fixture","singer":[{"name":"one"},{"name":"two"}],
            "interval":"03:05","file":{"media_mid":"file"}}}]}}}""", MusicSource.QQMusic).single()
        assertEquals("abc", result.id.value)
        assertEquals(185000L, result.durationMs)
        assertEquals(listOf("one","two"), result.artists.map { it.name })
        assertEquals(ProviderTrackMetadata.QQMusic("abc","file",27), result.providerMetadata)
    }

    @Test fun rejectsForeignAndInvalidRowsAndDeduplicates() {
        val response = """{"list":[{"source":"tx","id":"1","title":"foreign"},
            {"id":"abc","title":"invalid"},{"id":"2","title":"valid","dt":12345},
            {"id":"2","title":"duplicate"}]}"""
        val track = lxCatalogTracks(response, MusicSource.Netease).single()
        assertEquals("valid", track.title)
        assertEquals(12345L, track.durationMs)
    }

    @Test fun catalogIdentifiersSurviveScriptMapping() {
        val kg = lxCatalogTracks("""[{"name":"fixture","meta":{"hash":"hash1","songId":"id"}}]""", MusicSource.KugouLite).single()
        assertEquals("hash1", kg.id.value)
        val kw = lxCatalogTracks("""{"tracks":[{"title":"fixture","rid":"MUSIC_22"}]}""", MusicSource.Kuwo).single()
        assertEquals("22", kw.id.value)
    }
}
