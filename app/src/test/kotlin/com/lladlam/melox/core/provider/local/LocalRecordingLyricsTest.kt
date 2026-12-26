package com.lladlam.melox.core.provider.local

import com.lladlam.melox.core.lyrics.*
import com.lladlam.melox.ui.player.presentationClockMs
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream

class LocalRecordingLyricsTest {
    private val title = "献给风和蝉鸣"
    private val flac = LocalTrackRecord(
        fileKey = "lossless", contentUri = "content://media/external/audio/media/1",
        displayName = "WOVOP洛天依乐正绫 - $title.flac", title = title,
        artist = "WOVOP/洛天依/乐正绫", album = title, durationMs = 159941,
        mimeType = "audio/flac", sizeBytes = 108918364, lastModifiedMs = 5,
    )
    private val mp3 = flac.copy(
        fileKey = "copy", contentUri = "content://media/external/audio/media/2",
        displayName = "$title - WOVOP、洛天依、乐正绫.mp3", artist = "WOVOP、洛天依、乐正绫",
        durationMs = 159974, mimeType = "audio/mpeg", sizeBytes = 6400000, lastModifiedMs = 8,
    )
    private val ai = mp3.copy(
        fileKey = "alternate", contentUri = "content://media/external/audio/media/3",
        displayName = title + "_AI.mp3", durationMs = 176832,
    )
    private val lrc = """
        [00:00.00]作词 : 甲
        [00:01.00]作曲 : 乙
        [00:02.00]编曲 : 丙
        [00:10.80]第一句
        [00:13.62]第二句
        [00:16.44]第三句
        [00:19.23]第四句
        [00:22.05]第五句
        [00:24.93]第六句
        [00:27.69]第七句
        [02:34.71]尾句
    """.trimIndent()
    private val document = LyricFileParser.parse(lrc)

    // v2.4 front cover followed by a Chinese USLT field, at the observed frame offset.
    private fun mp3Tag(): ByteArray {
        fun DataOutputStream.safe(value: Int) {
            for (bit in 21 downTo 0 step 7) writeByte((value shr bit) and 127)
        }
        val coverBytes = 1433741 - 20
        val body = byteArrayOf(3) + "chi\u0000$lrc".toByteArray()
        val buffer = ByteArrayOutputStream()
        DataOutputStream(buffer).use {
            it.writeBytes("ID3")
            it.writeByte(4)
            it.writeShort(0)
            it.safe(coverBytes + body.size + 20)
            it.writeBytes("APIC")
            it.safe(coverBytes)
            it.writeShort(0)
            it.write(ByteArray(coverBytes))
            it.writeBytes("USLT")
            it.safe(body.size)
            it.writeShort(0)
            it.write(body)
        }
        return buffer.toByteArray()
    }

    @Test fun missingFlacTimelinePrefersMatchingMp3ToStaleNetworkResult() {
        val stale = LyricFileParser.parse("[00:06.00]第六句").copy(source = LyricSource.QQMusic)
        val reads = mutableListOf<String>()
        val resolved = resolveRecordingLyrics(
            flac.copy(cachedLyrics = stale), { listOf(flac, ai, mp3) }, { error("already indexed") },
        ) { record ->
            reads += record.fileKey
            val bytes = if (record.fileKey == mp3.fileKey) mp3Tag()
            else "fLaC".toByteArray() + byteArrayOf(-127, 0, 0, 0)
            EmbeddedLyrics.read(bytes.inputStream())
        }!!
        assertEquals(listOf("lossless", "copy"), reads)
        assertEquals(mp3.fileKey, resolved.fileKey)
        assertEquals(11, resolved.document.lines.size)
        val display = LyricTimelineProcessor.process(resolved.document.forLocalPlayback())
            .arrangeVocals(title, flac.artist, null, true, true)
        assertEquals(10800L, display.lines.first().timeMs)
        val strategy = LyricHighlightStrategy.FirstSyllableOrLineStart
        assertNull(display.highlightedIndex(6000, strategy))
        assertTrue(LyricTimelineProcessor.activeTimedLineIndexes(display, 6000).isEmpty())
        assertNull(display.highlightedIndex(10799, strategy))
        assertEquals(0, display.highlightedIndex(10800, strategy))
        assertEquals(4, display.highlightedIndex(24929, strategy))
        assertEquals(5, display.highlightedIndex(24930, strategy))
        assertEquals(setOf(5), LyricTimelineProcessor.activeTimedLineIndexes(display, 24930))
        assertEquals(6, display.highlightedIndex(27690, strategy))
    }

