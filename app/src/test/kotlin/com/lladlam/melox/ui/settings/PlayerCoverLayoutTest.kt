package com.lladlam.melox.ui.settings

import com.lladlam.melox.ui.layout.MeloXDeviceProfile
import com.lladlam.melox.ui.player.RecordStyle
import com.lladlam.melox.ui.player.coverRecordStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerCoverLayoutTest {
    @Test
    fun savedLayoutsRemainPortable() {
        for (name in listOf("AppleMusic", "Classic", "Standard", "ImmersiveCover", "Vinyl", "AlbumCover")) {
            assertEquals(name, PortableSettings.value(ConfigGroup.Preferences, "player_shell", name))
        }
        assertNull(PortableSettings.value(ConfigGroup.Preferences, "player_shell", "Unknown"))
    }

    @Test
    fun coverPresetsDoNotReplaceTheOriginalMaterialOrTelevisionSetting() {
        assertEquals(RecordStyle.Cover, MeloXPlayerShell.AlbumCover.coverRecordStyle(false))
        assertEquals(RecordStyle.Cover, MeloXPlayerShell.Standard.coverRecordStyle(false))
        assertEquals(RecordStyle.Cover, MeloXPlayerShell.ImmersiveCover.coverRecordStyle(false))
        assertEquals(RecordStyle.Vinyl, MeloXPlayerShell.Vinyl.coverRecordStyle(false))
        assertNull(MeloXPlayerShell.AppleMusic.coverRecordStyle(false))
        assertNull(MeloXPlayerShell.Classic.coverRecordStyle(false))
        for (layout in MeloXPlayerShell.entries) assertNull(layout.coverRecordStyle(true))
    }

    @Test
    fun phoneCoverScenesKeepTheExistingWidePlayerOnLargeDevices() {
        assertEquals(listOf("Standard", "ImmersiveCover", "Vinyl", "AlbumCover"), MeloXPlayerShell.coverLayouts.map { it.name })
        for (layout in MeloXPlayerShell.coverLayouts) {
            assertTrue(layout.usesClassicScene(MeloXDeviceProfile.Phone, false))
            assertFalse(layout.usesClassicScene(MeloXDeviceProfile.Phone, true))
            assertFalse(layout.usesClassicScene(MeloXDeviceProfile.Tablet, false))
            assertFalse(layout.usesClassicScene(MeloXDeviceProfile.CarHeadUnit, false))
        }
        assertTrue(MeloXPlayerShell.Classic.usesClassicScene(MeloXDeviceProfile.Tablet, true))
        assertFalse(MeloXPlayerShell.AppleMusic.usesClassicScene(MeloXDeviceProfile.Phone, false))
    }
}
