package com.lladlam.melox.core.network

import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class NeteaseFavoriteStateTest {
    @Test fun delayedTapCannotReplaceNewAccount() {
        val old = NeteaseFavoriteOutbox.Intent("old", 7, false)
        assertFalse(NeteaseFavoriteState.begin(old) { false })
        assertNull(NeteaseFavoriteState.cached(7))
        NeteaseFavoriteState.libraryRead("MUSIC_U=new") { 20L }(listOf(7L))
        assertFalse(NeteaseFavoriteState.begin(old))
        assertEquals(true, NeteaseFavoriteState.cached(7))
    }
    @After fun release() = NeteaseFavoriteState.accountChanged()

    @Test fun firstLibraryReadSeedsThePlayerAndTheLatestRequestWins() {
        val first = NeteaseFavoriteState.libraryRead("MUSIC_U=test") { 100L }
        val second = NeteaseFavoriteState.libraryRead("MUSIC_U=test") { 120L }
        second(listOf(1L, 3L))
        first(listOf(2L))
        assertEquals(true, NeteaseFavoriteState.cached(1))
        assertEquals(false, NeteaseFavoriteState.cached(2))
    }

    @Test fun oldLibraryResultCannotCrossLogoutEvenWithSameSessionCookie() {
        val old = NeteaseFavoriteState.libraryRead("MUSIC_U=test") { 100L }
        NeteaseFavoriteState.accountChanged()
        val fresh = NeteaseFavoriteState.libraryRead("MUSIC_U=test") { 101L }
        old(listOf(1L))
        assertNull(NeteaseFavoriteState.cached(1))
        fresh(listOf(2L))
        assertEquals(true, NeteaseFavoriteState.cached(2))
    }

    @Test fun secondWriteFailureRollsBackToWhatActuallySucceeded() {
        val add = NeteaseFavoriteOutbox.Intent("a", 8, true)
        val remove = NeteaseFavoriteOutbox.Intent("a", 8, false)
        NeteaseFavoriteState.begin(add)
        NeteaseFavoriteState.begin(remove)
        NeteaseFavoriteState.finish(add, true)
        assertEquals(false, NeteaseFavoriteState.cached(8))
        NeteaseFavoriteState.finish(remove, false)
        assertEquals(true, NeteaseFavoriteState.cached(8))
    }

    @Test fun staleCloudListsAreOnlyShieldedForABoundedPeriod() {
        val index = com.lladlam.melox.core.music.provider.FavoriteIndex<String>()
            .confirmAt("add", true, 1L).confirmAt("remove", false, 1L)
        val stale = index.mergeCloud(index, setOf("remove", "other"), 500L)
        assertEquals(true, stale.lookup("add"))
        assertEquals(false, stale.lookup("remove"))
        assertEquals(true, stale.lookup("other"))
        val current = stale.mergeCloud(stale, setOf("remove"), 31_000_000_000L)
        assertFalse(current.awaitingCloud)
        assertEquals(false, current.lookup("add"))
        assertEquals(true, current.lookup("remove"))
        assertFalse(index.mergeCloud(index, setOf("add"), 501L).awaitingCloud)
    }

    @Test fun confirmingOneTrackDoesNotMarkAllOtherTracksUnliked() {
        val intent = NeteaseFavoriteOutbox.Intent("account", 1, true)
        NeteaseFavoriteState.begin(intent)
        NeteaseFavoriteState.finish(intent, true)
        assertEquals(true, NeteaseFavoriteState.cached(1))
        assertNull(NeteaseFavoriteState.cached(2))
    }

    @Test fun pendingRemovalStillOverridesACompletedAdd() {
        val add = NeteaseFavoriteOutbox.Intent("account", 42, true)
        val remove = NeteaseFavoriteOutbox.Intent("account", 42, false)
        NeteaseFavoriteState.begin(add)
        NeteaseFavoriteState.finish(add, true)
        NeteaseFavoriteState.begin(remove)
        NeteaseFavoriteState.finish(add, false)
        assertEquals(false, NeteaseFavoriteState.cached(42))
        NeteaseFavoriteState.finish(remove, false)
        assertEquals(true, NeteaseFavoriteState.cached(42))
    }

    @Test fun pendingWriteIsVisibleAndFailureRollsBack() {
        val add = NeteaseFavoriteOutbox.Intent("a", 7, true)
        NeteaseFavoriteState.begin(add)
        assertEquals(true, NeteaseFavoriteState.cached(7))
        NeteaseFavoriteState.finish(add, true)
        val remove = NeteaseFavoriteOutbox.Intent("a", 7, false)
        NeteaseFavoriteState.begin(remove)
        assertEquals(false, NeteaseFavoriteState.cached(7))
        NeteaseFavoriteState.finish(remove, false)
        assertEquals(true, NeteaseFavoriteState.cached(7))
    }

    @Test fun lateWritesCannotReplaceNewerTapsOrCrossAccounts() {
        val add = NeteaseFavoriteOutbox.Intent("a", 8, true)
        val remove = NeteaseFavoriteOutbox.Intent("a", 8, false)
        NeteaseFavoriteState.begin(add)
        NeteaseFavoriteState.begin(remove)
        NeteaseFavoriteState.finish(add, true)
        assertEquals(false, NeteaseFavoriteState.cached(8))
        NeteaseFavoriteState.accountChanged()
        NeteaseFavoriteState.finish(remove, true)
        assertNull(NeteaseFavoriteState.cached(8))
    }
}
