package com.lladlam.melox.playback

import androidx.media3.common.Player
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt
import org.junit.Assert.*
import org.junit.Test

class AutoMixContinuityTest {
    private val smart = MeloXAutoMixSettings()
    private val fixed = smart.copy(mode = MeloXAutoMixMode.Fixed, fixedDurationMs = 8_000L)

    @Test fun repeatGoesToSelfRegardlessOfManualSkipDestination() {
        for (index in 0..3) {
            assertEquals(index, autoMixTarget(index, 4, Player.REPEAT_MODE_ONE, (index + 1) % 4, true))
            assertNull(autoMixTarget(index, 4, Player.REPEAT_MODE_ONE, (index + 1) % 4, false))
        }
        assertEquals(0, autoMixTarget(0, 1, Player.REPEAT_MODE_ONE, -1, true))
        assertEquals(0, autoMixTarget(0, 1, Player.REPEAT_MODE_ALL, -1, true))
        assertNull(autoMixTarget(0, 1, Player.REPEAT_MODE_OFF, -1, true))
    }

    @Test fun wrapsListsAndUsesTheActualNextEntry() {
        assertEquals(0, autoMixTarget(4, 5, Player.REPEAT_MODE_ALL, -1, true))
        assertEquals(3, autoMixTarget(1, 5, Player.REPEAT_MODE_OFF, 3, true))
        assertNull(autoMixTarget(4, 5, Player.REPEAT_MODE_OFF, -1, true))
        assertNull(autoMixTarget(-1, 0, Player.REPEAT_MODE_ONE, -1, true))
    }

    private fun measured() = MeloXAutoMixTrackAnalysis(
        bpm = 120.0, confidence = .87, firstAudibleMs = 800, lastAudibleMs = 178_200,
        beatTimesMs = (900L..178_200L step 500L).toList().toLongArray(),
        downbeatTimesMs = longArrayOf(), phraseBoundariesMs = longArrayOf(), frames = emptyList(),
    )

    @Test fun trimsSilenceAndMatchesBeatPhaseWithoutCuttingVerses() {
        val plan = AutoMixContinuity.loop(smart.copy(tailCutBars = 8), 180_000, measured())
        assertEquals(720L, plan.incomingStartMs)
        assertEquals(1720L, plan.outgoingEndOffsetMs)
        assertEquals(180_000L, plan.outgoingStartMs + plan.durationMs + plan.outgoingEndOffsetMs)
        assertTrue(plan.durationMs in 3750L..4250L)
        assertEquals(0L, (plan.outgoingStartMs - plan.incomingStartMs) % 500L)
        assertEquals(1f, plan.outgoingEndRate, 0f)
        assertEquals(1f, plan.incomingStartRate, 0f)
        assertEquals(0L, AutoMixContinuity.loop(smart.copy(skipQuietOpening = false), 180_000, measured()).incomingStartMs)
    }

    @Test fun unknownOrUnreliableTempoUsesShortLoopAndFixedModeKeepsTheIntro() {
        assertEquals(3_000L, AutoMixContinuity.loop(smart, 180_000).durationMs)
        assertEquals(3_000L, AutoMixContinuity.loop(smart, 180_000, measured().copy(confidence = .1)).durationMs)
        val plan = AutoMixContinuity.loop(fixed, 180_000, measured())
        assertEquals(8_000L, plan.durationMs)
        assertEquals(0L, plan.incomingStartMs)
        assertEquals(0L, plan.outgoingEndOffsetMs)
        assertFalse(AutoMixContinuity.loop(smart.copy(mixLoops = false), 180_000).performsTransition)
    }

    @Test fun veryShortMediaAndLatePreloadStayWithNativePlayback() {
        for (duration in listOf(-1L, 0L, 1_000L, 5_999L)) {
            assertFalse(AutoMixContinuity.loop(smart, duration).performsTransition)
            assertFalse(AutoMixContinuity.between(smart, 180_000, duration, null).performsTransition)
        }
        val plan = AutoMixContinuity.loop(fixed, 8_000L)
        assertEquals(2_000L, plan.durationMs)
        assertEquals(0L, AutoMixContinuity.start(plan, 5_999, 8000, 1f))
        assertEquals(1_760L, AutoMixContinuity.start(plan, 6_000, 8000, 2f))
        assertEquals(0L, AutoMixContinuity.start(plan, 7_500, 8000, 1f))
    }

