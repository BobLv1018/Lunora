package com.lladlam.melox.core.autosync

import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test

class AutoSyncTransferTest {
    private val payload = "abcdefghijk"
    private val hash = MessageDigest.getInstance("SHA-256").digest(payload.toByteArray())
        .joinToString("") { "%02x".format(it) }

    @Test fun resumeFromInterruptedPrefix() = transfer(true)
    @Test fun mirrorCanIgnoreRange() = transfer(false)
    private fun transfer(resume: Boolean) = runBlocking {
        val target = File.createTempFile("model", ".onnx")
        val part = File(target.path + ".part")
        try {
            part.writeText(payload.take(3))
            val client = OkHttpClient.Builder().addInterceptor { chain ->
                assertEquals("bytes=3-", chain.request().header("Range"))
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .message("OK").code(if (resume) 206 else 200)
                    .apply { if (resume) header("Content-Range", "bytes 3-10/11") }
                    .body((if (resume) payload.drop(3) else payload).toResponseBody()).build()
            }.build()
            target.delete()
            downloadAutoSyncFile(client, "https://example.invalid/model", target, 11, hash) {}
            assertEquals(payload, target.readText())
            assertFalse(part.exists())
        } finally {
            target.delete()
            part.delete()
        }
    }

    @Test fun invalidDataNeverReplacesInstalledFile() = runBlocking {
        val target = File.createTempFile("model", ".onnx")
        try {
            target.writeText("original")
            val client = OkHttpClient.Builder().addInterceptor { chain ->
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .message("OK").code(200).body("invalidfile".toResponseBody()).build()
            }.build()
            val failure = runCatching {
                downloadAutoSyncFile(client, "https://example.invalid/model", target, 11, hash) {}
            }.exceptionOrNull()
            assertTrue(failure is IOException)
            assertEquals("original", target.readText())
        } finally {
            target.delete()
            File(target.path + ".part").delete()
        }
    }
}
