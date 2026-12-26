package com.lladlam.melox.ui.discovery

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class FestivalTest {
    @Test fun yearBoundaryAndWinter() {
        for ((date, name) in mapOf("2026-12-24" to "平安夜", "2026-12-25" to "圣诞",
            "2026-12-31" to "跨年夜", "2027-01-01" to "元旦", "2026-05-10" to "母亲节")) {
            val event = requireNotNull(festivalForDates(LocalDate.parse(date), 0, false))
            assertTrue(event.wish.startsWith(name))
            assertTrue(event.title.startsWith(event.emoji))
        }
        assertNull(festivalForDates(LocalDate.parse("2026-12-26"), 0, false))
    }

    @Test fun lunarPriority() {
        val day = LocalDate.parse("2026-02-16")
        for (monthDay in listOf(1229, 1230))
            assertTrue(festivalForDates(day, monthDay, true)!!.wish.startsWith("除夕"))
        assertTrue(festivalForDates(day.plusDays(1), 101, false)!!.wish.startsWith("春节"))
        assertEquals(FestivalStyle.Lantern, festivalForDates(day, 115, false)!!.style)
    }
}