    @Test fun previewPauseAndTransitionUseProgressClockWithoutAdvancingAnOldAnchor() {
        fun time(now: Long, moving: Boolean = true, incoming: Long? = null, preview: Long? = null) =
            presentationClockMs(6000, 1000, now, flac.durationMs, moving, 1.5f, incoming, preview)
        assertEquals(6000L, time(1000))
        assertEquals(6300L, time(1200))
        assertEquals(6000L, time(20000, moving = false))
        assertEquals(24930L, time(1000, preview = 24930))
        assertEquals(6000L, time(1000, incoming = 6000, preview = 24930))
        assertTrue(time(20000) < 10800)
        assertEquals(6000L, time(500))
    }

    @Test fun rejectsOtherEditAndUnknownOrIncompatibleMetadata() {
        assertTrue(flac.sameRecordingAs(mp3))
        assertTrue(flac.sameRecordingAs(mp3.copy(artist = "乐正绫、洛天依、WOVOP")))
        assertFalse(flac.sameRecordingAs(flac))
        assertFalse(flac.sameRecordingAs(ai))
        assertFalse(flac.sameRecordingAs(ai.copy(durationMs = flac.durationMs)))
        assertFalse(flac.sameRecordingAs(mp3.copy(title = "$title (Live)")))
        assertFalse(flac.sameRecordingAs(mp3.copy(artist = "其他人")))
        assertFalse(flac.sameRecordingAs(mp3.copy(album = "演唱会")))
        assertFalse(flac.sameRecordingAs(mp3.copy(durationMs = 0)))
        assertFalse(flac.sameRecordingAs(mp3.copy(durationMs = flac.durationMs + 201)))
        assertFalse(flac.copy(artist = "未知歌手").sameRecordingAs(mp3.copy(artist = "未知歌手")))
    }

    @Test fun fileOwnedLyricsAlwaysWinAndDoNotQueryOtherTracks() {
        val record = flac.copy(cachedLyrics = document)
        val result = resolveRecordingLyrics(record, { error("library") }, { error("query") }) { error("read") }
        assertSame(document, result!!.document)
        assertEquals(record.fileKey, result.fileKey)
        val embedded = resolveRecordingLyrics(flac, { error("library") }, { error("query") }) { document }
        assertSame(document, embedded!!.document)
        assertNull(flac.cachedLyrics)
    }

    @Test fun newMediaStoreEntryCanSupplyTimingWithoutRescanningOrCopyingRemoteData() {
        val cachedRemote = mp3.copy(cachedLyrics = document.copy(source = LyricSource.Netease))
        val result = resolveRecordingLyrics(flac, { listOf(flac, ai) }, { listOf(cachedRemote) }) {
            if (it.fileKey == mp3.fileKey) document else null
        }
        assertSame(document, result!!.document)
        val absent = resolveRecordingLyrics(flac, { listOf(cachedRemote) }, { listOf(cachedRemote) }) { null }
        assertNull(absent)
        assertNull(flac.cachedLyrics)
    }

    @Test fun corruptAndPlainTextSourcesDoNotBecomeTheOtherFilesClock() {
        for (candidate in listOf(
            LyricFileParser.parse("plain text\nanother line"),
            LyricFileParser.parse("[00:01.00]一\n[00:02.00]二\n[03:50.00]三"),
            LyricFileParser.parse("[00:01.00]一\n[00:02.00]二\n[00:02.30]三"),
        )) {
            val result = resolveRecordingLyrics(flac, { listOf(mp3.copy(cachedLyrics = candidate)) }, { emptyList() }) { null }
            assertNull(result)
        }
    }

    @Test fun strippingIntroCreditsNeverDiscardsALeadOrChangesTheSavedDocument() {
        assertEquals(8, document.forLocalPlayback().lines.size)
        assertEquals(11, document.lines.size)
        val early = LyricFileParser.parse("[00:00.00]作曲 : 甲\n[00:02.00]开唱")
        assertSame(early, early.forLocalPlayback())
        val authored = document.copy(lines = document.lines.map { line ->
            line.copy(syllables = listOf(LyricSyllable(line.text, line.timeMs, line.timeMs + 400L)))
        })
        assertSame(authored, authored.forLocalPlayback())
    }
}
