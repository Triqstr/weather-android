package io.github.triqstr.weather

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** Tests for the calculations. The expected values come from National Weather Service charts. */
class WeatherRulesTest {

    @Test
    fun `a ZIP code must be exactly five digits`() {
        assertTrue(isValidZip("44114"))
        assertTrue(isValidZip("02108"))
        assertFalse(isValidZip(""))
        assertFalse(isValidZip("4411"))
        assertFalse(isValidZip("441145"))
        assertFalse(isValidZip("4411A"))
    }

    @Test
    fun `Celsius is converted to Fahrenheit`() {
        assertEquals(32.0, celsiusToFahrenheit(0.0), 0.01)
        assertEquals(212.0, celsiusToFahrenheit(100.0), 0.01)
        assertEquals(-40.0, celsiusToFahrenheit(-40.0), 0.01)
    }

    @Test
    fun `wind makes a cold day feel colder`() {
        assertEquals(19.0, windChillF(30.0, 15.0)!!, 0.5)
        assertEquals(-22.0, windChillF(0.0, 20.0)!!, 0.5)
    }

    @Test
    fun `wind chill is not used on a mild or calm day`() {
        assertNull(windChillF(60.0, 20.0))
        assertNull(windChillF(30.0, 2.0))
        assertNull(windChillF(30.0, null))
    }

    @Test
    fun `humidity makes a hot day feel hotter`() {
        assertEquals(106.0, heatIndexF(90.0, 70.0)!!, 1.0)
    }

    @Test
    fun `heat index is not used below 80 degrees`() {
        assertNull(heatIndexF(75.0, 90.0))
    }

    @Test
    fun `on a mild day it feels like the real temperature`() {
        val mild = Reading(65.0, "Clear", 10.0, 50.0, Instant.EPOCH, "test")
        assertEquals(65.0, mild.feelsLikeF, 0.01)
    }

    @Test
    fun `the highest number in a wind range is used`() {
        assertEquals(10.0, highestWindMph("5 to 10 mph")!!, 0.01)
        assertEquals(7.0, highestWindMph("7 mph")!!, 0.01)
        assertNull(highestWindMph(""))
    }

    @Test
    fun `distance from New York to Los Angeles is about 2450 miles`() {
        assertEquals(2446.0, milesBetween(40.7128, -74.0060, 34.0522, -118.2437), 10.0)
    }
}
