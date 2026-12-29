package com.lladlam.melox.playback

import com.lladlam.melox.core.music.model.*
import com.lladlam.melox.core.music.provider.MeloXLegacyUiBridge
import com.lladlam.melox.core.music.provider.TrackAggregation
import com.lladlam.melox.core.music.provider.UnifiedMusicService
import com.lladlam.melox.core.provider.local.localFileKey
import com.lladlam.melox.core.provider.local.localPlaybackContentUri
import com.lladlam.melox.ui.library.shelfEntry
import com.lladlam.melox.ui.search.searchPlaybackResults
import org.junit.Assert.*
import org.junit.Test

class LocalPlaybackSelectionTest {
    private fun uri(n: Int) = "content://media/external/audio/media/$n"
    private fun file(n: Int): MusicTrack {
        val key = localFileKey(uri(n))
        return MusicTrack(MusicResourceId(MusicSource.Local, key), "示例", listOf(MusicArtistRef(name = "演奏者")),
            durationMs = 120000L, providerMetadata = ProviderTrackMetadata.Local(uri(n), key))
    }

    @Test fun sameTagsAndReorderedResultsStillSelectTheTappedFile() {
        val results = (1..3).map(::file)
        val refreshed = results.reversed()
        results.forEachIndexed { i, track ->
            val card = MeloXLegacyUiBridge.track(track).shelfEntry()
            val target = requireNotNull(card.song?.providerTrack?.id)
            val index = selectedTrackIndex(refreshed, target, i)
            assertEquals(2 - i, index)
            assertEquals(uri(i + 1), localPlaybackContentUri(refreshed[index]) { error("unexpected lookup") })
            assertEquals(target, PlaybackTrackIdentity.decode("melox:local:" + target.value))
        }
    }

    @Test fun deletedResultsCannotSelectTheirReplacement() {
        assertEquals(-1, selectedTrackIndex(listOf(file(2)), file(1).id, 0))
        assertEquals(-1, selectedTrackIndex(emptyList(), file(1).id, 5))
    }

    @Test fun preserveTheClickedOccurrenceInRepeatedQueues() {
        val tracks = listOf(file(1), file(2), file(1))
        assertEquals(2, selectedTrackIndex(tracks, file(1).id, 2))
        assertEquals(0, selectedTrackIndex(tracks, file(1).id, 9))
    }

    @Test fun restoredOrMismatchedUriUsesOnlyTheExactFileKey() {
        val track = file(2)
        listOf(ProviderTrackMetadata.Empty, file(3).providerMetadata,
            ProviderTrackMetadata.Local("", track.id.value),
            ProviderTrackMetadata.Local(uri(1), track.id.value)).forEach { metadata ->
            val stale = track.copy(providerMetadata = metadata)
            assertEquals(uri(2), localPlaybackContentUri(stale) { key -> assertEquals(track.id.value, key); uri(2) })
            assertNull(localPlaybackContentUri(stale) { uri(3) })
            assertNull(localPlaybackContentUri(stale) { null })
        }
    }

    @Test fun differentProvidersCannotShareACoverOrAFile() {
        val local = file(1)
        val other = local.copy(id = MusicResourceId(MusicSource.QQMusic, local.id.value))
        assertNotEquals(MeloXLegacyUiBridge.track(local).shelfEntry().id, MeloXLegacyUiBridge.track(other).shelfEntry().id)
        assertNull(localPlaybackContentUri(other) { uri(1) })
        assertEquals(-1, selectedTrackIndex(listOf(other), local.id, 0))
    }

    @Test fun unifiedLocalSearchRetainsAllFilesEvenIfAggregationPrefersOne() {
        val tracks = listOf(file(2), file(1), file(3))
        val result = UnifiedMusicService.SearchResult(tracks, aggregated = TrackAggregation.aggregate(tracks))
        assertEquals(tracks, searchPlaybackResults(MusicSource.Local, result))
        assertEquals(result.aggregated.mapNotNull { it.recommendation?.track },
            searchPlaybackResults(MusicSource.QQMusic, result))
    }
}
