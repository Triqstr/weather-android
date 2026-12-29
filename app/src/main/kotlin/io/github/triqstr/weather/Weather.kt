package io.github.triqstr.weather

import java.time.Duration
import java.time.Instant
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

// The weather rules. Nothing here touches the network or the screen, so it is easy to test.
// The numbers match Weather Panel, the desktop version.

/** A station this close counts as "at your location". */
const val CLOSE_MILES = 5.0

/** A station reading older than this is not used when something better answers. */
const val FRESH_MINUTES = 75L

/** A station reading older than this is never shown as the current weather. */
const val OLDEST_MINUTES = 180L

data class Place(val name: String, val latitude: Double, val longitude: Double)

data class Station(val id: String, val name: String, val miles: Double)

data class Reading(
    val tempF: Double,
    val conditions: String,
    val windMph: Double?,
    val humidity: Double?,
    val time: Instant,
    val source: String,
    val reportedFeelsLikeF: Double? = null,
) {
    val feelsLikeF: Double
        get() = reportedFeelsLikeF
            ?: windChillF(tempF, windMph)
            ?: heatIndexF(tempF, humidity)
            ?: tempF

    fun ageMinutes(now: Instant): Long = Duration.between(time, now).toMinutes()
}

fun isValidZip(text: String) = Regex("[0-9]{5}").matches(text)

fun celsiusToFahrenheit(c: Double) = c * 9 / 5 + 32

/** "5 to 10 mph" becomes 10.0 */
fun highestWindMph(text: String): Double? =
    Regex("""\d+(\.\d+)?""").findAll(text).lastOrNull()?.value?.toDouble()

/** Official wind chill. It only applies at 50 degrees or colder with some wind. */
fun windChillF(tempF: Double, windMph: Double?): Double? {
    if (windMph == null || tempF > 50 || windMph <= 3) return null
    val v = windMph.pow(0.16)
    return 35.74 + 0.6215 * tempF - 35.75 * v + 0.4275 * tempF * v
}

/** Official heat index. It only applies at 80 degrees or hotter. */
fun heatIndexF(tempF: Double, humidity: Double?): Double? {
    if (humidity == null || tempF < 80) return null
    val t = tempF
    val rh = humidity
    val simple = 0.5 * (t + 61.0 + (t - 68.0) * 1.2 + rh * 0.094)
    if ((simple + t) / 2 < 80) return simple
    val index = -42.379 + 2.04901523 * t + 10.14333127 * rh - 0.22475541 * t * rh -
        6.83783e-3 * t * t - 5.481717e-2 * rh * rh + 1.22874e-3 * t * t * rh +
        8.5282e-4 * t * rh * rh - 1.99e-6 * t * t * rh * rh
    return when {
        rh < 13 && t <= 112 -> index - ((13 - rh) / 4) * sqrt((17 - kotlin.math.abs(t - 95)) / 17)
        rh > 85 && t <= 87 -> index + ((rh - 85) / 10) * ((87 - t) / 5)
        else -> index
    }
}

fun milesBetween(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val earthRadiusMiles = 3958.8
    val dLat = Math.toRadians(lat2 - lat1)
    val dLon = Math.toRadians(lon2 - lon1)
    val a = sin(dLat / 2).pow(2) +
        cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
    return 2 * earthRadiusMiles * asin(sqrt(a))
}

/** Names for the weather codes used by Open-Meteo. */
fun conditionsForCode(code: Int): String = when (code) {
    0 -> "Clear"
    1 -> "Mostly Clear"
    2 -> "Partly Cloudy"
    3 -> "Cloudy"
    45 -> "Fog"
    48 -> "Freezing Fog"
    51 -> "Light Drizzle"
    53 -> "Drizzle"
    55 -> "Heavy Drizzle"
    56, 57 -> "Freezing Drizzle"
    61 -> "Light Rain"
    63 -> "Rain"
    65 -> "Heavy Rain"
    66, 67 -> "Freezing Rain"
    71 -> "Light Snow"
    73 -> "Snow"
    75 -> "Heavy Snow"
    77 -> "Snow Grains"
    80, 81 -> "Rain Showers"
    82 -> "Heavy Rain Showers"
    85 -> "Snow Showers"
    86 -> "Heavy Snow Showers"
    95 -> "Thunderstorms"
    96, 99 -> "Thunderstorms With Hail"
    else -> ""
}
