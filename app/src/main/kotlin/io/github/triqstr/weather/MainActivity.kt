package io.github.triqstr.weather

import android.Manifest
import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.text.format.DateFormat
import android.text.format.DateUtils
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.roundToInt

private const val ASK_NOTIFICATIONS = 1

class MainActivity : Activity() {
    private val background = Executors.newSingleThreadExecutor()
    private val updater by lazy { WeatherUpdater.on(this) }
    private val setting by lazy { PhoneZipSetting(this) }

    private val notifier by lazy { RainNotifier(this) }

    private val alertSwitch by lazy { findViewById<Switch>(R.id.alerts) }
    private val zipBox by lazy { findViewById<EditText>(R.id.zip) }
    private val button by lazy { findViewById<Button>(R.id.show_weather) }
    private val status by lazy { findViewById<TextView>(R.id.status) }
    private val weather by lazy { findViewById<View>(R.id.weather) }

    private var loading = false
    private var shown: SavedWeather? = null
    private val openDays = mutableSetOf<LocalDate>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.main)
        if (savedInstanceState == null) zipBox.setText(setting.zip)
        button.setOnClickListener { useTypedZip() }
        zipBox.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_DONE) useTypedZip()
            action == EditorInfo.IME_ACTION_DONE
        }
        alertSwitch.setOnClickListener { alertSwitchTapped() }
    }

    /** Opening the app, or coming back to it later, gets new weather if the saved weather is old. */
    override fun onStart() {
        super.onStart()
        BackgroundUpdates.startOrStop(this)
        showAlertSwitch()
        if (loading) return
        // The widget may have saved newer weather since the app was last open.
        val saved = updater.saved()
        if (saved != null && saved != shown) {
            status.visibility = View.GONE
            show(saved)
        }
        val old = shown?.needsRefresh(Instant.now()) ?: true
        if (setting.zip.isNotEmpty() && old) load(setting.zip)
    }

    private fun alertSwitchTapped() {
        when {
            !alertSwitch.isChecked -> useAlerts(false)
            notifier.allowed -> useAlerts(true)
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ->
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), ASK_NOTIFICATIONS)
            else -> useAlerts(true) // Older Android cannot ask, so showAlertSwitch explains what to do.
        }
    }

    /** Runs after the person answers Android's question about notifications. */
    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        if (code == ASK_NOTIFICATIONS) useAlerts(true)
    }

    private fun useAlerts(on: Boolean) {
        notifier.wanted = on
        BackgroundUpdates.startOrStop(this)
        showAlertSwitch()
        background.execute { notifier.check() }
    }

    private fun showAlertSwitch() {
        alertSwitch.isChecked = notifier.wanted && notifier.allowed
        findViewById<View>(R.id.alerts_blocked).visibility =
            if (notifier.wanted && !notifier.allowed) View.VISIBLE else View.GONE
    }

    override fun onDestroy() {
        background.shutdownNow()
        super.onDestroy()
    }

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
            val result = runCatching { updater.choose(zip) }
            if (result.isSuccess) WeatherWidget.draw(this)
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                loading = false
                button.isEnabled = true
                result.onSuccess {
                    status.visibility = View.GONE
                    show(it)
                }.onFailure { showStatus(messageFor(it, zip)) }
            }
        }
    }

    private fun messageFor(problem: Throwable, zip: String): String = when (problem) {
        is UnknownZipException -> getString(R.string.unknown_zip, zip)
        is IOException -> shown?.let {
            getString(R.string.no_connection_saved, it.weather.place.name, timeText(it.savedAt))
        } ?: getString(R.string.no_connection)
        else -> getString(R.string.unexpected_problem)
    }

    private fun showStatus(message: String) {
        status.text = message
        status.visibility = View.VISIBLE
    }

    private fun show(saved: SavedWeather) {
        shown = saved
        val now = Instant.now()
        val current = withoutThePast(saved.weather, now)
        showWeather(current)
        showHours(current.hours)
        showDays(current.days, todayAt(saved.weather, now))
    }

    /** "5:45 PM", or "Tue, Dec 29, 5:45 PM" if it was not today. */
    private fun timeText(time: Instant): String {
        val millis = time.toEpochMilli()
        val date = if (DateUtils.isToday(millis)) 0 else
            DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_ALL
        return DateUtils.formatDateTime(this, millis, DateUtils.FORMAT_SHOW_TIME or date)
    }

    private fun showWeather(current: Weather) {
        val reading = current.reading
        val details = listOfNotNull(
            getString(R.string.feels_like, reading.feelsLikeF.roundToInt()),
            reading.windMph?.let { getString(R.string.wind, it.roundToInt()) },
            reading.humidity?.let { getString(R.string.humidity, it.roundToInt()) },
        )

        findViewById<TextView>(R.id.place).text = current.place.name
        findViewById<TextView>(R.id.temperature).text =
            getString(R.string.temperature, reading.tempF.roundToInt())
        findViewById<TextView>(R.id.conditions).apply {
            text = reading.conditions
            visibility = if (reading.conditions.isBlank()) View.GONE else View.VISIBLE
        }
        findViewById<TextView>(R.id.details).text = details.joinToString("\n")
        findViewById<TextView>(R.id.source).text = getString(R.string.source, reading.source, timeText(reading.time))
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

    private fun showDays(days: List<Day>, today: LocalDate) {
        val list = findViewById<LinearLayout>(R.id.days)
        list.removeAllViews()
        for (day in days) {
            val item = layoutInflater.inflate(R.layout.day, list, false)
            val name = when {
                day.date != today -> day.date.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault())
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
