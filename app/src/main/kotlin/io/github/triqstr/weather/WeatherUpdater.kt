package io.github.triqstr.weather

import android.content.Context
import java.io.File
import java.io.IOException
import java.time.Instant

/** Remembers which ZIP code the person chose. It is empty until they choose one. */
interface ZipSetting {
    var zip: String
}

class PhoneZipSetting(context: Context) : ZipSetting {
    private val settings = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    override var zip: String
        get() = settings.getString("zip", "").orEmpty()
        set(value) = settings.edit().putString("zip", value).apply()
}

/** Downloads the weather and saves it. The app and the widget both use this. */
class WeatherUpdater(
    private val service: WeatherService,
    private val store: WeatherStore,
    private val setting: ZipSetting,
    private val now: () -> Instant = Instant::now,
) {
    /** The last weather for the chosen ZIP code, or null if there is none. */
    fun saved(): SavedWeather? = store.load()?.takeIf { it.zip == setting.zip }

    /** Gets the weather for a ZIP code the person chose, and remembers that choice. */
    fun choose(zip: String): SavedWeather {
        val new = download(zip)
        synchronized(LOCK) {
            setting.zip = zip
            save(new)
        }
        return new
    }

    /** Gets new weather in the background, unless the saved weather is recent. */
    fun refresh() {
        val zip = setting.zip
        if (zip.isEmpty() || saved()?.needsRefresh(now()) == false) return
        val new = download(zip)
        synchronized(LOCK) {
            // The person may have chosen another ZIP code during the download.
            if (setting.zip == zip) save(new)
        }
    }

    private fun download(zip: String): SavedWeather {
        val weather = keepTodaysHigh(service.weather(zip), store.load()?.weather)
        return SavedWeather(zip, now(), weather)
    }

    private fun save(new: SavedWeather) {
        try {
            store.save(new)
        } catch (e: IOException) {
            // The phone may be full. The new weather can still be shown in the app.
        }
    }

    companion object {
        private val LOCK = Any()

        fun on(context: Context) = WeatherUpdater(
            WeatherService(::downloadJson),
            WeatherStore(File(context.filesDir, "weather.json")),
            PhoneZipSetting(context),
        )
    }
}