    @Test fun betweenTracksRespectsFallbackAndIncomingDuration() {
        val candidate = AutoMixContinuity.between(fixed, 180_000, 15_000, null)
        assertEquals(5_000L, candidate.durationMs)
        assertEquals(175_000L, candidate.outgoingStartMs)
        assertFalse(AutoMixContinuity.between(smart.copy(fallback = MeloXAutoMixFallback.Normal),
            180_000, 180_000, null).performsTransition)
        val unsafe = MeloXAutoMixPlan(12000, 60_000, 160_000, usedSmartAnalysis = true)
        assertEquals(0L, AutoMixContinuity.between(smart, 180_000, 32_000, unsafe).incomingStartMs)
    }

    @Test fun silentDecoderCannotPullDownOutgoingGain() {
        assertEquals(0.0, AutoMixContinuity.progress(0.0, 420, 0, 3000), 0.0)
        assertEquals(.4, AutoMixContinuity.progress(.4, 550, 300, 3000), 0.0)
        assertEquals(1.0, AutoMixContinuity.progress(.9, 3000, 2840, 3000), 0.0)
    }

    @Test fun differentSongsKeepEnergyThroughOverlapWithDelayedDecoder() {
        val plan = AutoMixContinuity.between(smart, 180000, 120000, null)
        val length = AutoMixContinuity.start(plan, plan.outgoingStartMs, 180000L, 1f)
        assertTrue(length > 0L)
        var progress = 0.0
        var t = 0L
        while (t <= length + 40L) {
            progress = AutoMixContinuity.progress(progress, t, (t - 100).coerceAtLeast(0), length)
            val gain = AutoMixContinuity.gains(progress, MeloXAutoMixFadeCurve.EqualPower, false)
            var energy = 0.0
            repeat(960) { i ->
                val seconds = t / 1000.0 + i / 48000.0
                val a = if (t >= length) 0.0 else sin(2 * PI * 350 * seconds)
                val b = if (t < 100) 0.0 else sin(2 * PI * 550 * (seconds - .1))
                val sample = .6 * (a * gain.outgoing + b * gain.incoming)
                assertTrue(abs(sample) < 1.0)
                energy += sample * sample
            }
            assertEquals(.6 / sqrt(2.0), sqrt(energy / 960), .001)
            t += 20L
        }
        assertEquals(1.0, progress, 0.0)
    }

    @Test fun offlinePcmLoopMaintainsLevelAndContinuityAtHandoff() {
        // Render correlated PCM with decoder startup latency and the service's 20 ms gain cadence.
        for (hz in listOf(44_100, 48_000)) for (curve in MeloXAutoMixFadeCurve.entries) {
            var previous = 0.0
            var progress = 0.0
            var maximumStep = 0.0
            var minimumRms = 1.0
            var peak = 0.0
            for (tick in 0..155) {
                val ms = tick * 20L
                progress = AutoMixContinuity.progress(progress, ms, (ms - 80L).coerceAtLeast(0), 3000L)
                val gains = AutoMixContinuity.gains(progress, curve, true)
                var energy = 0.0
                for (i in 0 until hz / 50) {
                    val t = ms / 1000.0 + i.toDouble() / hz
                    val out = if (ms < 3000) sin(2 * PI * 450 * t) else 0.0
                    val incoming = if (ms < 80) 0.0 else sin(2 * PI * 450 * (t - .08))
                    val sample = out * gains.outgoing + incoming * gains.incoming
                    energy += sample * sample
                    peak = maxOf(peak, abs(sample))
                    maximumStep = maxOf(maximumStep, abs(sample - previous))
                    previous = sample
                }
                minimumRms = minOf(minimumRms, sqrt(energy / (hz / 50)))
            }
            assertTrue("silent window: $minimumRms", minimumRms > .70)
            assertTrue("clipping: $peak", peak <= 1.00001)
            assertTrue("seam spike: $maximumStep", maximumStep < .065)
            assertEquals(1.0, progress, 0.0)
        }
    }
}
