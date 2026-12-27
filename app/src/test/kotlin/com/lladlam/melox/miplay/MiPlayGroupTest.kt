package com.lladlam.melox.miplay

import org.junit.Assert.assertEquals
import org.junit.Test

class MiPlayGroupTest {
    @Test fun additionIncludesPreviousSpeakersOnce() {
        assertEquals(listOf("a", "b"), miPlayGroupIds(listOf("a"), "b").toList())
        assertEquals(listOf("a", "b"), miPlayGroupIds(listOf("a", "b"), "b").toList())
    }

    @Test fun independentVolumeNeverTargetsOtherRooms() {
        val group = listOf("a", "b")
        assertEquals(group, miPlayVolumeTargets(group, null))
        assertEquals(listOf("b"), miPlayVolumeTargets(group, "b"))
        assertEquals(emptyList<String>(), miPlayVolumeTargets(group, "gone"))
    }
}
