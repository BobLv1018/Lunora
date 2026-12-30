package com.lladlam.melox.ui.library

import com.lladlam.melox.core.music.provider.MeloXLegacyUiBridge
import com.lladlam.melox.core.provider.local.LocalTrackRecord
import com.lladlam.melox.core.provider.local.toMusicTrack
import org.junit.Assert.assertEquals
import org.junit.Test

class AlbumDetailTest {
    private val first = LocalTrackRecord(
        fileKey = "a", contentUri = "content://library/a", displayName = "a.flac",
        title = "测试", artist = "歌手", album = "专辑", durationMs = 95_000,
        mimeType = "audio/flac", sizeBytes = 0, lastModifiedMs = 0, year = "2019",
    )
    private val second = first.copy(fileKey = "b", displayName = "b.flac", durationMs = 85_000)
    private val tracks = listOf(first, second).map { MeloXLegacyUiBridge.track(it.toMusicTrack()) }
    private val index = listOf(first, second).associateBy { it.fileKey }

    @Test fun completeLocalAlbumUsesSharedTagsAndTotalDuration() {
        assertEquals("2019 · 2 首 · 3 分钟 · FLAC", albumMetadata(null, 2, tracks, index))
    }

    @Test fun mixedOrMissingTagsDoNotPromoteFirstTrackToAlbum() {
        val mixed = index + ("b" to second.copy(year = "2023", mimeType = "audio/mpeg", displayName = "b.mp3"))
        assertEquals("2 首 · 3 分钟", albumMetadata(null, 2, tracks, mixed))
        assertEquals("2 首 · 3 分钟", albumMetadata(null, 2, tracks, index - "a"))
    }

    @Test fun partialListAndUnknownDurationsDoNotShowFalseTotals() {
        assertEquals("2 首", albumMetadata(null, 2, tracks.take(1), index))
        assertEquals("1 首", albumMetadata(null, 1, listOf(tracks.first().copy(durationMs = 0))))
        assertEquals("", albumMetadata(null, 0, emptyList()))
    }

    @Test fun releaseDatesRejectTimestampsAndShortAlbumsUseSeconds() {
        val single = listOf(tracks.first().copy(durationMs = 26_000))
        assertEquals("2021 · 1 首 · 26 秒", albumMetadata("2021-06-15", 1, single))
        assertEquals("1 首 · 26 秒", albumMetadata("1609459200", 1, single))
    }
}
