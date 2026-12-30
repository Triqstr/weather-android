package io.github.triqstr.weather

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.time.Duration
import java.time.Instant

/** Tests for updating the saved weather, which is what the widget shows. */
class WeatherUpdaterTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val setting = object : SpotSetting {
        override var spot = ""
    }
    private var now = Instant.parse("2026-01-15T18:00:00Z")
    private var temperature = 40
    private var online = true
    private var duringDownload = {}
    private lateinit var updater: WeatherUpdater

    @Before
    fun setUp() {
        val store = WeatherStore(File(folder.root, "weather.json"))
        updater = WeatherUpdater(WeatherService(::fakeDownload) { now }, store, setting) { now }
    }

    private fun fakeDownload(url: String): JSONObject {
        if (!online) throw IOException("no internet")
        return when {
            "zippopotam" in url -> JSONObject("""{"places": [{"place name": "Town ${url.takeLast(5)}",
                "state abbreviation": "OH", "latitude": "41.5", "longitude": "-81.7"}]}""")
            "open-meteo" in url -> {
                duringDownload()
                JSONObject("""{"current": {"time": "2026-01-15T17:45", "temperature_2m": $temperature}}""")
            }
            else -> throw IOException("down")
        }
    }

    private fun savedTemperature() = updater.saved()!!.weather.reading.tempF.toInt()

    private fun minutesPass(minutes: Long) {
        now += Duration.ofMinutes(minutes)
    }

    @Test
    fun `choosing a ZIP code remembers it and saves its weather`() {
        updater.choose("44114")
        assertEquals("44114", setting.spot)
        assertEquals("Town 44114, OH", updater.saved()!!.weather.place.name)
    }

    @Test
    fun `a ZIP code that could not be looked up is not remembered`() {
        updater.choose("44114")
        online = false
        assertThrows(IOException::class.java) { updater.choose("02108") }
        assertEquals("44114", setting.spot)
        assertEquals(40, savedTemperature())
    }

    @Test
    fun `the background update gets new weather after half an hour`() {
        updater.choose("44114")
        temperature = 35
        minutesPass(30)
        updater.refresh()
        assertEquals(35, savedTemperature())
    }

    @Test
    fun `the background update does not download again too soon`() {
        updater.choose("44114")
        temperature = 35
        minutesPass(5)
        updater.refresh()
        assertEquals(40, savedTemperature())
    }

    @Test
    fun `without internet the old weather is kept`() {
        updater.choose("44114")
        online = false
        minutesPass(30)
        assertThrows(IOException::class.java) { updater.refresh() }
        assertEquals(40, savedTemperature())
    }

    @Test
    fun `nothing is downloaded before a ZIP code is chosen`() {
        duringDownload = { error("should not download") }
        updater.refresh()
        assertNull(updater.saved())
    }

    @Test
    fun `choosing a new ZIP code wins over a background update for the old one`() {
        updater.choose("44114")
        minutesPass(30)
        duringDownload = {
            duringDownload = {}
            updater.choose("02108") // the person does this while the update is running
        }
        updater.refresh()
        assertEquals("Town 02108, OH", updater.saved()!!.weather.place.name)
    }
}
