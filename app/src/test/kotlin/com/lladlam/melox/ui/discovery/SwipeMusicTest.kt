package com.lladlam.melox.ui.discovery

import com.lladlam.melox.core.music.model.*
import com.lladlam.melox.ui.settings.normalizedTabOrder
import java.time.LocalDateTime
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class SwipeMusicTest {
    private val local = SourceId.fromBuiltIn(MusicSource.Local)
    private fun track(index: Int, source: MusicSource = MusicSource.Local) =
        MusicTrack(MusicResourceId(source, index.toString()), "歌曲 $index", emptyList())

    private fun named(id: Int, name: String) = track(id).copy(artists = listOf(MusicArtistRef(name = name)))

    @Test fun exploreRanksNewArtistThenNewSongThenAlreadyHeard() {
        val heard = named(1, "Artist")
        val another = named(2, "artist")
        val fresh = named(3, "新歌手")
        repeat(10) { seed ->
            val result = swipeSelection(listOf(heard, another, fresh), local, random = Random(seed),
                mode = SwipeMode.Explore, history = listOf(heard))
            assertEquals(listOf(fresh, another, heard), result)
        }
    }

    @Test fun mixSpreadsArtistsAndStillAllowsSmallLibraries() {
        val list = (1..10).map { named(it, if (it % 2 == 1) "A" else "B") }
        repeat(10) { seed ->
            val mixed = swipeSelection(list, local, random = Random(seed))
            assertEquals(list.toSet(), mixed.toSet())
            assertTrue(mixed.zipWithNext().all { (a, b) -> a.artistText != b.artistText })
        }
        assertEquals(1, swipeSelection(list.take(1), local, current = list.first().id).size)
    }

    @Test fun refreshDoesNotReselectTheLiveSongWhenItHasOtherChoices() {
        val songs = listOf(track(2), track(3), track(4))
        val old = songs.mapTo(hashSetOf()) { it.id }
        for (current in songs) {
            val result = swipeSelection(songs, local, previous = old, current = current.id)
            assertNotEquals(current, result.first())
            assertEquals(current, result.last())
        }
    }

    @Test fun snoozeAppliesToAllModesAndExpiresAtThirtyDays() {
        val start = 1700000000000L
        val song = track(42)
        val mute = SnoozedSong.from(song, start)
        assertEquals(30, mute.daysLeft(start))
        assertEquals(1, mute.daysLeft(start + DAY_MS * 30 - 1))
        assertEquals(0, mute.daysLeft(start + DAY_MS * 30))
        val json = SwipePreferences.encode(listOf(mute, mute))
        assertEquals(listOf(mute), SwipePreferences.decode(json, start))
        assertTrue(SwipePreferences.decode(json, start + DAY_MS * 30).isEmpty())
        assertTrue(SwipePreferences.decode("[bad json", start).isEmpty())
        SwipeMode.entries.forEach { mode ->
            val input = listOf(song, track(43))
            assertEquals(listOf(track(43)), swipeSelection(input, local, mode = mode,
                history = input, excluded = setOf(mute.key)))
        }
    }

    @Test fun pausesDoNotPersistMediaLocationsAndNewerPausesWin() {
        val id = "content://music/test?token=private"
        val song = track(8).copy(id = MusicResourceId(local, id), artworkUrl = id)
        val old = SnoozedSong.from(song, 10)
        val updated = SnoozedSong.from(song, 40)
        val json = SwipePreferences.encode(listOf(old, updated))
        assertFalse(json.contains("private"))
        assertEquals(listOf(updated), SwipePreferences.decode(json, 50))
    }

    @Test fun pausedTracksCannotReenterFromPreviousBatch() {
        val song = track(1)
        val blocked = SnoozedSong.from(song, 0)
        assertTrue(swipeSelection(listOf(song), local, previous = setOf(song.id), excluded = setOf(blocked.key)).isEmpty())
        assertEquals(listOf(song), swipeSelection(listOf(song), local))
    }

    @Test fun greetingsRespectTimeAndMidnight() {
        val day = LocalDateTime.of(2026, 12, 31, 0, 0)
        val times = listOf(0, 5, 7, 11, 12, 13, 14, 17, 19)
        val entries = times.map { dailyGreeting(day.withHour(it)) }
        assertEquals(times.size, entries.map { it.salutation }.distinct().size)
        assertEquals(1, entries.map { it.verse }.distinct().size)
        assertEquals("正午好", dailyGreeting(day.withHour(12)).salutation)
        assertEquals(31, (0L..30L).map { dailyGreeting(day.plusDays(it)).verse }.distinct().size)
        assertNotEquals(dailyGreeting(day.withHour(23)).verse, dailyGreeting(day.plusDays(1)).verse)
        assertEquals(dailyGreeting(day), dailyGreeting(day.withHour(23)))
    }

    @Test fun sourceFilterRespectsModeEvenWithSameResourceIds() {
        val input = listOf(track(1), track(1), track(1, MusicSource.QQMusic),
            track(2).copy(availability = TrackAvailability.Unavailable),
            track(3).copy(availability = TrackAvailability.CopyrightRestricted),
            track(4).copy(availability = TrackAvailability.RegionRestricted), track(5).copy(title = " "))
        assertEquals(listOf(track(1)), swipeSelection(input, local))
        assertEquals(listOf(track(1, MusicSource.QQMusic)), swipeSelection(input, SourceId.fromBuiltIn(MusicSource.QQMusic)))
        assertTrue(swipeSelection(input, SourceId.fromBuiltIn(MusicSource.Netease)).isEmpty())
        assertTrue(swipeSelection(emptyList(), local).isEmpty())
    }

    @Test fun changingBatchPrefersUnheardSongsAndBoundsQueue() {
        val input = (1..120).map { track(it) }
        val played = input.take(48).mapTo(hashSetOf()) { it.id }
        val songs = swipeSelection(input, local, played, Random(13))
        assertEquals(48, songs.size)
        assertEquals(48, songs.map { it.id }.distinct().size)
        assertTrue(songs.none { it.id in played })
        assertEquals(3, swipeSelection(input.take(3), local, played).size)
    }

    @Test fun newTabKeepsCustomOrderAndDoesNotDuplicateOnRestore() {
        val old = listOf("Explore", "Home", "Library", "Settings", "History", "Cloud", "Podcasts", "Downloads")
        val upgraded = normalizedTabOrder(old.joinToString(","))
        assertEquals(old, upgraded - "Swipe")
        assertEquals("Swipe", upgraded[2])
        val custom = normalizedTabOrder("History,Home,Swipe,Swipe,Settings,Library")
        assertEquals(listOf("History", "Home", "Swipe", "Settings", "Library"), custom.take(5))
        assertEquals(custom, normalizedTabOrder(custom.joinToString(",")))
    }
}
