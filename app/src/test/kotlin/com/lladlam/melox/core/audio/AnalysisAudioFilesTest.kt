package com.lladlam.melox.core.audio

import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AnalysisAudioFilesTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun distinctCacheKeysEvenForHashCodeCollisionsAndAmbiguousFields() {
        assertEquals("Aa".hashCode(), "BB".hashCode())
        assertNotEquals(AnalysisAudioFiles.identity("Aa"), AnalysisAudioFiles.identity("BB"))
        assertNotEquals(AnalysisAudioFiles.identity("a|b", "c"), AnalysisAudioFiles.identity("a", "b|c"))
        assertEquals(AnalysisAudioFiles.identity("蓝", "海"), AnalysisAudioFiles.identity("蓝", "海"))
    }

    @Test fun sharedWriterRetainsCompleteAudioUntilLastReaderAndBlocksExplicitClear() = runBlocking {
        val dir = temporary.root
        val signal = CompletableDeferred<Unit>()
        var writes = 0
        val tasks = List(24) {
            async(start = CoroutineStart.UNDISPATCHED) {
                AnalysisAudioFiles.acquire(dir, "song") { file ->
                    writes++
                    file.writeText("partial")
                    signal.await()
                    file.writeText("complete")
                }
            }
        }
        assertFalse(AnalysisAudioFiles.clearIdle(dir))
        assertTrue(tasks.none { it.isCompleted })
        tasks[1].cancelAndJoin()
        signal.complete(Unit)
        val readers = tasks.filterNot { it.isCancelled }.map { it.await() }
        assertEquals(1, writes)
        val file = readers.first().file
        assertTrue(readers.all { it.file == file && it.file.readText() == "complete" })
        readers.drop(1).forEach { it.close(); it.close() }
        assertFalse(AnalysisAudioFiles.clearIdle(dir))
        assertEquals("complete", file.readText())
        readers.first().close()
        assertFalse(file.exists())
        assertTrue(AnalysisAudioFiles.clearIdle(dir))
    }

    @Test fun cancelledProducerDoesNotPoisonWaitingReader() = runBlocking {
        val dir = temporary.root
        val aborted = launch(start = CoroutineStart.UNDISPATCHED) {
            AnalysisAudioFiles.acquire(dir, "same") {
                it.writeText("old")
                awaitCancellation()
            }.close()
        }
        val recovery = async(start = CoroutineStart.UNDISPATCHED) {
            AnalysisAudioFiles.acquire(dir, "same") { it.writeText("next") }
        }
        aborted.cancelAndJoin()
        recovery.await().use {
            assertEquals("next", it.file.readText())
            assertEquals(1, dir.listFiles()!!.size)
        }
        assertTrue(dir.listFiles()!!.isEmpty())
    }

    @Test fun failedAndEmptyTransfersLeaveNoPublishedFileOrTemporaryCopy() = runBlocking {
        val dir = temporary.root
        val failed = runCatching {
            AnalysisAudioFiles.acquire(dir, "a") { file ->
                file.writeText("incomplete")
                throw IOException("模拟网络中断")
            }
        }
        assertTrue(failed.exceptionOrNull() is IOException)
        assertTrue(runCatching { AnalysisAudioFiles.acquire(dir, "a") {} }.isFailure)
        assertEquals(0, dir.listFiles()!!.size)
        val unrelated = temporary.newFile("keep.txt")
        temporary.newFile("orphan.part")
        temporary.newFile("legacy.media")
        temporary.newFile("autosync-pcm-temp.tmp")
        assertTrue(AnalysisAudioFiles.clearIdle(dir))
        assertEquals(listOf(unrelated), dir.listFiles()!!.toList())
    }
}
