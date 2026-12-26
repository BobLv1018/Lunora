package com.lladlam.melox.core.weather

import org.junit.Assert.*
import org.junit.Test

class WeatherModelsTest {
    private val place = WeatherCity("杭州", "浙江 · 中国", 30.29365, 120.16142)
    private val fixture = """{"current":{"time":"2026-12-21T20:00","interval":900,"temperature_2m":0.7,"weather_code":0,"is_day":0}}"""

    @Test fun validCitiesOnlyAndSavedSelectionSurvivesRecreation() {
        val cities = WeatherCity.results("""{"results":[{"name":"杭州","latitude":30.29365,"longitude":120.16142,"admin1":"浙江","country":"中国"},{"latitude":1},{"name":"X","latitude":444,"longitude":66},null]}""")
        assertEquals(listOf(place), cities)
        assertEquals(place, WeatherCity.parse(place.encode()))
        assertNull(WeatherCity.parse(""))
        assertNull(WeatherCity.parse("{}"))
    }

    @Test fun currentConditionsAreScopedToCityAndExpireWhenOfflineOrClockChanges() {
        val result = Conditions.parse(fixture, place, 100L)
        assertEquals(1, result.celsius)
        assertEquals(Sky.Clear, result.sky)
        assertFalse(result.day)
        assertTrue(result.fresh(100))
        assertFalse(result.fresh(100 + Conditions.REFRESH_MS))
        assertEquals(result, Conditions.restore(result.encode(), place, 3_600_100))
        assertNull(Conditions.restore(result.encode(), place, 14_400_100))
        assertNull(Conditions.restore(result.encode(), place, 99))
        assertNull(Conditions.restore(result.encode(), place.copy(latitude = 40.0), 200))
        assertNull(Conditions.restore("broken", place, 200))
    }

    @Test fun unknownOrMissingWeatherIsNeverShownAsSunny() {
        assertNull(Sky.at(-1))
        assertNull(Sky.at(42))
        assertEquals(Sky.Rain, Sky.at(65))
        assertEquals(Sky.Storm, Sky.at(96))
        assertEquals(Sky.Snow, Sky.at(85))
        assertTrue(runCatching { Conditions.parse(fixture.replace("0.7", "null"), place, 1) }.isFailure)
        assertTrue(runCatching { Conditions.parse("{}", place, 1) }.isFailure)
    }
}
