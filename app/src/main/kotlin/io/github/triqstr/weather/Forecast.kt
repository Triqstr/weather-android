package io.github.triqstr.weather

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime

// The forecast rules. Like Weather.kt, nothing here touches the network or the screen.

const val HOURS_SHOWN = 24
const val DAYS_SHOWN = 7

/** Below this, a chance of rain or snow at night is not worth its own line. */
const val NIGHT_CHANCE_WORTH_SHOWING = 20

/** One hour of the forecast. The start time is in the time zone of the forecast location. */
data class Hour(
    val start: OffsetDateTime,
    val tempF: Double,
    val conditions: String,
    val chanceOfRainOrSnow: Int,
    val windMph: Double?,
    val humidity: Double?,
)

/** The National Weather Service splits each day in two, such as "Tuesday" and "Tuesday Night". */
data class HalfDay(
    val name: String,
    val start: OffsetDateTime,
    val isDaytime: Boolean,
    val tempF: Double,
    val conditions: String,
    val chanceOfRainOrSnow: Int,
    val fullText: String,
)

data class Day(
    val date: LocalDate,
    val highF: Double?, // null in the evening, when the day is over
    val lowF: Double?,
    val conditions: String,
    val chanceOfRainOrSnow: Int,
    val wetterNight: HalfDay?, // set when rain or snow is more likely at night than in the day
    val fullText: String,
)

/** Drops the hours that are over and keeps the next 24, starting with the current one. */
fun nextHours(hours: List<Hour>, now: Instant): List<Hour> =
    hours.filter { it.start.toInstant().plus(Duration.ofHours(1)) > now }.take(HOURS_SHOWN)

/** Joins the halves of each day together. */
fun joinIntoDays(halves: List<HalfDay>): List<Day> =
    halves.groupBy { it.start.toLocalDate() }.toSortedMap().map { (date, parts) ->
        val daytime = parts.firstOrNull { it.isDaytime }
        // After midnight there are two nights with today's date. The coming night is the last one.
        val night = parts.lastOrNull { !it.isDaytime }
        val main = daytime ?: parts.last()
        Day(
            date = date,
            highF = daytime?.tempF,
            lowF = night?.tempF,
            conditions = main.conditions,
            chanceOfRainOrSnow = main.chanceOfRainOrSnow,
            wetterNight = night?.takeIf {
                it.chanceOfRainOrSnow > main.chanceOfRainOrSnow &&
                    it.chanceOfRainOrSnow >= NIGHT_CHANCE_WORTH_SHOWING
            },
            fullText = parts.joinToString("\n\n") { "${it.name}: ${it.fullText}" },
        )
    }.take(DAYS_SHOWN)
