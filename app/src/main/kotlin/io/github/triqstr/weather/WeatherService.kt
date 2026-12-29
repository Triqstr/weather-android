package io.github.triqstr.weather

import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.DateTimeException
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.Locale

/** The website answered, but it has nothing at this address. */
class NotFoundException(url: String) : IOException("Not found: $url")

class UnknownZipException(zip: String) : IOException("Unknown ZIP code: $zip")

data class CurrentWeather(val place: Place, val reading: Reading)

/**
 * Finds the current weather for a ZIP code.
 *
 * [download] fetches a web address and returns its JSON. The tests pass in a fake one.
 */
class WeatherService(
    private val download: (String) -> JSONObject,
    private val now: () -> Instant = Instant::now,
) {
    fun currentWeather(zip: String): CurrentWeather {
        val place = findPlace(zip)
        return CurrentWeather(place, currentReading(place))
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
    private fun currentReading(place: Place): Reading {
        val points = attempt {
            download("https://api.weather.gov/points/${coordinate(place.latitude)},${coordinate(place.longitude)}")
                .getJSONObject("properties")
        }
        val stations = points?.let { attempt { stationsNear(place, it.getString("observationStations")) } }.orEmpty()

        val nearest = stations.firstOrNull()?.takeIf { it.miles <= CLOSE_MILES }
        val nearestReading = nearest?.let { attempt { stationReading(it) } }
        if (nearestReading != null && nearestReading.ageMinutes(now()) <= FRESH_MINUTES) return nearestReading

        return attempt { openMeteoReading(place) }
            ?: points?.let { attempt { hourlyForecastReading(it.getString("forecastHourly")) } }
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

    private fun hourlyForecastReading(url: String): Reading {
        val hours = download(url).getJSONObject("properties").getJSONArray("periods")
        val hour = (0 until hours.length()).map(hours::getJSONObject).first {
            OffsetDateTime.parse(it.getString("startTime")).toInstant().plus(Duration.ofHours(1)) > now()
        }
        val temp = hour.getDouble("temperature")
        return Reading(
            tempF = if (hour.optString("temperatureUnit", "F") == "F") temp else celsiusToFahrenheit(temp),
            conditions = hour.text("shortForecast"),
            windMph = highestWindMph(hour.text("windSpeed")),
            humidity = hour.measurement("relativeHumidity"),
            time = OffsetDateTime.parse(hour.getString("startTime")).toInstant(),
            source = "National Weather Service forecast for this hour",
        )
    }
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
} catch (e: NoSuchElementException) {
    null
}

/** At most 4 decimals and no zeros at the end, which is how weather.gov wants them. */
private fun coordinate(value: Double): String =
    BigDecimal(value).setScale(4, RoundingMode.HALF_EVEN).stripTrailingZeros().toPlainString()

private fun JSONObject.number(key: String): Double? = if (isNull(key)) null else getDouble(key)

private fun JSONObject.text(key: String): String = if (isNull(key)) "" else getString(key)

/** NWS measurements look like {"value": 12.3} and the value is often null. */
private fun JSONObject.measurement(key: String): Double? = optJSONObject(key)?.number("value")
