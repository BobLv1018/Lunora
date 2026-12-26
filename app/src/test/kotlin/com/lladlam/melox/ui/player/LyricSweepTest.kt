package com.lladlam.melox.ui.player

import com.lladlam.melox.core.music.model.MusicResourceId
import com.lladlam.melox.core.music.model.MusicSource
import org.junit.Assert.*
import org.junit.Test

class LyricSweepTest {
    private val a = SweepCell(0, 0f, 24f, 100f, 300f, 1, 1, false)
    private val b = SweepCell(0, 26f, 43f, 340f, 500f, 5, 1, true)

    @Test fun holdBetweenSyllablesWithoutResettingAtWordBoundary() {
        val run = sweepLayout(listOf(a,b), 18f).single()
        run.sample(0f)
        assertEquals(a.left, run.edge, 0f)
        run.sample(300f)
        val left = run.solid
        val right = run.edge
        assertTrue(right > left)
        run.sample(330f)
        assertEquals(left, run.solid, 0f)
        assertEquals(right, run.edge, 0f)
        run.sample(500f)
        assertEquals(b.right, run.solid, 0f)
    }

    @Test fun separateRunsForWrapRestAndConcurrentVoices() {
        for (other in listOf(b.copy(row = 1), b.copy(start = 421f), b.copy(start = 224f),
            b.copy(left = -1f), b.copy(end = 290f))) {
            assertEquals(2, sweepLayout(listOf(a,other), 20f).size)
        }
        assertTrue(sweepLayout(emptyList(), 20f).isEmpty())
    }

    @Test fun opticalEdgesRemainMonotoneAtMaximumFeatherAndAfterSeek() {
        val cells = List(96) { i ->
            val start = i * 135f
            SweepCell(0, i * 10f, i*10f + 10, start, start + 145f, i%8+1, i%5+1, i%2==1)
        }
        val run = sweepLayout(cells, 210f).single()
        for (iteration in 0..3) {
            var left = Float.NEGATIVE_INFINITY
            var right = Float.NEGATIVE_INFINITY
            for (ms in 0..14000 step 7) {
                run.sample(ms.toFloat())
                assertTrue(run.solid >= left && run.edge >= right)
                assertTrue(run.solid < run.edge)
                left = run.solid
                right = run.edge
            }
            assertEquals(cells.last().right, run.solid, 0f)
        }
    }

    @Test fun allFourFeatherProfilesAndZeroDuration() {
        assertEquals(1f, featherRatio(true,b), 0f)
        assertEquals(.5f, featherRatio(false,a), 0f)
        assertEquals(.25f, featherRatio(false,b), 0f)
        assertEquals(.12f, featherRatio(false,b.copy(insideWord=false)), 0f)
        val instant = sweepLayout(listOf(a.copy(end=a.start)), 0f).single()
        instant.sample(a.start)
        assertEquals(a.right, instant.solid, 0f)
    }

    @Test fun longNoteGroupingAndChants() {
        assertTrue("aÉ한글".all { it.groupAsWord() })
        assertFalse('风'.groupAsWord())
        assertTrue(rhythmicOffsets("Eh-eh-eh").all { it })
        assertTrue(rhythmicOffsets("오-오-오-오").all { it })
        assertFalse(rhythmicOffsets("re-enter").any { it })
        assertFalse(rhythmicOffsets("中文 日文").any { it })
    }

    @Test fun liftIsTimeBasedAndReturnsOnSeek() {
        assertEquals(0f, sungLift(-20f), 0f)
        assertTrue(sungLift(180f) in .5f.. .9f)
        assertEquals(1f, sungLift(1250f), 0f)
        assertEquals(0f, sungLift(0f), 0f)
    }

    @Test fun framePacingRespectsDeviceAndUserCaps() {
        assertEquals(90, lyricFrameLimit(90, false,true,false))
        assertEquals(120, lyricFrameLimit(144, false,true,false))
        assertEquals(60, lyricFrameLimit(120, false,false,false))
        assertEquals(30, lyricFrameLimit(120, true,true,false))
        assertEquals(30, lyricFrameLimit(120, false,true,true))
    }

    @Test fun overrideOnlyAppliesToSpecificProviderAndTrack() {
        val qq = MusicResourceId(MusicSource.QQMusic, "52")
        val netease = MusicResourceId(MusicSource.Netease, "52")
        assertNotEquals(songSourceKey(qq),songSourceKey(netease))
        assertNotEquals(qq.songTimingKey(), netease.songTimingKey())
        assertNotEquals(songSourceKey(qq), songSourceKey(MusicResourceId(MusicSource.QQMusic, "53")))
        assertEquals("local:52", MusicResourceId(MusicSource.Local, "52").songTimingKey())
        assertEquals("52", MusicResourceId(MusicSource.Bilibili, "52").songTimingKey())
        assertEquals("Auto",resolveSongLookup("Auto",false,"Current"))
        assertEquals("Netease",resolveSongLookup("Netease",true,"QQMusic"))
        assertEquals("QQMusic",resolveSongLookup("",true,"QQMusic"))
        assertNull(resolveSongLookup("",false,"QQMusic"))
        assertNull(resolveSongLookup("invalid",false,"QQMusic"))
    }
}
