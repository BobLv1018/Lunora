package com.lladlam.melox.core.account

import android.content.SharedPreferences
import java.io.IOException
import javax.crypto.AEADBadTagException
import org.junit.Assert.*
import org.junit.Test

class SessionGenerationTest {
    @Test fun existingStoreUsesTheOriginalFileAndAlias() {
        val directory = InMemorySharedPreferences()
        val old = InMemorySharedPreferences()
        old.edit().putString("user", "first").apply()
        assertSame(old, openSessionGeneration("cloud", directory) { name, separate ->
            assertEquals("cloud", name)
            assertFalse(separate)
            old
        })
        assertTrue(directory.all.isEmpty())
    }

    @Test fun transientFailureCannotRotateOrDeleteAccounts() {
        val directory = InMemorySharedPreferences()
        directory.edit().putLong("other", 4).commit()
        val old = InMemorySharedPreferences()
        old.edit().putString("user", "first").apply()
        for (error in listOf(IOException("storage unavailable"), SecurityException("not unlocked"))) {
            var calls = 0
            val actual = runCatching {
                openSessionGeneration("cloud", directory) { _, _ -> calls++; throw error }
            }.exceptionOrNull()
            assertSame(error, actual)
            assertEquals(1, calls)
            assertEquals(mapOf("other" to 4L), directory.all)
        }
        val restored = openSessionGeneration("cloud", directory) { name, _ ->
            assertEquals("cloud", name)
            old
        }
        assertEquals("first", restored.getString("user", null))
    }

    @Test fun corruptStoreMovesOnlyItsOwnPointerAfterValidation() {
        val directory = InMemorySharedPreferences()
        val other = InMemorySharedPreferences()
        val fresh = InMemorySharedPreferences()
        val first = openSessionGeneration("music", directory) { name, isolated ->
            if (!isolated) throw SecurityException("bad store", AEADBadTagException())
            assertEquals("music_recovered_1", name)
            assertFalse(directory.contains("music"))
            fresh
        }
        assertTrue(first.getBoolean("_migration_complete", false))
        first.edit().putString("user", "second").commit()
        assertEquals(mapOf("music" to 1L), directory.all)
        val reloaded = openSessionGeneration("music", directory) { name, isolated ->
            assertTrue(isolated)
            assertEquals("music_recovered_1", name)
            fresh
        }
        assertEquals("second", reloaded.getString("user", null))
        assertSame(other, openSessionGeneration("another", directory) { name, isolated ->
            assertEquals("another", name)
            assertFalse(isolated)
            other
        })
    }

    @Test fun failedRecoveryLeavesTheOriginalPointerAlone() {
        val directory = InMemorySharedPreferences()
        val fresh = InMemorySharedPreferences()
        val noSpace = object : SharedPreferences by fresh {
            override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor by fresh.edit() {
                override fun putBoolean(key: String, value: Boolean): SharedPreferences.Editor = this
                override fun commit() = false
            }
        }
        assertThrows(IOException::class.java) {
            openSessionGeneration("one", directory) { _, isolated ->
                if (!isolated) throw AEADBadTagException()
                noSpace
            }
        }
        assertTrue(directory.all.isEmpty())
    }
}
