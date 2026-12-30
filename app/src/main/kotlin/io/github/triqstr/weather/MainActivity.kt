package io.github.triqstr.weather

import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.text.format.DateFormat
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import java.io.IOException
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Date
import java.util.Locale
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
    private val openDays = mutableSetOf<LocalDate>()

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
            val result = runCatching { service.weather(zip) }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                loading = false
                button.isEnabled = true
                result.onSuccess {
                    settings.edit().putString("zip", zip).apply()
                    lastLoaded = SystemClock.elapsedRealtime()
                    showWeather(it)
                    showHours(it.hours)
                    showDays(it.days)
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

    private fun showWeather(current: Weather) {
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

    private fun showHours(hours: List<Hour>) {
        val row = findViewById<LinearLayout>(R.id.hours)
        val timeFormat = DateTimeFormatter.ofPattern(if (DateFormat.is24HourFormat(this)) "HH:mm" else "h a")
        row.removeAllViews()
        for (hour in hours) {
            val item = layoutInflater.inflate(R.layout.hour, row, false)
            item.findViewById<TextView>(R.id.hour_time).text = hour.start.format(timeFormat)
            item.findViewById<TextView>(R.id.hour_temperature).text = degrees(hour.tempF)
            item.findViewById<TextView>(R.id.hour_chance).text = getString(R.string.percent, hour.chanceOfRainOrSnow)
            row.addView(item)
        }
        findViewById<View>(R.id.hours_scroll).apply {
            scrollTo(0, 0)
            visibility = if (hours.isEmpty()) View.GONE else View.VISIBLE
        }
        findViewById<View>(R.id.hours_missing).visibility = if (hours.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun showDays(days: List<Day>) {
        val list = findViewById<LinearLayout>(R.id.days)
        list.removeAllViews()
        days.forEachIndexed { i, day ->
            val item = layoutInflater.inflate(R.layout.day, list, false)
            val name = when {
                i > 0 -> day.date.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault())
                day.highF == null -> getString(R.string.tonight)
                else -> getString(R.string.today)
            }
            item.findViewById<TextView>(R.id.day_name).text = name
            item.findViewById<TextView>(R.id.day_conditions).text = day.conditions
            item.findViewById<TextView>(R.id.day_temperatures).text = listOfNotNull(
                day.highF?.let { getString(R.string.high, degrees(it)) },
                day.lowF?.let { getString(R.string.low, degrees(it)) },
            ).joinToString("  ")
            item.findViewById<TextView>(R.id.day_chance).text = getString(R.string.percent, day.chanceOfRainOrSnow)
            day.wetterNight?.let { night ->
                item.findViewById<View>(R.id.night).visibility = View.VISIBLE
                item.findViewById<TextView>(R.id.night_conditions).text = getString(R.string.night, night.conditions)
                item.findViewById<TextView>(R.id.night_chance).text = getString(R.string.percent, night.chanceOfRainOrSnow)
            }
            item.findViewById<TextView>(R.id.day_full_text).text = day.fullText
            showOpen(item, day.date in openDays)
            item.setOnClickListener {
                val open = openDays.add(day.date)
                if (!open) openDays.remove(day.date)
                showOpen(item, open)
            }
            list.addView(item)
        }
        findViewById<View>(R.id.days_missing).visibility = if (days.isEmpty()) View.VISIBLE else View.GONE
    }

    /** Shows or hides the full forecast under a day. */
    private fun showOpen(item: View, open: Boolean) {
        item.findViewById<View>(R.id.day_full_text).visibility = if (open) View.VISIBLE else View.GONE
        item.findViewById<TextView>(R.id.day_arrow).text = if (open) "▴" else "▾"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            item.stateDescription = getString(if (open) R.string.open else R.string.closed)
        }
    }

    private fun degrees(tempF: Double) = getString(R.string.degrees, tempF.roundToInt())
}
