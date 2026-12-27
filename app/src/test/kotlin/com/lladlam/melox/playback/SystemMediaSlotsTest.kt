package com.lladlam.melox.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SystemMediaSlotsTest {
    @Test fun allPreferencesPublishAtMostOneOfEachAction() {
        for (left in MeloXNotificationAction.entries) for (right in MeloXNotificationAction.entries) {
            val pair = MeloXNotificationAction.slots(left, right)
            assertTrue(pair.first != pair.second || pair.first == MeloXNotificationAction.None)
            if (left != right) assertEquals(left to right, pair)
            assertEquals(pair, MeloXNotificationAction.slots(pair.first, pair.second))
        }
    }

    @Test fun importedDoubleHeartUsesNormalTransportLayout() {
        val heart = MeloXNotificationAction.Favorite
        assertEquals(MeloXNotificationAction.PlayMode to heart, MeloXNotificationAction.slots(heart, heart))
    }
}
