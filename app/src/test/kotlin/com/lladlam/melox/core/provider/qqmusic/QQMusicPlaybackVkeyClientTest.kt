package com.lladlam.melox.core.provider.qqmusic

import com.lladlam.melox.core.music.model.AudioQualityTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QQMusicPlaybackVkeyClientTest {
    @Test fun trackDetailsMatchRequestedEdition() {
        val direct = org.json.JSONObject("""{"track_info":{"song_mid":"a","file":{"media_mid":"file1"}}}""")
        assertEquals("file1", qqTrackFileMid(direct, "a"))
        assertEquals(null, qqTrackFileMid(direct, "b"))
        val list = org.json.JSONObject("""{"tracks":[{"mid":"b","mediaMid":"other"},{"trackInfo":{"mid":"a","mediaMid":"new"}}]}""")
        assertEquals("new", qqTrackFileMid(list, "a"))
    }

    @Test fun retryOnlyForMissingFiles() {
        assertTrue(shouldRefreshQQFile(Result.success(null)))
        assertTrue(shouldRefreshQQFile(Result.failure(QQVkeyBusinessException(104004))))
        assertTrue(!shouldRefreshQQFile(Result.failure(QQVkeyBusinessException(104003))))
        assertTrue(!shouldRefreshQQFile(Result.failure(java.io.IOException())))
    }

    @Test fun requiresExplicitMembershipFlag() {
        assertTrue(qqHasMembership(org.json.JSONObject("""{"vip":{"isvip":1}}""")))
        assertTrue(!qqHasMembership(org.json.JSONObject("""{"vip":{"isvip":0,"level":5}}""")))
        assertTrue(!qqHasMembership(org.json.JSONObject()))
    }

    @Test
    fun usesMediaMidDirectlyWhenAvailable() {
        val candidate = QQPlaybackCandidate(
            prefix = "F000",
            extension = ".flac",
            actualTier = AudioQualityTier.Lossless,
        )
        assertEquals(
            "F000MEDIA123.flac",
            candidate.fileName(songMid = "SONG123", mediaMid = "MEDIA123"),
        )
    }

    @Test
    fun duplicatesSongMidOnlyWhenMediaMidIsMissing() {
        val candidate = QQPlaybackCandidate(
            prefix = "M800",
            extension = ".mp3",
            actualTier = AudioQualityTier.High,
        )
        assertEquals(
            "M800SONG123SONG123.mp3",
            candidate.fileName(songMid = "SONG123", mediaMid = null),
        )
    }

    @Test
    fun losslessFallsBackWithoutPretendingTheTierStayedLossless() {
        val candidates = AudioQualityTier.Lossless.qqPlaybackCandidates()
        assertEquals(
            listOf(AudioQualityTier.Lossless, AudioQualityTier.High, AudioQualityTier.Standard),
            candidates.map(QQPlaybackCandidate::actualTier),
        )
        assertEquals(listOf("F000", "M800", "M500"), candidates.map(QQPlaybackCandidate::prefix))
    }

    @Test
    fun masterStartsWithRealMasterFileCode() {
        val candidates = AudioQualityTier.Master.qqPlaybackCandidates()
        assertEquals("AI00", candidates.first().prefix)
        assertEquals(AudioQualityTier.Master, candidates.first().actualTier)
    }

    @Test
    fun vkeyNoPermissionCodeIsReportedHonestly() {
        val message = qqVkeyBusinessReason(104003)
        assertTrue(message.contains("没有该音源的播放权限"))
        assertTrue(message.contains("104003"))
    }

    @Test
    fun noPermissionBeatsGenericVkeyFailureInFinalReason() {
        val reason = linkedSetOf(104004, 104003).qqVkeyFinalReason().orEmpty()
        assertTrue(reason.contains("104003"))
    }

    @Test
    fun deviceRestrictionHasHighestPriority() {
        val reason = linkedSetOf(104003, 104013).qqVkeyFinalReason().orEmpty()
        assertTrue(reason.contains("104013"))
    }
}
