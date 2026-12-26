package com.lladlam.melox.ui.settings

import java.io.IOException
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SettingsDocumentTest {
    private val original = "com.luna.music"
    private val current = "com.kugou.android"
    private val pref = ConfigGroup.Preferences
    private val modes = ConfigGroup.Modes
    private val quality = ConfigGroup.Quality
    private val network = ConfigGroup.Network
    private val snapshot = mapOf(
        pref to mapOf(
            "theme_mode" to "Dark", "page_appearance" to "Sonify", "theme_accent" to "#123456",
            "bottom_tab_style" to "Cloud", "cloud_dock_tabs" to "Home,Library,History,Mine",
            "glass_style" to "Soft", "glass_Soft_Clarity" to 64f, "glass_Liquid_ThicknessPct" to 90f,
            "appearance_period" to 20f, "lyrics_advance_ms" to -740, "lyrics_translation" to false,
            "shelves_v1_history-true" to "tracks", "home_order_v1_home-Netease" to "Albums|Songs",
            "wallpaper_Player_dark_lens" to true, "wallpaper_Home_light_opacity" to .56f,
            "music_area" to "华语", "player_transition_duration_ms" to 600,
        ),
        modes to mapOf("auto_mix" to true, "automix_fixed_duration_ms" to 8_000L,
            "automix_max_tempo_adjustment" to .065f, "repeat_mode" to 1),
        quality to mapOf("music_quality" to "lossless"),
        network to mapOf("enabled" to true, "wifi_quality" to "lossless", "mobile_quality" to "standard"),
    )

    private fun export(id: String = original) = SettingsDocument.export(id, "0.10.13", snapshot::getValue)
    private fun parse(data: ByteArray) = SettingsDocument.read(data.inputStream())

    @Test fun bothPackagesProduceCompatibleSettingsWithNativeTypes() {
        for ((from, to) in listOf(original to current, current to original)) {
            val received = parse(export(from).bytes())
            assertEquals(from, received.source)
            assertEquals(snapshot, received.groups)
            val again = SettingsDocument.export(to, "0.10.13", received.groups::getValue)
            assertEquals(received.groups, parse(again.bytes()).groups)
            assertTrue(received.groups.getValue(modes)["automix_fixed_duration_ms"] is Long)
            assertTrue(received.groups.getValue(pref)["glass_Soft_Clarity"] is Float)
        }
    }

    @Test fun credentialsPathsPermissionsAndPrivateStateNeverLeaveTheApp() {
        val sensitive = mapOf("session_cookie" to "do-not-export", "onboarding_completed" to true,
            "legal_consent_version" to 7, "player_custom_background_path" to "/secret",
            "wallpaper_Home_dark" to "private.jpg", "playlist_token" to "do-not-export",
            "player_background_mode" to "CustomImage", "developer_performance_overlay" to true,
            "experimental_cli_enabled" to true, "queue" to "private", "shelves_v1_../x" to "no")
        val data = SettingsDocument.export(original, "0.10.13") { sensitive }.bytes()
        val result = parse(data)
        assertEquals(3, result.count)
        assertFalse(data.decodeToString().contains("do-not-export"))
        result.groups.values.forEach { assertTrue(it.keys.intersect(sensitive.keys).isEmpty()) }
    }

    @Test fun invalidTypesForeignFilesAndHiddenFlagsFailBeforeAnyWrite() {
        val sample = export().bytes().decodeToString()
        fun invalid(edit: (JSONObject) -> Unit) {
            val json = JSONObject(sample).apply(edit)
            assertTrue(runCatching { parse(json.toString().encodeToByteArray()) }.isFailure)
        }
        invalid { it.put("package", "example.foreign") }
        invalid { it.put("schema", 99) }
        invalid { it.put("count", 0) }
        invalid { it.put("format", "unrelated") }
        invalid { it.getJSONObject(pref.id).put("theme_mode", true) }
        invalid { it.getJSONObject(pref.id).put("lyrics_advance_ms", 90_000) }
        invalid { it.getJSONObject(pref.id).put("lyrics_translation", "false") }
        invalid { it.getJSONObject(modes.id).put("automix_fixed_duration_ms", -1) }
        invalid { it.getJSONObject(pref.id).put("onboarding_completed", true); it.put("count", export().count + 1) }
        invalid { it.getJSONObject(pref.id).put("untrusted", "foo") }
        invalid { it.remove(modes.id) }
    }

    @Test fun oversizedMalformedTruncatedOrNestedInputIsRejected() {
        val good = export().bytes()
        for (file in listOf(
            byteArrayOf(), good.copyOf(good.size - 1), good + 0, good + good,
            ByteArray(SettingsDocument.MAX_BYTES + 1), "[".repeat(10000).encodeToByteArray(),
            byteArrayOf(0xc0.toByte(), 0x80.toByte()),
        )) assertTrue(runCatching { parse(file) }.isFailure)
    }

    @Test fun failureRestoresBothEarlierAndFailingStoresIncludingMissingKeys() {
        val existing = ConfigGroup.entries.associateWith { mutableMapOf<String, Any?>("private" to "keep") }
        existing.getValue(pref)["theme_mode"] = "Light"
        val before = existing.mapValues { it.value.toMap() }
        var fail = true
        assertThrows(IOException::class.java) {
            applySettingsChanges(parse(export().bytes()).groups, existing::getValue) { group, changes ->
                val store = existing.getValue(group)
                changes.forEach { (key, value) -> if (value == null) store.remove(key) else store[key] = value }
                if (group == modes && fail) { fail = false; false } else true
            }
        }
        assertEquals(before, existing)
    }

    @Test fun importingTwicePreservesUnrelatedKeysAndAvoidsRedundantWrites() {
        val existing = ConfigGroup.entries.associateWith { mutableMapOf<String, Any?>("private" to "keep") }
        var commits = 0
        repeat(2) {
            applySettingsChanges(parse(export().bytes()).groups, existing::getValue) { group, changes ->
                commits++
                existing.getValue(group).putAll(changes)
                true
            }
        }
        assertEquals(4, commits)
        existing.forEach { (group, store) -> assertEquals(snapshot.getValue(group) + ("private" to "keep"), store) }
    }
}
