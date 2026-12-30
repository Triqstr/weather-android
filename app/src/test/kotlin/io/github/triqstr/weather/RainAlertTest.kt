package io.github.triqstr.weather

import io.github.triqstr.weather.Precipitation.FREEZING_RAIN
import io.github.triqstr.weather.Precipitation.RAIN
import io.github.triqstr.weather.Precipitation.SLEET
import io.github.triqstr.weather.Precipitation.SNOW
import io.github.triqstr.weather.Precipitation.THUNDERSTORMS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime

/** Tests for when to send a rain or snow alert, and what it is about. */
class RainAlertTest {

    private val noon = OffsetDateTime.parse("2026-01-15T12:00:00-05:00")
    private val now = noon.plusMinutes(30).toInstant() // 12:30 PM

    private fun hour(hoursAfterNoon: Long, conditions: String, chance: Int) =
        Hour(noon.plusHours(hoursAfterNoon), 40.0, conditions, chance, null, null)

    private fun alertFor(vararg hours: Hour, lastSent: Map<Precipitation, Instant> = emptyMap()) =
        nextAlert(hours.toList(), now) { lastSent[it] }

    @Test
    fun `each kind of weather is recognized`() {
        assertEquals(listOf(RAIN), precipitationIn("Chance Rain Showers"))
        assertEquals(listOf(SNOW), precipitationIn("Light Snow Likely"))
        assertEquals(listOf(THUNDERSTORMS, RAIN), precipitationIn("Showers And Thunderstorms"))
        assertEquals(listOf(SNOW, RAIN), precipitationIn("Rain And Snow"))
        assertEquals(listOf(SLEET, SNOW), precipitationIn("Wintry Mix"))
        assertEquals(emptyList<Precipitation>(), precipitationIn("Partly Cloudy"))
    }

    @Test
    fun `snow showers are snow, and freezing rain is not plain rain`() {
        assertEquals(listOf(SNOW), precipitationIn("Snow Showers"))
        assertEquals(listOf(FREEZING_RAIN), precipitationIn("Freezing Rain"))
    }

    @Test
    fun `rain in the next six hours gives an alert for its first hour`() {
        val alert = alertFor(hour(0, "Cloudy", 10), hour(3, "Rain", 80), hour(4, "Rain", 90))!!
        assertEquals(listOf(RAIN), alert.kinds)
        assertEquals(15, alert.hour.start.hour) // 3 PM
        assertFalse(alert.alreadyStarted)
    }

    @Test
    fun `rain more than six hours away gives no alert yet`() {
        assertNull(alertFor(hour(7, "Rain", 90)))
    }

    @Test
    fun `a chance below 40 percent gives no alert`() {
        assertNull(alertFor(hour(2, "Slight Chance Rain", 39)))
        assertEquals(40, alertFor(hour(2, "Chance Rain", 40))!!.hour.chanceOfRainOrSnow)
    }

    @Test
    fun `the alert says likely only from 60 percent`() {
        assertFalse(alertFor(hour(2, "Chance Rain", 59))!!.isLikely)
        assertTrue(alertFor(hour(2, "Rain Likely", 60))!!.isLikely)
    }

    @Test
    fun `rain in the current hour is reported as now`() {
        assertTrue(alertFor(hour(0, "Rain", 80))!!.alreadyStarted)
    }

    @Test
    fun `rain that is over gives no alert`() {
        assertNull(alertFor(hour(-1, "Rain", 100)))
    }

    @Test
    fun `the same kind is not announced again for 12 hours`() {
        val rain = hour(2, "Rain", 80)
        assertNull(alertFor(rain, lastSent = mapOf(RAIN to now - Duration.ofHours(11))))
        assertEquals(listOf(RAIN), alertFor(rain, lastSent = mapOf(RAIN to now - Duration.ofHours(12)))!!.kinds)
    }

    @Test
    fun `rain turning to snow is announced even after a rain alert`() {
        val alert = alertFor(hour(1, "Rain", 80), hour(4, "Snow", 70), lastSent = mapOf(RAIN to now))!!
        assertEquals(listOf(SNOW), alert.kinds)
    }
}
