package io.github.triqstr.weather

import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.Locale

/** The website answered, but it has nothing at this address. */
class NotFoundException(url: String) : IOException("Not found: $url")

class UnknownZipException(zip: String) : IOException("Unknown ZIP code: $zip")

class OutsideAreaException : IOException("The National Weather Service does not cover this place")

/** The forecasts are empty if they could not be downloaded. */
data class Weather(val place: Place, val reading: Reading, val hours: List<Hour>, val days: List<Day>)

/**
 * Finds the current weather and the forecast for a ZIP code or a map position. See Spot.kt.
 *
 * [download] fetches a web address and returns its JSON. The tests pass in a fake one.
 */
class WeatherService(
    private val download: (String) -> JSONObject,
    private val now: () -> Instant = Instant::now,
) {
    fun weather(spot: String): Weather {
        val position = positionIn(spot)
        val place: Place
        val links: JSONObject?
        if (position == null) {
            place = findPlace(spot)
            links = attempt { linksFor(place.latitude, place.longitude) }
        } else {
            links = try {
                linksFor(position.latitude, position.longitude)
            } catch (e: NotFoundException) {
                throw OutsideAreaException()
            } catch (e: IOException) {
                null
            } catch (e: JSONException) {
                null
            }
            place = Place(nearestTown(links) ?: "Your location", position.latitude, position.longitude)
        }
        val hours = links?.let { attempt { hourlyForecast(it.getString("forecastHourly")) } }.orEmpty()
        val halfDays = links?.let { attempt { dailyForecast(it.getString("forecast")) } }.orEmpty()
        val nextHours = nextHours(hours, now())
        return Weather(
            place = place,
            reading = currentReading(place, links, nextHours.firstOrNull()),
            hours = nextHours,
            days = joinIntoDays(halfDays),
        )
    }

    /** weather.gov answers with the addresses of the forecasts and stations for this position. */
    private fun linksFor(latitude: Double, longitude: Double): JSONObject =
        download("https://api.weather.gov/points/${coordinate(latitude)},${coordinate(longitude)}")
            .getJSONObject("properties")

    private fun nearestTown(links: JSONObject?): String? {
        val town = links?.optJSONObject("relativeLocation")?.optJSONObject("properties") ?: return null
        return attempt { "Near " + town.getString("city") + ", " + town.getString("state") }
    }

    private fun findPlace(zip: String): Place {
        val data = try {
            download("https://api.zippopotam.us/us/$zip")
        } catch (e: NotFoundException) {
            throw UnknownZipException(zip)
        }
        val place = data.optJSONArray("places")?.optJSONObject(0) ?: throw UnknownZipException(zip)
        return Place(
            name = place.getString("place name") + ", " + place.getString("state abbreviation"),
            latitude = place.getString("latitude").toDouble(),
            longitude = place.getString("longitude").toDouble(),
        )
    }

    /**
     * Same rule as the desktop app:
     * 1. A recent measurement from a station within 5 miles.
     * 2. Otherwise an estimate for the exact spot: Open-Meteo, then the NWS hourly forecast.
     * 3. Otherwise any nearby station with a reading less than 3 hours old.
     */
    private fun currentReading(place: Place, links: JSONObject?, thisHour: Hour?): Reading {
        val stations = links?.let { attempt { stationsNear(place, it.getString("observationStations")) } }.orEmpty()

        val nearest = stations.firstOrNull()?.takeIf { it.miles <= CLOSE_MILES }
        val nearestReading = nearest?.let { attempt { stationReading(it) } }
        if (nearestReading != null && nearestReading.ageMinutes(now()) <= FRESH_MINUTES) return nearestReading

        return attempt { openMeteoReading(place) }
            ?: thisHour?.let(::readingFrom)
            ?: stations.take(3).firstNotNullOfOrNull { station ->
                attempt { stationReading(station) }?.takeIf { it.ageMinutes(now()) <= OLDEST_MINUTES }
            }
            ?: throw IOException("No weather source answered")
    }

    private fun stationsNear(place: Place, url: String): List<Station> {
        val features = download(url).getJSONArray("features")
        return (0 until features.length()).mapNotNull { i ->
            attempt {
                val feature = features.getJSONObject(i)
                val position = feature.getJSONObject("geometry").getJSONArray("coordinates")
                val info = feature.getJSONObject("properties")
                Station(
                    id = info.getString("stationIdentifier"),
                    name = info.optString("name"),
                    miles = milesBetween(place.latitude, place.longitude, position.getDouble(1), position.getDouble(0)),
                )
            }
        }.sortedBy { it.miles }
    }

    private fun stationReading(station: Station): Reading {
        val o = download("https://api.weather.gov/stations/${station.id}/observations/latest")
            .getJSONObject("properties")
        val temp = o.measurement("temperature") ?: throw IOException("${station.id} reported no temperature")
        val miles = String.format(Locale.US, "%.1f", station.miles)
        return Reading(
            tempF = celsiusToFahrenheit(temp),
            conditions = o.text("textDescription"),
            windMph = o.measurement("windSpeed")?.let { it * 0.621371 }, // reported in km/h
            humidity = o.measurement("relativeHumidity"),
            time = OffsetDateTime.parse(o.getString("timestamp")).toInstant(),
            source = "Measured at ${station.name.ifBlank { station.id }}, $miles miles away",
            reportedFeelsLikeF = (o.measurement("windChill") ?: o.measurement("heatIndex"))
                ?.let(::celsiusToFahrenheit),
        )
    }

    private fun openMeteoReading(place: Place): Reading {
        val c = download(
            "https://api.open-meteo.com/v1/forecast" +
                "?latitude=${coordinate(place.latitude)}&longitude=${coordinate(place.longitude)}" +
                "&current=temperature_2m,relative_humidity_2m,wind_speed_10m,weather_code" +
                "&temperature_unit=fahrenheit&wind_speed_unit=mph&timezone=UTC"
        ).getJSONObject("current")
        return Reading(
            tempF = c.getDouble("temperature_2m"),
            conditions = conditionsForCode(c.optInt("weather_code", -1)),
            windMph = c.number("wind_speed_10m"),
            humidity = c.number("relative_humidity_2m"),
            time = LocalDateTime.parse(c.getString("time")).toInstant(ZoneOffset.UTC),
            source = "Open-Meteo estimate for your area",
        )
    }

    private fun hourlyForecast(url: String): List<Hour> = periods(url) {
        Hour(
            start = OffsetDateTime.parse(it.getString("startTime")),
            tempF = it.forecastTempF(),
            conditions = it.text("shortForecast"),
            chanceOfRainOrSnow = it.chanceOfRainOrSnow(),
            windMph = highestWindMph(it.text("windSpeed")),
            humidity = it.measurement("relativeHumidity"),
        )
    }

    private fun dailyForecast(url: String): List<HalfDay> = periods(url) {
        HalfDay(
            name = it.getString("name"),
            start = OffsetDateTime.parse(it.getString("startTime")),
            isDaytime = it.getBoolean("isDaytime"),
            tempF = it.forecastTempF(),
            conditions = it.text("shortForecast"),
            chanceOfRainOrSnow = it.chanceOfRainOrSnow(),
            fullText = it.text("detailedForecast"),
        )
    }

    /** Reads every period in a forecast, skipping any that are damaged. */
    private fun <T> periods(url: String, read: (JSONObject) -> T): List<T> {
        val periods = download(url).getJSONObject("properties").getJSONArray("periods")
        return (0 until periods.length()).mapNotNull { i -> attempt { read(periods.getJSONObject(i)) } }
    }

    private fun readingFrom(hour: Hour) = Reading(
        tempF = hour.tempF,
        conditions = hour.conditions,
        windMph = hour.windMph,
        humidity = hour.humidity,
        time = hour.start.toInstant(),
        source = "National Weather Service forecast for this hour",
    )
}

/** Returns null if one source fails, so that the next one can be tried. */
private fun <T> attempt(block: () -> T): T? = try {
    block()
} catch (e: IOException) {
    null
} catch (e: JSONException) {
    null
} catch (e: DateTimeException) {
    null
}

/** At most 4 decimals and no zeros at the end, which is how weather.gov wants them. */
private fun coordinate(value: Double): String =
    BigDecimal(value).setScale(4, RoundingMode.HALF_EVEN).stripTrailingZeros().toPlainString()

internal fun JSONObject.number(key: String): Double? = if (isNull(key)) null else getDouble(key)

private fun JSONObject.text(key: String): String = if (isNull(key)) "" else getString(key)

/** NWS measurements look like {"value": 12.3} and the value is often null. */
private fun JSONObject.measurement(key: String): Double? = optJSONObject(key)?.number("value")

private fun JSONObject.forecastTempF(): Double {
    val temp = getDouble("temperature")
    return if (optString("temperatureUnit", "F") == "F") temp else celsiusToFahrenheit(temp)
}

private fun JSONObject.chanceOfRainOrSnow(): Int = measurement("probabilityOfPrecipitation")?.toInt() ?: 0
