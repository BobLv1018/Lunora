package com.lladlam.melox.core.weather

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class WeatherForecastTest {
    private val place = WeatherCity("杭州", "", 30.2, 120.2)
    private val sample = """{
      "current":{"time":"2026-12-31T23:45","temperature_2m":-1.6,"weather_code":0,"is_day":0,
        "apparent_temperature":-5.1,"relative_humidity_2m":101,"pressure_msl":1014.3,"wind_speed_10m":4.8},
      "hourly":{"time":["2026-12-31T23:00","2027-01-01T00:00","2027-01-01T01:00","2027-01-01T02:00",
        "bad","2027-01-02T00:00"],"temperature_2m":[0,-1.7,null,3,12,13],"is_day":[0,0,0],
        "weather_code":[0,71,1,2,3,4],"precipitation_probability":[5,64]},
      "daily":{"time":["2026-12-31","2027-01-01","2027-01-02","2027-01-03"],"weather_code":[3,2,5,0],
        "temperature_2m_max":[7,5,4,1],"temperature_2m_min":[-3,-1,1,4],
        "sunrise":["2026-12-31T06:31",null],"sunset":["2026-12-31T17:01"]}
    }"""

    @Test fun localMidnightKeepsSlotsAlignedEvenWhenArraysAreSparse() {
        val f = WeatherForecast.parse(sample, place, 1L)
        assertEquals(listOf(0, 2), f.hours.map { it.time.hour })
        assertEquals(listOf(-2, 3), f.hours.map { it.temperature })
        assertEquals(Sky.Snow, f.hours.first().sky)
        assertEquals(false, f.hours.first().daylight)
        assertEquals(64, f.hours.first().rain)
        assertNull(f.hours.last().rain)
        assertNull(f.hours.last().daylight)
        assertEquals(LocalDate.parse("2027-01-01"), f.hours.first().time.toLocalDate())
    }
    @Test fun rejectsInvertedRangesAndUnknownCodes() {
        val f = WeatherForecast.parse(sample, place, 1L)
        assertEquals(2, f.days.size)
        assertEquals("06:31", f.days.first().sunrise.toString())
        assertNull(f.days.last().sunset)
        assertNull(f.humidity)
        assertEquals(1014, f.pressure)
        assertEquals(-5, f.feels)
        assertEquals(5, f.wind)
    }
    @Test fun doesntReuseYesterdayForecastOrFutureCache() {
        val f = WeatherForecast.parse(sample, place, 1L)
        assertFalse(f.sameDay(0L))
        assertTrue(f.sameDay(14 * 60_000L))
        assertFalse(f.sameDay(1 + 15 * 60_000L))
    }
    @Test fun cityClockExpiresAtMidnightEvenWithRoundedObservation() {
        val raw = sample.replaceFirst("{", """{"utc_offset_seconds":28800,""")
        val now = java.time.Instant.parse("2026-12-31T15:59:59Z").toEpochMilli()
        val f = WeatherForecast.parse(raw, place, now)
        assertEquals(1000L, f.untilMidnight(now))
        assertTrue(f.sameDay(now + 999))
        assertFalse(f.sameDay(now + 1000))
        assertTrue(runCatching { WeatherForecast.parse(raw, place, now + 1000) }.isFailure)
    }
    @Test fun excludesElapsedHoursAndMisdatedSunrise() {
        val f = WeatherForecast.parse(sample.replace("12-31T06", "12-30T06"), place, 1L)
        assertNull(f.days.first().sunrise)
        assertEquals(listOf(2), f.upcoming(1 + 900000L).hours.map { it.time.hour })
    }
    @Test fun aMissingSectionDoesNotHideTheOther() {
        assertEquals(2, WeatherForecast.parse(sample.replace("hourly", "unused"), place, 1L).days.size)
        assertEquals(2, WeatherForecast.parse(sample.replace("daily", "unused"), place, 1L).hours.size)
        assertTrue(runCatching { WeatherForecast.parse(sample.replace("\"time\"", "\"bad\""), place, 1L) }.isFailure)
    }
}
