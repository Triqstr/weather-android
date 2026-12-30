package io.github.triqstr.weather

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.OffsetDateTime

/** Tests for arranging the forecast into hours and days. */
class ForecastTest {

    private fun hour(start: String) = Hour(OffsetDateTime.parse(start), 40.0, "Clear", 0, null, null)

    private fun day(name: String, start: String, temp: Double, chance: Int = 0) =
        HalfDay(name, OffsetDateTime.parse(start), true, temp, "$name sky", chance, "$name text.")

    private fun night(name: String, start: String, temp: Double, chance: Int = 0) =
        day(name, start, temp, chance).copy(isDaytime = false)

    @Test
    fun `hours that are over are left out`() {
        val hours = listOf(hour("2026-01-15T11:00:00-05:00"), hour("2026-01-15T12:00:00-05:00"), hour("2026-01-15T13:00:00-05:00"))
        val shown = nextHours(hours, now = Instant.parse("2026-01-15T17:30:00Z")) // 12:30 PM there
        assertEquals(listOf(12, 13), shown.map { it.start.hour })
    }

    @Test
    fun `only 24 hours are shown`() {
        val first = hour("2026-01-15T12:00:00-05:00")
        val hours = (0L until 100L).map { first.copy(start = first.start.plusHours(it)) }
        assertEquals(24, nextHours(hours, first.start.toInstant()).size)
    }

    @Test
    fun `a day and its night become one line with a high and a low`() {
        val days = joinIntoDays(listOf(
            day("Friday", "2026-01-16T06:00:00-05:00", temp = 45.0, chance = 20),
            night("Friday Night", "2026-01-16T18:00:00-05:00", temp = 30.0, chance = 60),
        ))
        assertEquals(1, days.size)
        assertEquals(45.0, days[0].highF!!, 0.01)
        assertEquals(30.0, days[0].lowF!!, 0.01)
        assertEquals("Friday sky", days[0].conditions)
    }

    @Test
    fun `a wetter night is shown separately from the day`() {
        val sunday = joinIntoDays(listOf(
            day("Sunday", "2026-01-18T06:00:00-05:00", temp = 60.0, chance = 20),
            night("Sunday Night", "2026-01-18T18:00:00-05:00", temp = 47.0, chance = 90),
        )).single()
        assertEquals("the day keeps its own chance", 20, sunday.chanceOfRainOrSnow)
        assertEquals(90, sunday.wetterNight!!.chanceOfRainOrSnow)
        assertEquals("Sunday Night sky", sunday.wetterNight.conditions)
    }

    @Test
    fun `a night that is drier, or nearly dry, gets no line of its own`() {
        val drier = joinIntoDays(listOf(
            day("Monday", "2026-01-19T06:00:00-05:00", temp = 50.0, chance = 70),
            night("Monday Night", "2026-01-19T18:00:00-05:00", temp = 40.0, chance = 30),
        )).single()
        val nearlyDry = joinIntoDays(listOf(
            day("Tuesday", "2026-01-20T06:00:00-05:00", temp = 50.0, chance = 0),
            night("Tuesday Night", "2026-01-20T18:00:00-05:00", temp = 40.0, chance = 5),
        )).single()
        assertNull(drier.wetterNight)
        assertNull(nearlyDry.wetterNight)
    }

    @Test
    fun `in the evening today has a low but no high`() {
        val today = joinIntoDays(listOf(night("Tonight", "2026-01-15T18:00:00-05:00", temp = 25.0))).single()
        assertNull(today.highF)
        assertEquals(25.0, today.lowF!!, 0.01)
        assertEquals("Tonight sky", today.conditions)
    }

    @Test
    fun `after midnight the low is for the coming night`() {
        val today = joinIntoDays(listOf(
            night("Overnight", "2026-01-15T01:00:00-05:00", temp = 20.0),
            day("Thursday", "2026-01-15T06:00:00-05:00", temp = 41.0),
            night("Thursday Night", "2026-01-15T18:00:00-05:00", temp = 33.0),
        )).single()
        assertEquals(33.0, today.lowF!!, 0.01)
        assertTrue("the rest of this night can still be read", "Overnight text." in today.fullText)
    }

    @Test
    fun `only 7 days are shown`() {
        val first = day("Day", "2026-01-15T06:00:00-05:00", temp = 40.0)
        val halves = (0L until 10L).map { first.copy(start = first.start.plusDays(it)) }
        assertEquals(7, joinIntoDays(halves).size)
    }
}
