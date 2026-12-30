package io.github.triqstr.weather

import java.time.Duration
import java.time.Instant

// The rules for when to send an alert. Nothing here touches the phone, so it is easy to test.

/** How far ahead to look. Longer than the desktop app, because Android can delay updates. */
const val ALERT_HOURS_AHEAD = 6L

/** The smallest chance worth an alert, the same as the desktop app. */
const val ALERT_MIN_CHANCE = 40

/** From this chance the alert says "likely" instead of "possible". */
const val LIKELY_CHANCE = 60

/** The same kind of weather is not announced again for this long. */
const val ALERT_REPEAT_HOURS = 12L

enum class Precipitation(val pattern: Regex) {
    FREEZING_RAIN(Regex("""freezing (rain|drizzle)|ice storm|\bglaze\b""")),
    SLEET(Regex("""sleet|ice pellets|wintry mix""")),
    SNOW(Regex("""snow|flurr|blizzard|wintry mix""")),
    THUNDERSTORMS(Regex("""thunder|t-storm""")),
    RAIN(Regex("""(?<!freezing )\b(rain|showers|drizzle)\b""")),
}

data class RainAlert(val kinds: List<Precipitation>, val hour: Hour, val alreadyStarted: Boolean) {
    val isLikely get() = hour.chanceOfRainOrSnow >= LIKELY_CHANCE
}

/** The kinds of rain or snow named in a forecast such as "Chance Rain And Snow Showers". */
fun precipitationIn(conditions: String): List<Precipitation> {
    // "Snow Showers" is snow, not rain.
    val text = conditions.lowercase().replace("snow showers", "snow")
    return Precipitation.entries.filter { it.pattern.containsMatchIn(text) }
}

/**
 * Finds the first coming hour with rain or snow that has not been announced yet.
 * Returns null if there is nothing to say.
 */
fun nextAlert(hours: List<Hour>, now: Instant, lastSent: (Precipitation) -> Instant?): RainAlert? {
    fun isNew(kind: Precipitation): Boolean {
        val sent = lastSent(kind) ?: return true
        return Duration.between(sent, now) >= Duration.ofHours(ALERT_REPEAT_HOURS)
    }

    val lastStart = now.plus(Duration.ofHours(ALERT_HOURS_AHEAD))
    return nextHours(hours, now)
        .filter { it.start.toInstant() <= lastStart && it.chanceOfRainOrSnow >= ALERT_MIN_CHANCE }
        .firstNotNullOfOrNull { hour ->
            val kinds = precipitationIn(hour.conditions)
            if (kinds.any(::isNew)) RainAlert(kinds, hour, hour.start.toInstant() <= now) else null
        }
}
