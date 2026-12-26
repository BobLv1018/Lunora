package com.lladlam.melox.core.download

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test

class ProviderMediaTransferTest {
    private fun sample(
        status: Int = 200, mime: String = "audio/flac", bytes: ByteArray = "fLaC".toByteArray(),
        range: String? = null,
    ) = Response.Builder()
        .request(Request.Builder().url("https://example.invalid/fixture").build())
        .protocol(Protocol.HTTP_1_1).message("fixture").code(status)
        .apply { if (range != null) header("Content-Range", range) }
        .body(bytes.toResponseBody(mime.toMediaType())).build()

    private fun withDestination(run: (File) -> Unit) {
        val folder = Files.createTempDirectory("lunora-provider-transfer")
        val target = folder.resolve("sample.flac").toFile()
        try {
            run(target)
            assertEquals("no staging files may remain", listOf(target.name), folder.toFile().list()?.toList())
        } finally {
            Files.deleteIfExists(target.toPath())
            Files.deleteIfExists(folder.resolve("sample.flac.transfer"))
            Files.deleteIfExists(folder)
        }
    }

    @Test
    fun invalidStatusEmptyPartialAndErrorDocumentsNeverReplaceACopy() = withDestination { target ->
        target.writeText("original")
        for (sample in listOf(
            sample(status = 503), sample(status = 204),
            sample(mime = "application/octet-stream", bytes = "  <HTML>error</HTML>".toByteArray()), sample(bytes = ByteArray(0)), sample(mime = "text/html"),
            sample(mime = "application/json"), sample(status = 206), sample(status = 206, range = "bytes 0-3/18"),
        )) {
            sample.use {
                assertTrue(runCatching { ProviderMediaTransfer.copyResponse(it, target, 4000) { true } }.isFailure)
                assertEquals("original", target.readText())
            }
        }
    }

    @Test
    fun largeUnknownLengthResponseAndInterruptedTransfersLeaveNoPartialAudio() = withDestination { target ->
        target.writeText("original")
        val broken = object : InputStream() {
            var first = true
            override fun read() = throw IOException("unavailable")
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (!first) throw IOException("network interrupted")
                first = false
                b[off] = 1
                return 1
            }
        }
        fun reject(data: InputStream, length: Long, budget: Long, active: () -> Boolean = { true }) {
            assertTrue(runCatching { ProviderMediaTransfer.copyStream(data, target, length, budget, active) }.isFailure)
            assertEquals("original", target.readText())
            assertFalse(File(target.path + ".transfer").exists())
        }
        reject(broken, -1, 4000)
        reject("abc".byteInputStream(), 4, 100)
        reject("abc".byteInputStream(), -1, 2)
        reject("abc".byteInputStream(), 3, 0)
        var steps = 0
        reject(ByteArray(70543).inputStream(), -1, 90000) { ++steps < 2 }
        reject("".byteInputStream(), -1, 100)
    }

    @Test
    fun completeResponsesAndUnspecifiedLengthPromoteExactBytes() = withDestination { target ->
        sample().use { ProviderMediaTransfer.copyResponse(it, target, 4) { true } }
        assertEquals("fLaC", target.readText())
        assertTrue(target.delete())
        sample(status = 206, range = "bytes 0-3/4").use { ProviderMediaTransfer.copyResponse(it, target, 4) { true } }
        assertEquals("fLaC", target.readText())
        assertTrue(target.delete())
        val data = ByteArray(66113) { it.toByte() }
        ProviderMediaTransfer.copyStream(data.inputStream(), target, -1, data.size.toLong()) { true }
        assertArrayEquals(data, target.readBytes())
    }
}
