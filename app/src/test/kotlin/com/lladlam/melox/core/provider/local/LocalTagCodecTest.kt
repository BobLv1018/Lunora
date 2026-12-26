package com.lladlam.melox.core.provider.local

import com.lladlam.melox.core.account.InMemorySharedPreferences
import com.lladlam.melox.core.lyrics.*
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.RandomAccessFile
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LocalTagCodecTest {
    @get:Rule val dir = TemporaryFolder()
    private val payload = LocalMetadataPayload("Song • 音符", "Artist", "Album", "Group", "Pop", "2026",
        "[00:01.123]早上好\n[00:09.400]Test", byteArrayOf(-1, -40, 1, -1, -39), 16, 16)
    private fun bytes(write: DataOutputStream.() -> Unit) = ByteArrayOutputStream().also { bytes ->
        DataOutputStream(bytes).use { it.write() }
    }.toByteArray()
    private val audio = ByteArray(512_091) { (it * 31).toByte() }
    private val mp3 = byteArrayOf(-1, -5, -112, 64) + audio
    private val flacFrames = byteArrayOf(-1, -8, 80, 12) + audio

    private fun id3(version: Int) = bytes {
        writeBytes("ID3")
        writeByte(version)
        writeShort(0)
        writeInt(19)
        writeBytes("PRIV")
        writeInt(9)
        writeShort(0)
        writeBytes("unrelated")
        write(mp3)
    }

    private fun flac() = bytes {
        writeBytes("fLaC")
        writeInt(34)
        write(ByteArray(34))
        val comments = bytes {
            writeInt(0)
            writeInt(Integer.reverseBytes(2))
            for (s in listOf("RATING=5", "TITLE=old")) {
                writeInt(Integer.reverseBytes(s.length))
                writeBytes(s)
            }
        }
        writeInt(0x84000000.toInt() or comments.size)
        write(comments)
        write(flacFrames)
    }

    private fun runWrite(file: File, after: () -> Unit = {}) {
        RandomAccessFile(file, "rw").use { f ->
            TagReplacement.replace(f.channel, f.channel, File(dir.root, "orig"), payload, file.length(), afterWrite = after)
        }
    }

    @Test fun failedCatalogSaveAfterVerificationRestoresEntireSourceFile() {
        for (original in listOf(mp3, id3(3), id3(4), flac())) {
            val file = dir.newFile().apply { writeBytes(original) }
            val backup = File(dir.root, "snapshot")
            var attempted = false
            RandomAccessFile(file, "rw").use { f ->
                assertThrows(java.io.IOException::class.java) {
                    TagReplacement.replace(f.channel, f.channel, backup, payload, file.length(), afterVerified = {
                        attempted = true
                        assertTrue(backup.isFile)
                        throw java.io.IOException("simulated index write failure")
                    })
                }
            }
            assertTrue(attempted)
            assertFalse(backup.exists())
            assertArrayEquals(original, file.readBytes())
        }
    }

    @Test fun preservesAudioAndUnknownFieldsAndDecodesLyricsAfterRepeatedEdits() {
        for (input in listOf(mp3, id3(3), id3(4), flac())) {
            val file = dir.newFile().apply { writeBytes(input) }
            val flac = input.first() == 'f'.code.toByte()
            val frames = if (flac) flacFrames else mp3
            var first: ByteArray? = null
            repeat(3) {
                runWrite(file)
                val actual = file.readBytes()
                assertArrayEquals(frames, actual.copyOfRange(actual.size - frames.size, actual.size))
                val marker = actual.toString(Charsets.ISO_8859_1)
                if (flac) {
                    assertTrue(marker.contains("RATING=5"))
                    assertTrue(marker.contains("ALBUMARTIST=Group"))
                    assertFalse(marker.contains("TITLE=old"))
                } else {
                    if (input !== mp3) assertTrue(marker.contains("PRIV") && marker.contains("unrelated"))
                    assertTrue(marker.contains("APIC") && marker.contains("TPE2") && marker.contains("TCON"))
                }
                val lyrics = EmbeddedLyrics.read(actual.inputStream())
                assertEquals(1123L, lyrics?.lines?.first()?.timeMs)
                assertEquals("早上好", lyrics?.lines?.first()?.text)
                if (first != null) assertArrayEquals(first, actual)
                first = actual
            }
        }
    }

    @Test fun proseRemainsEditableWithoutEnteringThePlaybackClock() {
        val text = "第一行\nちいさな星\nLine three"
        for (input in listOf(mp3, id3(4), flac())) {
            val tag = LocalTagCodec.plan(input.inputStream(), payload.copy(lyrics=text))
            assertNull(EmbeddedLyrics.read(tag.header.inputStream()))
            val prose = EmbeddedLyrics.read(tag.header.inputStream(), includePlain=true)
            assertTrue(prose?.isUnsynchronized == true)
            assertEquals(text, prose?.editableLyrics())
        }
    }

    @Test fun aRewrittenCustomLyricCannotOverrideTheNewTimeWhileOtherFramesSurvive() {
        for ((code,charset) in listOf(0 to Charsets.ISO_8859_1, 1 to Charsets.UTF_16,
                2 to Charsets.UTF_16BE, 3 to Charsets.UTF_8)) {
            val body = bytes {
                for (name in listOf("LYRICS", "LYRICS_OTHER")) {
                    val text = ("$name\u0000[00:17.658]old text").toByteArray(charset)
                    writeBytes("TXXX")
                    writeInt(text.size+1)
                    writeShort(0)
                    writeByte(code)
                    write(text)
                }
            }
            val original = bytes {
                writeBytes("ID3")
                writeByte(3)
                writeShort(0)
                writeInt(((body.size ushr 7) shl 8) or (body.size and 127))
                write(body)
                write(mp3)
            }
            assertEquals(charset.name(), 17658L, EmbeddedLyrics.read(original.inputStream())?.lines?.first()?.timeMs)
            for (value in listOf(payload, payload.copy(lyrics=""))) {
                val tag = LocalTagCodec.plan(original.inputStream(),value)
                val data = tag.header.toString(Charsets.ISO_8859_1)
                assertEquals(1,Regex("TXXX").findAll(data).count())
                val edited = EmbeddedLyrics.read(tag.header.inputStream())
                if (value.lyrics.isNullOrEmpty()) assertNull(edited) else assertEquals(1123L,edited?.lines?.first()?.timeMs)
            }
        }
    }

    @Test fun unsafeTagsAndTruncationNeverChangeTheSource() {
        for (raw in listOf(
            byteArrayOf(-1, -15, 49, 23, 59),
            id3(3).also { it[5] = 1 },
            id3(4).also { it[6] = 127 },
            id3(4).also { it[14] = -1 },
            "not audio".toByteArray(), flac().copyOf(14),
        )) {
            val file = dir.newFile().apply { writeBytes(raw) }
            assertTrue(runCatching { runWrite(file) }.isFailure)
            assertArrayEquals(raw, file.readBytes())
        }
    }

    @Test fun nextLaunchCanRecoverAnInterruptedWriterWithPrivateBackup() {
        val file = dir.newFile().apply { writeBytes(byteArrayOf(1, 2)) }
        val backup = dir.newFile().apply { writeBytes(mp3) }
        RandomAccessFile(file, "rw").use { f ->
            TagReplacement.restore(f.channel, f.channel, backup)
        }
        assertArrayEquals(mp3, file.readBytes())
        assertFalse(backup.exists())
    }

    @Test fun detectsPartialReadbackAndRestoresOriginal() {
        val file = dir.newFile().apply { writeBytes(mp3) }
        assertTrue(runCatching { runWrite(file) { file.writeBytes(byteArrayOf(0)) } }.isFailure)
        assertArrayEquals(mp3, file.readBytes())
        assertFalse(File(dir.root, "orig").exists())
    }

    @Test fun physicalTagsRequireOriginalLengthAndModifiedSecond() {
        val file = LocalTrackRecord("id", "content://media/1", "a.mp3", "T", "A", "", 10L, null, 7301L, 20_003L)
        assertTrue(file.matchesStorage(7301L, 20L))
        assertFalse(file.matchesStorage(7301L, 21L))
        assertFalse(file.matchesStorage(7301L, 19L))
        assertFalse(file.matchesStorage(7302L, 20L))
        assertTrue(file.copy(lastModifiedMs = 0L).matchesStorage(7301L, 21L))
        assertFalse(file.copy(lastModifiedMs = 0L).matchesStorage(7302L, 21L))
    }

    @Test fun editSurvivesRescanPreservesFavoritesAndBlocksStaleWriters() {
        val repo = LocalMusicRepository(InMemorySharedPreferences())
        val record = LocalTrackRecord("id", "content://media/1", "t.mp3", "T", "A", "", 15000L, null, 17L, 15L)
        val doc = LyricFileParser.parse(payload.lyrics!!)
        repo.replaceTracks(listOf(record))
        repo.setFavorite("id", true)
        fun edit() = repo.applyEdit(record, payload, "file:///cover.jpg", doc, true, null, 17, 15)
        assertTrue(edit()!!.isFavorite)
        assertNull(edit())
        assertFalse(repo.updateLyrics(record, doc))
        repo.replaceTracks(listOf(record))
        val saved = repo.track("id")!!
        assertEquals("2026", saved.year)
        assertEquals(payload.title, saved.title)
        assertEquals("file:///cover.jpg", saved.artworkUri)
        assertEquals(doc.lines, saved.cachedLyrics?.lines)
        assertFalse(repo.updateLyrics(saved, doc))
        repo.replaceTracks(listOf(record.copy(sizeBytes = 23)))
        assertEquals("T", repo.track("id")!!.title)
    }

    @Test fun utf16EditsShiftAllVoicesAndKeepSubsecondTime() {
        val original = LyricFileParser.parse("[00:00.055]音\n[00:03.037]word".toByteArray(Charsets.UTF_16))
        assertEquals("音", original.lines.first().text)
        val word = LyricSyllable("a", 3077, 3140)
        val lines = original.lines.mapIndexed { index, line ->
            if (index == 0) line else line.copy(
                syllables = listOf(word), translationSyllables = listOf(word), romanizationSyllables = listOf(word),
                accompaniment = listOf(LyricAccompaniment(3060, 150L, "a", listOf(word))))
        }
        val adjusted = original.copy(lines = lines).shiftedBy(-100)
        assertEquals(0, adjusted.lines.first().timeMs)
        val line = adjusted.lines.last()
        assertEquals(2937, line.timeMs)
        assertEquals(2977, line.syllables.single().startTimeMs)
        assertEquals(3040, line.translationSyllables.single().endTimeMs)
        assertEquals(3040, line.romanizationSyllables.single().endTimeMs)
        assertEquals(2960, line.accompaniment.single().timeMs)
        assertEquals(2977, line.accompaniment.single().syllables.single().startTimeMs)
        assertSame(adjusted, editedLyrics(adjusted.editableLyrics(), adjusted))
    }
}
