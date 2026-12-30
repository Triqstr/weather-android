package io.github.triqstr.weather

import java.util.Locale

// The person's chosen spot is kept as text: either a ZIP code such as "44114",
// or a map position such as "41.51,-81.70" from the Use my location button.

data class Position(val latitude: Double, val longitude: Double)

fun isValidZip(text: String) = Regex("[0-9]{5}").matches(text)

/** Rounds to about half a mile. That is plenty for weather, and it keeps the exact spot private. */
fun spotAt(latitude: Double, longitude: Double): String =
    String.format(Locale.US, "%.2f,%.2f", latitude, longitude)

/** Returns null if the spot is a ZIP code. */
fun positionIn(spot: String): Position? {
    val (latitude, longitude) = spot.split(",").takeIf { it.size == 2 } ?: return null
    return Position(latitude.toDoubleOrNull() ?: return null, longitude.toDoubleOrNull() ?: return null)
}
