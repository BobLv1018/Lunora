package com.lladlam.melox.playback

import com.lladlam.melox.core.music.model.AudioQualityTier
import com.lladlam.melox.core.provider.lxuser.lxStream
import org.junit.Assert.*
import org.junit.Test

class StreamRetryTest {
    @Test fun formsPreserveApprovedPlaybackHeaders() {
        val url = "https://test.example/a.mp3?key=1%2B2"
        assertEquals(url, lxStream("  $url  ")?.url)
        assertEquals(url, lxStream(mapOf("data" to url))?.url)
        val headers = mapOf("referer" to "https://test.example/", "Origin" to "x\r\nInjected: 1",
            "Cookie" to "fake", "RANGE" to "bytes=1-2", "User-Agent" to "Audio")
        val audio = lxStream(mapOf("data" to mapOf("url" to url.substringAfter("https:"), "header" to headers)))
        assertEquals(url, audio?.url)
        assertEquals(mapOf("Referer" to "https://test.example/", "User-Agent" to "Audio"), audio?.headers)
        assertNull(lxStream("https://user:pass@test.example/a.mp3"))
        assertNull(lxStream("file:///tmp/a"))
        assertNull(lxStream(mapOf("url" to "null")))
    }

    @Test fun refreshBeforeFallingBackWithinTheSameSource() {
        for (tier in AudioQualityTier.entries) {
            assertEquals(tier, retryTier(tier, 1))
            assertTrue(retryTier(tier, 2).ordinal <= tier.ordinal)
        }
        assertEquals(AudioQualityTier.High, retryTier(AudioQualityTier.Lossless, 2))
        assertEquals(AudioQualityTier.Standard, retryTier(AudioQualityTier.High, 2))
    }
}
