package com.lladlam.melox.playback

import kotlin.math.abs
import org.junit.Assert.*
import org.junit.Test

class AutoMixSeamModelTest {
    private val config = MeloXAutoMixSettings()
    private val duration = 60_000L
    private fun recording(rms: (Long) -> Float) = MeloXAutoMixTrackAnalysis(
        bpm = 120.0, confidence = .9, firstAudibleMs = 0L, lastAudibleMs = duration,
        beatTimesMs = (0L..duration step 500).toList().toLongArray(),
        downbeatTimesMs = longArrayOf(), phraseBoundariesMs = longArrayOf(),
        frames = (0L..duration step 50L).map { t -> MeloXAutoMixFrame(t, rms(t), .3f, .45f, .25f, .1f, .1f) },
    )

    @Test fun fadingOutroBringsIncomingTrackInEarlierAndReverseIntroWaits() {
        val flat = recording { .53f }
        val tail = recording { .53f * ((duration - it) / 7600f).coerceAtMost(1f) }
        val head = recording { .53f * (it / 7600f).coerceAtMost(1f) }
        val plan = MeloXAutoMixPlan(8_000L, 0L, duration - 8000)
        val earlier = AutoMixSeamModel.tune(plan, tail, flat, false, config)
        val later = AutoMixSeamModel.tune(plan, flat, head, false, config)
        assertTrue("bias=${earlier.fadeBias}", earlier.fadeBias > 0)
        assertTrue("bias=${later.fadeBias}", later.fadeBias < 0)
        assertEquals(plan, AutoMixSeamModel.tune(plan, tail, flat, false, config.copy(mode = MeloXAutoMixMode.Fixed)))
        assertEquals(plan, AutoMixSeamModel.tune(plan, tail, flat, false, config.copy(fadeCurve = MeloXAutoMixFadeCurve.Linear)))
        assertEquals(plan, AutoMixSeamModel.tune(plan, tail, flat.copy(frames = emptyList()), false, config))
    }

    @Test fun loopUsesBeatPhaseAndDoesNotMoveTheEndpoint() {
        val audio = recording { if (it < 3700) .3f else .48f }
        val plan = AutoMixContinuity.loop(config, duration, audio)
        val chosen = AutoMixSeamModel.tune(plan, audio, audio, true, config)
        assertEquals(0L, (chosen.outgoingStartMs - chosen.incomingStartMs) % 500L)
        assertEquals(duration, chosen.outgoingStartMs + chosen.durationMs + chosen.outgoingEndOffsetMs)
        assertTrue(chosen.loopCoherence in .25..1.0)
        assertTrue(chosen.durationMs in 2500..6000)
        assertTrue(abs(chosen.fadeBias) <= .18)
    }

    @Test fun quietEdgesSurviveLowConfidenceWithoutOverridingFallbackOrLateStart() {
        val audio = recording { .42f }.copy(confidence = .1, firstAudibleMs = 1300, lastAudibleMs = 58100)
        val plan = requireNotNull(AutoMixContinuity.analyzedFallback(config, duration, audio, audio))
        assertEquals(1220L, plan.incomingStartMs)
        assertEquals(1820L, plan.outgoingEndOffsetMs)
        assertEquals(duration, plan.durationMs + plan.outgoingStartMs + plan.outgoingEndOffsetMs)
        assertEquals(0L, AutoMixContinuity.start(plan, 57_000L, duration, 1f))
        assertNull(AutoMixContinuity.analyzedFallback(config.copy(fallback = MeloXAutoMixFallback.Normal), duration, audio, audio))
        assertNull(AutoMixContinuity.analyzedFallback(config, duration + 25_000L, audio, audio))
    }

    @Test fun allFittedCurvesHaveContinuousMonotoneGains() {
        for (loop in listOf(true, false)) for (rho in listOf(1.0, .55, .25)) for (step in -3..3) {
            fun gains(i: Int) = AutoMixContinuity.gains(i / 500.0, MeloXAutoMixFadeCurve.EqualPower, loop, step * .06, rho)
            var last = gains(0)
            assertEquals(1f, last.outgoing, 1e-5f)
            assertEquals(0f, last.incoming, 1e-5f)
            for (i in 1..500) {
                val next = gains(i)
                assertTrue(last.outgoing - next.outgoing in -1e-6f..0.01f)
                assertTrue(next.incoming - last.incoming in -1e-6f..0.01f)
                assertTrue(next.outgoing + next.incoming >= .9999f)
                last = next
            }
            assertEquals(0f, last.outgoing, 1e-5f)
            assertEquals(1f, last.incoming, 1e-5f)
        }
    }
}
