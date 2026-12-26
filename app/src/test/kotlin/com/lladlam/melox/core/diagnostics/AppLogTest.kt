package com.lladlam.melox.core.diagnostics

import org.junit.Assert.*
import org.junit.Test

class AppLogTest {
    private fun parse(value: String) = LogDisplay.parse("12-15 09:08:07.123   801   811 $value", 801, 1)

    @Test fun distinguishesRuntimeErrorsFromCrashes() {
        assertEquals(LogCategory.Normal, parse("I Player : started")?.category)
        assertEquals(LogCategory.Warning, parse("W Player : delayed")?.category)
        assertEquals(LogCategory.Error, parse("E Player : unavailable")?.category)
        assertEquals(LogCategory.Crash, parse("E AndroidRuntime: FATAL EXCEPTION: main")?.category)
        assertEquals(LogCategory.Crash, parse("F libc : Fatal signal")?.category)
    }

    @Test fun dropsHeadersOtherProcessesAndCredentials() {
        assertNull(LogDisplay.parse("--------- beginning of main", 801, 1))
        assertNull(LogDisplay.parse("12-15 09:08:07.123 802 811 E Test: hidden", 801, 1))
        listOf("Authorization: Bearer secret", "Cookie: a=secret", "MUSIC_U=secret",
            "https://example.org/music?secret", "content://music/secret", "music_key=secret")
            .forEach { assertFalse(parse("W Net : $it")!!.text.contains("secret")) }
        assertFalse(LogDisplay.redact("call 13012345678").contains("13012345678"))
    }
}
