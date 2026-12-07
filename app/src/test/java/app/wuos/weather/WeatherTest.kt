package app.wuos.weather

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WeatherTest {
    @Test fun codesBecomeTheWorldsWeather() {
        assertEquals(Kind.SUN, Weather.kind(0))
        assertEquals(Kind.CLOUDS, Weather.kind(3))
        assertEquals(Kind.FOG, Weather.kind(45))
        assertEquals(Kind.RAIN, Weather.kind(61))
        assertEquals(Kind.RAIN, Weather.kind(81))
        assertEquals(Kind.SNOW, Weather.kind(73))
        assertEquals(Kind.STORM, Weather.kind(95))
        assertEquals(Kind.WIND, Weather.kind(1, wind = 55.0))
        assertEquals(Kind.RAIN, Weather.kind(63, wind = 55.0)) // rain still rain in the wind
    }

    @Test fun tenerifeIsAnIslandLyonIsNot() {
        val tenerife = Town("Santa Cruz de Tenerife", 28.46, -16.25, "Espagne", "ES", "Canarias", "Santa Cruz de Tenerife")
        val lyon = Town("Lyon", 45.75, 4.85, "France", "FR", "Auvergne-Rhône-Alpes", "Rhône")
        assertTrue(Weather.isIsland(tenerife, Landscape.AUTO))
        // Open-Meteo answers in French: « Canaries », « Province de Santa Cruz de Ténérife »
        assertTrue(Weather.isIsland(Town("Santa Cruz de Ténérife", 28.47, -16.25, "Espagne", "ES", "Canaries", "Province de Santa Cruz de Ténérife"), Landscape.AUTO))
        assertFalse(Weather.isIsland(lyon, Landscape.AUTO))
        assertTrue(Weather.isIsland(Town("Valletta", 35.9, 14.5, "Malte", "MT"), Landscape.AUTO))
        assertTrue(Weather.isIsland(Town("Ajaccio", 41.9, 8.7, "France", "FR", "Corse"), Landscape.AUTO))
    }

    @Test fun theChoiceWinsOverTheGuess() {
        val lyon = Town("Lyon", 45.75, 4.85, "France", "FR", "Auvergne-Rhône-Alpes")
        assertTrue(Weather.isIsland(lyon, Landscape.ISLAND))
        assertFalse(Weather.isIsland(Town("Santa Cruz", 28.4, -16.2, "Espagne", "ES", "Canarias"), Landscape.LAND))
        assertFalse(Weather.isIsland(null, Landscape.AUTO))
    }

    @Test fun theLineTellsTheRainComing() {
        val day = (0..23).map { h -> Hour("2026-12-07T%02d:00".format(h), if (h in 16..19) 61 else 0, 15.0, 5.0) }
        assertEquals("Pluie vers 16 h, prends ton parapluie ☂", Weather.line(day, 10, false))
        assertEquals("Il pleut, prends ton parapluie ☂", Weather.line(day, 17, false))
        assertEquals("Nuit claire", Weather.line(day, 22, true))
        assertEquals("La météo arrive…", Weather.line(emptyList(), 0, false))
    }

    @Test fun tomorrowsRainIsNotToday() {
        val hours = (0..47).map { i -> Hour("2026-12-%02dT%02d:00".format(7 + i / 24, i % 24), if (i == 30) 61 else 0, 12.0, 5.0) }
        assertEquals("Nuit claire", Weather.line(hours, 22, true))
    }
}
