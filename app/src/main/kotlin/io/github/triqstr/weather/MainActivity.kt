package io.github.triqstr.weather

import android.app.Activity
import android.os.Bundle
import android.os.SystemClock
import android.text.format.DateFormat
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import java.io.IOException
import java.util.Date
import java.util.concurrent.Executors
import kotlin.math.roundToInt

private const val REFRESH_AFTER_MS = 10 * 60 * 1000L

class MainActivity : Activity() {
    private val background = Executors.newSingleThreadExecutor()
    private val service = WeatherService(::downloadJson)
    private val settings by lazy { getSharedPreferences("settings", MODE_PRIVATE) }

    private val zipBox by lazy { findViewById<EditText>(R.id.zip) }
    private val button by lazy { findViewById<Button>(R.id.show_weather) }
    private val status by lazy { findViewById<TextView>(R.id.status) }
    private val weather by lazy { findViewById<View>(R.id.weather) }

    private var loading = false
    private var lastLoaded: Long? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.main)
        if (savedInstanceState == null) zipBox.setText(savedZip())
        button.setOnClickListener { useTypedZip() }
        zipBox.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_DONE) useTypedZip()
            action == EditorInfo.IME_ACTION_DONE
        }
    }

    /** Opening the app, or coming back to it later, shows up-to-date weather. */
    override fun onStart() {
        super.onStart()
        val zip = savedZip()
        val last = lastLoaded
        val old = last == null || SystemClock.elapsedRealtime() - last > REFRESH_AFTER_MS
        if (zip.isNotEmpty() && old && !loading) load(zip)
    }

    override fun onDestroy() {
        background.shutdownNow()
        super.onDestroy()
    }

    private fun savedZip() = settings.getString("zip", "").orEmpty()

    private fun useTypedZip() {
        if (loading) return
        val zip = zipBox.text.toString().trim()
        if (!isValidZip(zip)) {
            showStatus(getString(R.string.zip_needed))
            return
        }
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(zipBox.windowToken, 0)
        zipBox.clearFocus()
        load(zip)
    }

    private fun load(zip: String) {
        loading = true
        button.isEnabled = false
        showStatus(getString(R.string.loading))
        background.execute {
            val result = runCatching { service.currentWeather(zip) }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                loading = false
                button.isEnabled = true
                result.onSuccess {
                    settings.edit().putString("zip", zip).apply()
                    lastLoaded = SystemClock.elapsedRealtime()
                    showWeather(it)
                }.onFailure { showStatus(messageFor(it, zip)) }
            }
        }
    }

    private fun messageFor(problem: Throwable, zip: String): String = when (problem) {
        is UnknownZipException -> getString(R.string.unknown_zip, zip)
        is IOException -> getString(R.string.no_connection)
        else -> getString(R.string.unexpected_problem)
    }

    private fun showStatus(message: String) {
        status.text = message
        status.visibility = View.VISIBLE
    }

    private fun showWeather(current: CurrentWeather) {
        val reading = current.reading
        val details = listOfNotNull(
            getString(R.string.feels_like, reading.feelsLikeF.roundToInt()),
            reading.windMph?.let { getString(R.string.wind, it.roundToInt()) },
            reading.humidity?.let { getString(R.string.humidity, it.roundToInt()) },
        )
        val time = DateFormat.getTimeFormat(this).format(Date.from(reading.time))

        findViewById<TextView>(R.id.place).text = current.place.name
        findViewById<TextView>(R.id.temperature).text =
            getString(R.string.temperature, reading.tempF.roundToInt())
        findViewById<TextView>(R.id.conditions).apply {
            text = reading.conditions
            visibility = if (reading.conditions.isBlank()) View.GONE else View.VISIBLE
        }
        findViewById<TextView>(R.id.details).text = details.joinToString("\n")
        findViewById<TextView>(R.id.source).text = getString(R.string.source, reading.source, time)
        status.visibility = View.GONE
        weather.visibility = View.VISIBLE
    }
}
