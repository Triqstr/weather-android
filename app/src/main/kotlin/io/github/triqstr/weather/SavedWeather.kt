package io.github.triqstr.weather

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.time.DateTimeException
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId

/** Weather newer than this is not downloaded again when the app opens. */
const val REFRESH_AFTER_MINUTES = 10L

/** The last weather that was downloaded, kept so it can be shown right away or without internet. */
data class SavedWeather(val spot: String, val savedAt: Instant, val weather: Weather) {

    fun needsRefresh(now: Instant): Boolean =
        savedAt > now || Duration.between(savedAt, now).toMinutes() >= REFRESH_AFTER_MINUTES
}

/** Today's date at the forecast location, which may be in another time zone. */
fun todayAt(weather: Weather, now: Instant): LocalDate {
    val zone: ZoneId = weather.hours.firstOrNull()?.start?.offset ?: ZoneId.systemDefault()
    return now.atZone(zone).toLocalDate()
}

/** Leaves out the hours and days that have passed since the weather was saved. */
fun withoutThePast(weather: Weather, now: Instant): Weather {
    val today = todayAt(weather, now)
    return weather.copy(
        hours = nextHours(weather.hours, now),
        days = weather.days.filter { it.date >= today },
    )
}

/** The Weather Service drops today's high in the evening, so take it from the weather saved earlier. */
fun keepTodaysHigh(new: Weather, saved: Weather?): Weather {
    val today = new.days.firstOrNull() ?: return new
    if (today.highF != null || saved?.place != new.place) return new
    val high = saved.days.firstOrNull { it.date == today.date }?.highF ?: return new
    return new.copy(days = listOf(today.copy(highF = high)) + new.days.drop(1))
}

/** Keeps the last weather in one small file on the phone. */
class WeatherStore(private val file: File) {

    /** Returns null if nothing is saved or the file cannot be read. */
    fun load(): SavedWeather? = try {
        readSaved(JSONObject(file.readText()))
    } catch (e: IOException) {
        null
    } catch (e: JSONException) {
        null
    } catch (e: DateTimeException) {
        null
    }

    /** Writes a new file first, so that being interrupted cannot damage the old one. */
    fun save(saved: SavedWeather) {
        val newFile = File(file.path + ".new")
        newFile.writeText(write(saved).toString())
        if (!newFile.renameTo(file)) throw IOException("Could not save the weather")
    }
}

// Turning the weather into JSON and back. A missing value is left out of the JSON.

private fun write(saved: SavedWeather): JSONObject {
    val (place, reading, hours, days) = saved.weather
    return JSONObject()
        .put("spot", saved.spot)
        .put("savedAt", saved.savedAt.toString())
        .put("place", JSONObject()
            .put("name", place.name)
            .put("latitude", place.latitude)
            .put("longitude", place.longitude))
        .put("reading", JSONObject()
            .put("tempF", reading.tempF)
            .put("conditions", reading.conditions)
            .putOpt("windMph", reading.windMph)
            .putOpt("humidity", reading.humidity)
            .put("time", reading.time.toString())
            .put("source", reading.source)
            .putOpt("reportedFeelsLikeF", reading.reportedFeelsLikeF))
        .put("hours", JSONArray(hours.map(::write)))
        .put("days", JSONArray(days.map(::write)))
}

private fun write(hour: Hour) = JSONObject()
    .put("start", hour.start.toString())
    .put("tempF", hour.tempF)
    .put("conditions", hour.conditions)
    .put("chance", hour.chanceOfRainOrSnow)
    .putOpt("windMph", hour.windMph)
    .putOpt("humidity", hour.humidity)

private fun write(day: Day) = JSONObject()
    .put("date", day.date.toString())
    .putOpt("highF", day.highF)
    .putOpt("lowF", day.lowF)
    .put("conditions", day.conditions)
    .put("chance", day.chanceOfRainOrSnow)
    .putOpt("wetterNight", day.wetterNight?.let(::write))
    .put("fullText", day.fullText)

private fun write(half: HalfDay) = JSONObject()
    .put("name", half.name)
    .put("start", half.start.toString())
    .put("isDaytime", half.isDaytime)
    .put("tempF", half.tempF)
    .put("conditions", half.conditions)
    .put("chance", half.chanceOfRainOrSnow)
    .put("fullText", half.fullText)

private fun readSaved(o: JSONObject): SavedWeather {
    val place = o.getJSONObject("place")
    val reading = o.getJSONObject("reading")
    return SavedWeather(
        spot = o.getString("spot"),
        savedAt = Instant.parse(o.getString("savedAt")),
        weather = Weather(
            place = Place(place.getString("name"), place.getDouble("latitude"), place.getDouble("longitude")),
            reading = Reading(
                tempF = reading.getDouble("tempF"),
                conditions = reading.getString("conditions"),
                windMph = reading.number("windMph"),
                humidity = reading.number("humidity"),
                time = Instant.parse(reading.getString("time")),
                source = reading.getString("source"),
                reportedFeelsLikeF = reading.number("reportedFeelsLikeF"),
            ),
            hours = o.getJSONArray("hours").map(::readHour),
            days = o.getJSONArray("days").map(::readDay),
        ),
    )
}

private fun readHour(o: JSONObject) = Hour(
    start = OffsetDateTime.parse(o.getString("start")),
    tempF = o.getDouble("tempF"),
    conditions = o.getString("conditions"),
    chanceOfRainOrSnow = o.getInt("chance"),
    windMph = o.number("windMph"),
    humidity = o.number("humidity"),
)

private fun readDay(o: JSONObject) = Day(
    date = LocalDate.parse(o.getString("date")),
    highF = o.number("highF"),
    lowF = o.number("lowF"),
    conditions = o.getString("conditions"),
    chanceOfRainOrSnow = o.getInt("chance"),
    wetterNight = o.optJSONObject("wetterNight")?.let(::readHalfDay),
    fullText = o.getString("fullText"),
)

private fun readHalfDay(o: JSONObject) = HalfDay(
    name = o.getString("name"),
    start = OffsetDateTime.parse(o.getString("start")),
    isDaytime = o.getBoolean("isDaytime"),
    tempF = o.getDouble("tempF"),
    conditions = o.getString("conditions"),
    chanceOfRainOrSnow = o.getInt("chance"),
    fullText = o.getString("fullText"),
)

private fun <T> JSONArray.map(read: (JSONObject) -> T): List<T> =
    (0 until length()).map { read(getJSONObject(it)) }
