package com.lladlam.melox.ui.cloud

import org.junit.Assert.*
import org.junit.Test

class CloudMetadataTest {
    @Test fun duplicateOrMalformedCloudPagesCannotLoopPastTotal() {
        assertFalse(canLoadCloudPage(true, 0, 100, 500, 0))
        assertTrue(canLoadCloudPage(true, 100, 200, 500, 0))
        assertTrue(canLoadCloudPage(true, 100, 200, 500, 91))
        assertFalse(canLoadCloudPage(true, 100, 500, 500, 0))
        assertFalse(canLoadCloudPage(false, 100, 200, 500, 10))
    }

    @Test fun handlesBothBitrateUnitsWithoutShowingZero() {
        assertNull(cloudBitrateKbps(-1))
        assertNull(cloudBitrateKbps(0))
        assertEquals(320, cloudBitrateKbps(320))
        assertEquals(320, cloudBitrateKbps(320_000))
        assertEquals(960, cloudBitrateKbps(960))
        assertEquals(1411, cloudBitrateKbps(1_411_200))
    }
}
