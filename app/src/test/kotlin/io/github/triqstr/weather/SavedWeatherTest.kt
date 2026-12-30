package io.github.triqstr.weather

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime

/** Tests for saving the weather and showing it again later. */
class SavedWeatherTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val noon = OffsetDateTime.parse("2026-01-15T12:00:00-05:00")
    private val thursday = LocalDate.parse("2026-01-15")
    private val rainyNight = HalfDay("Thursday Night", noon.plusHours(6), false, 28.0, "Rain", 80, "Rain all night.")

    private fun day(date: LocalDate, high: Double? = 45.0) =
        Day(date, high, 28.0, "Sunny", 10, if (date == thursday) rainyNight else null, "Sunny all day.")

    private val weather = Weather(
        place = Place("Testville, OH", 41.5, -81.7),
        reading = Reading(40.5, "Clear", null, 60.0, noon.toInstant(), "Test Airport", 33.3),
        hours = (0L until 24L).map { Hour(noon.plusHours(it), 40.0, "Clear", 5, 7.0, null) },
        days = (0L until 7L).map { day(thursday.plusDays(it)) },
    )
    private val saved = SavedWeather("44114", noon.toInstant(), weather)

    @Test
    fun `saved weather comes back exactly the same`() {
        val store = WeatherStore(File(folder.root, "weather.json"))
        store.save(saved)
        assertEquals(saved, store.load())
    }

    @Test
    fun `saving again replaces the old weather`() {
        val store = WeatherStore(File(folder.root, "weather.json"))
        store.save(saved)
        store.save(saved.copy(spot = "02108"))
        assertEquals("02108", store.load()!!.spot)
    }

    @Test
    fun `nothing saved, or a damaged file, is not a crash`() {
        val file = File(folder.root, "weather.json")
        assertNull(WeatherStore(file).load())
        file.writeText("""{"zip": "441""")
        assertNull(WeatherStore(file).load())
        file.writeText("{}")
        assertNull(WeatherStore(file).load())
    }

    @Test
    fun `weather is downloaded again after ten minutes`() {
        assertFalse(saved.needsRefresh(noon.plusMinutes(9).toInstant()))
        assertTrue(saved.needsRefresh(noon.plusMinutes(10).toInstant()))
    }

    @Test
    fun `weather is downloaded again if the phone's clock was wrong`() {
        assertTrue(saved.needsRefresh(noon.minusHours(1).toInstant()))
    }

    @Test
    fun `hours and days that have passed are left out of saved weather`() {
        val nextMorning = withoutThePast(weather, noon.plusHours(20).toInstant()) // Friday, 8 AM
        assertEquals(8, nextMorning.hours.first().start.hour)
        assertEquals(LocalDate.parse("2026-01-16"), nextMorning.days.first().date)
    }

    @Test
    fun `today is worked out in the time zone of the forecast`() {
        // 11 PM Thursday in Ohio is already Friday in London.
        assertEquals(thursday, todayAt(weather, Instant.parse("2026-01-16T04:00:00Z")))
    }

    @Test
    fun `today's high is remembered in the evening`() {
        val evening = weather.copy(days = listOf(day(thursday, high = null)))
        assertEquals(45.0, keepTodaysHigh(evening, saved.weather).days.first().highF!!, 0.01)
    }

    @Test
    fun `a high from another day or another town is never used`() {
        val nextEvening = weather.copy(days = listOf(day(thursday.plusDays(9), high = null)))
        assertNull(keepTodaysHigh(nextEvening, weather).days.first().highF)

        val otherTown = weather.copy(place = Place("Elsewhere, OH", 40.0, -82.0), days = listOf(day(thursday, high = null)))
        assertNull(keepTodaysHigh(otherTown, weather).days.first().highF)
    }

    @Test
    fun `a newer high is not replaced by the saved one`() {
        val updated = weather.copy(days = listOf(day(thursday, high = 50.0)))
        assertEquals(50.0, keepTodaysHigh(updated, weather).days.first().highF!!, 0.01)
    }
}
