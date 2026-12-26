package com.lladlam.melox.ui.discovery

import org.junit.Assert.assertEquals
import org.junit.Test

class LaunchWarmupTest {
    private fun almostReady() = WelcomeAvatarState(true).apply {
        profile = WelcomeProfile("test", "portrait")
        preparation.apply {
            ui = true
            glass = true
            library = true
            playback = true
        }
    }

    @Test fun unregisteredOrDisposedHomeIsNotAnEmptyReadyHome() {
        val state = almostReady()
        assertEquals(false, state.progress("portrait", true).settled)
        assertEquals("正在准备首页推荐", state.progress("portrait", true).label)
        state.preparation.home = HomeLaunchState.Ready
        assertEquals(true, state.progress("portrait", false).settled)
        state.preparation.home = HomeLaunchState.Waiting
        assertEquals(false, state.progress("portrait", true).settled)
    }

    @Test fun coversAndAvatarMustFinishBeforeReady() {
        val state = almostReady()
        val first = LaunchCover("art")
        val second = LaunchCover("art") // Same URL, different request size / cache key.
        state.preparation.apply {
            home = HomeLaunchState.Ready
            covers.addAll(listOf(first, second))
        }
        first.loaded = true
        val pending = state.progress("portrait", true)
        assertEquals(false, pending.settled)
        assertEquals("正在加载首页封面", pending.label)
        assertEquals(true, "封面 1/2" in pending.summary)
        second.loaded = true
        assertEquals(false, state.progress(null, true).settled)
        val ready = state.progress("portrait", true)
        assertEquals(1f, ready.fraction)
        assertEquals("准备就绪", ready.label)
        assertEquals(true, "封面 2/2" in ready.summary)
    }

    @Test fun cacheHitsStillDisplayCoverStageBeforeReady() {
        val state = almostReady()
        state.preparation.apply {
            covers.add(LaunchCover("cached").apply { loaded = true })
            home = HomeLaunchState.Ready
        }
        val before = state.progress("portrait", false)
        assertEquals(true, before.coverStage)
        assertEquals("正在加载首页封面", before.label)
        assertEquals(false, before.settled)
        assertEquals(true, before.fraction < 1f)
        assertEquals("准备就绪", state.progress("portrait", true).label)
    }

    @Test fun oldPainterCannotFinishReplacementRequest() {
        val state = almostReady()
        val old = LaunchCover("old")
        val current = LaunchCover("new")
        state.preparation.apply {
            home = HomeLaunchState.Ready
            covers.add(old)
            covers.remove(old)
            covers.add(current)
        }
        old.loaded = true
        assertEquals(false, state.progress("portrait", true).settled)
        current.loaded = true
        assertEquals(true, state.progress("portrait", true).settled)
    }

    @Test fun failedArtworkWaitsForTheOthersAndNeverReportsFullSuccess() {
        val state = almostReady()
        val pending = LaunchCover("slow")
        state.preparation.apply {
            home = HomeLaunchState.Ready
            covers.add(LaunchCover("missing").apply { loaded = false })
            covers.add(pending)
        }
        assertEquals(false, state.progress("portrait", true).settled)
        pending.loaded = true
        val status = state.progress("portrait", true)
        assertEquals(true, status.settled)
        assertEquals(true, status.fraction < 1f)
        assertEquals("部分内容稍后加载", status.label)
        assertEquals(true, "封面 1/2" in status.summary)
    }

    @Test fun unavailableFeedDoesNotMasqueradeAsReady() {
        val state = almostReady()
        state.preparation.home = HomeLaunchState.Unavailable
        assertEquals("部分内容稍后加载", state.progress("portrait", false).label)
        assertEquals(true, state.progress("portrait", false).fraction < 1f)
    }

    @Test fun nonHomeStartDoesNotWaitForUncomposedArtwork() {
        val state = almostReady()
        state.preparation.homeRequired = false
        assertEquals("准备就绪", state.progress("portrait", false).label)
        assertEquals(false, "首页" in state.progress("portrait", false).summary)
    }

    @Test fun homeQuickOriginMustMatchTheClickedCard() {
        assertEquals("home_feature_热歌榜", quickListOrigin("热歌榜", "home_feature_热歌榜"))
        assertEquals("home_quick_热歌榜", quickListOrigin("热歌榜", "home_quick_热歌榜"))
        assertEquals("home_quick_每日推荐", quickListOrigin("每日推荐", "home_feature_热歌榜"))
        assertEquals("home_quick_探索漫游", quickListOrigin("探索漫游", null))
    }

    @Test fun readyHomeLeavesAfterReadingTime() {
        assertEquals(3_000L, welcomeWaitMillis(0L, true))
        assertEquals(1_800L, welcomeWaitMillis(1_200L, true))
        assertEquals(0L, welcomeWaitMillis(3_000L, true))
        assertEquals(4_400L, welcomeWaitMillis(-100L, false))
    }

    @Test fun loadingDoesNotRestartTheClockWhenTheHomeBecomesReady() {
        assertEquals(2_200L, welcomeWaitMillis(2_200L, false))
        assertEquals(800L, welcomeWaitMillis(2_200L, true))
        assertEquals(0L, welcomeWaitMillis(3_700L, true))
    }

    @Test fun readyImmediatelyAndLongerOptionsShareOneDeadline() {
        assertEquals(0L, welcomeWaitMillis(30L, true, 0))
        assertEquals(4_370L, welcomeWaitMillis(30L, false, 0))
        assertEquals(600L, welcomeWaitMillis(4_400L, true, 5))
        assertEquals(600L, welcomeWaitMillis(4_400L, false, 5))
        assertEquals(0L, welcomeWaitMillis(5_000L, false, 5))
        assertEquals(0L, welcomeWaitMillis(100L, true, -1))
        assertEquals(5_000L, welcomeWaitMillis(0L, true, Int.MAX_VALUE))
    }

    @Test fun missingArtworkCannotBlockLaunchForever() {
        assertEquals(1L, welcomeWaitMillis(4_399L, false))
        assertEquals(0L, welcomeWaitMillis(4_400L, false))
        assertEquals(0L, welcomeWaitMillis(10_000L, false))
    }
}
