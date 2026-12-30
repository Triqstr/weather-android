package io.github.triqstr.weather

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.time.Instant

/** Tests for choosing where the temperature comes from. They use made-up answers, not the internet. */
class WeatherServiceTest {

    private val now = Instant.parse("2026-01-15T18:00:00Z")

    // Each test changes these to describe a situation. null means that website is down.
    private var zipAnswer: String? = """{"places": [{"place name": "Testville", "state abbreviation": "OH",
        "latitude": "41.5000", "longitude": "-81.7000"}]}"""
    private var stationAnswer: String? = station(celsius = "0", time = "2026-01-15T17:50:00+00:00")
    private var openMeteoAnswer: String? = """{"current": {"time": "2026-01-15T17:45", "temperature_2m": 40.0,
        "relative_humidity_2m": 60, "wind_speed_10m": 0.0, "weather_code": 3}}"""
    private var hourlyAnswer: String? = """{"properties": {"periods": [
        {"startTime": "2026-01-15T11:00:00-05:00", "temperature": 10, "temperatureUnit": "F"},
        {"startTime": "2026-01-15T13:00:00-05:00", "temperature": 50, "temperatureUnit": "F",
         "shortForecast": "Sunny", "windSpeed": "5 to 10 mph", "relativeHumidity": {"value": 40}}]}}"""
    private var dailyAnswer: String? = """{"properties": {"periods": [
        {"name": "Today", "startTime": "2026-01-15T13:00:00-05:00", "isDaytime": true, "temperature": 51,
         "temperatureUnit": "F", "shortForecast": "Rain Likely", "detailedForecast": "Rain after 2pm.",
         "probabilityOfPrecipitation": {"value": 70}},
        {"name": "Tonight", "startTime": "2026-01-15T18:00:00-05:00", "isDaytime": false, "temperature": 28,
         "temperatureUnit": "F", "shortForecast": "Cloudy", "detailedForecast": "Cloudy and cold.",
         "probabilityOfPrecipitation": {"value": null}}]}}"""
    private var outsideUnitedStates = false
    private var stationLatitude = 41.51 // less than a mile away

    private fun station(celsius: String, time: String) = """{"properties": {"timestamp": "$time",
        "textDescription": "Light Snow", "temperature": {"value": $celsius}, "windSpeed": {"value": 16.0934},
        "relativeHumidity": {"value": 80}, "windChill": {"value": null}, "heatIndex": {"value": null}}}"""

    private fun fakeDownload(url: String): JSONObject {
        val answer = when {
            "zippopotam" in url -> zipAnswer
            "/points/" in url && outsideUnitedStates -> throw NotFoundException(url)
            "/points/41.5,-81.7" in url -> """{"properties": {"relativeLocation": {"properties": {"city": "Lakeside", "state": "OH"}},
                "observationStations": "https://x/station-list",
                "forecastHourly": "https://x/hourly", "forecast": "https://x/daily"}}"""
            "/station-list" in url -> """{"features": [{"geometry": {"coordinates": [-81.7, $stationLatitude]},
                "properties": {"stationIdentifier": "KTST", "name": "Test Airport"}}]}"""
            "/stations/KTST/" in url -> stationAnswer
            "open-meteo" in url -> openMeteoAnswer
            "/hourly" in url -> hourlyAnswer
            "/daily" in url -> dailyAnswer
            else -> error("The app asked for an unexpected address: $url")
        }
        return JSONObject(answer ?: throw IOException("down"))
    }

    private fun weatherAtMyLocation() = WeatherService(::fakeDownload) { now }.weather("41.50,-81.70")

    private fun weather() = WeatherService(::fakeDownload) { now }.weather("44114")

    @Test
    fun `shows the town for the ZIP code`() {
        assertEquals("Testville, OH", weather().place.name)
    }

    @Test
    fun `uses a close station with a recent reading`() {
        val reading = weather().reading
        assertEquals(32.0, reading.tempF, 0.01)
        assertEquals("Light Snow", reading.conditions)
        assertEquals(10.0, reading.windMph!!, 0.01)
        assertEquals("Measured at Test Airport, 0.7 miles away", reading.source)
    }

    @Test
    fun `uses the estimate when the station is too far away`() {
        stationLatitude = 41.7 // about 14 miles
        val reading = weather().reading
        assertEquals(40.0, reading.tempF, 0.01)
        assertEquals("Cloudy", reading.conditions)
    }

    @Test
    fun `uses the estimate when the station reading is old`() {
        stationAnswer = station(celsius = "0", time = "2026-01-15T16:00:00+00:00")
        assertEquals(40.0, weather().reading.tempF, 0.01)
    }

    @Test
    fun `uses the estimate when the station has no temperature`() {
        stationAnswer = station(celsius = "null", time = "2026-01-15T17:50:00+00:00")
        assertEquals(40.0, weather().reading.tempF, 0.01)
    }

    @Test
    fun `uses this hour's forecast when the station and the estimate are down`() {
        stationAnswer = null
        openMeteoAnswer = null
        val reading = weather().reading
        assertEquals(50.0, reading.tempF, 0.01)
        assertEquals("Sunny", reading.conditions)
    }

    @Test
    fun `uses a two hour old station reading when nothing else answers`() {
        stationAnswer = station(celsius = "0", time = "2026-01-15T16:00:00+00:00")
        openMeteoAnswer = null
        hourlyAnswer = null
        assertEquals(32.0, weather().reading.tempF, 0.01)
    }

    @Test
    fun `never shows a reading older than three hours`() {
        stationAnswer = station(celsius = "0", time = "2026-01-15T14:00:00+00:00")
        openMeteoAnswer = null
        hourlyAnswer = null
        assertThrows(IOException::class.java) { weather() }
    }

    @Test
    fun `says so when the ZIP code does not exist`() {
        zipAnswer = "{}"
        assertThrows(UnknownZipException::class.java) { weather() }
    }

    @Test
    fun `a broken connection is not reported as a bad ZIP code`() {
        zipAnswer = null
        val problem = assertThrows(IOException::class.java) { weather() }
        assertTrue(problem !is UnknownZipException)
    }

    @Test
    fun `shows the forecast for today`() {
        val today = weather().days.single()
        assertEquals(51.0, today.highF!!, 0.01)
        assertEquals(28.0, today.lowF!!, 0.01)
        assertEquals("Rain Likely", today.conditions)
        assertEquals(70, today.chanceOfRainOrSnow)
        assertEquals("Today: Rain after 2pm.\n\nTonight: Cloudy and cold.", today.fullText)
    }

    @Test
    fun `the hourly forecast starts with the current hour`() {
        assertEquals(50.0, weather().hours.first().tempF, 0.01)
    }

    @Test
    fun `still shows the current weather when the forecasts are down`() {
        hourlyAnswer = null
        dailyAnswer = null
        val weather = weather()
        assertEquals(32.0, weather.reading.tempF, 0.01)
        assertTrue(weather.hours.isEmpty())
        assertTrue(weather.days.isEmpty())
    }

    @Test
    fun `my location is named after the nearest town`() {
        zipAnswer = null // not needed for a location
        val weather = weatherAtMyLocation()
        assertEquals("Near Lakeside, OH", weather.place.name)
        assertEquals(32.0, weather.reading.tempF, 0.01)
        assertEquals(1, weather.days.size)
    }

    @Test
    fun `a location outside the United States is explained`() {
        outsideUnitedStates = true
        assertThrows(OutsideAreaException::class.java) { weatherAtMyLocation() }
    }
}
