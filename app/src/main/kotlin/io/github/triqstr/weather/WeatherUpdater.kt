package io.github.triqstr.weather

import android.content.Context
import java.io.File
import java.io.IOException
import java.time.Instant

/** Remembers the ZIP code or map position the person chose. It is empty until they choose one. */
interface SpotSetting {
    var spot: String
}

class PhoneSpotSetting(context: Context) : SpotSetting {
    // This was only a ZIP code at first, and the saved name is still "zip".
    private val settings = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    override var spot: String
        get() = settings.getString("zip", "").orEmpty()
        set(value) = settings.edit().putString("zip", value).apply()
}

/** Downloads the weather and saves it. The app and the widget both use this. */
class WeatherUpdater(
    private val service: WeatherService,
    private val store: WeatherStore,
    private val setting: SpotSetting,
    private val now: () -> Instant = Instant::now,
) {
    /** The last weather for the chosen spot, or null if there is none. */
    fun saved(): SavedWeather? = store.load()?.takeIf { it.spot == setting.spot }

    /** Gets the weather for a spot the person chose, and remembers that choice. */
    fun choose(spot: String): SavedWeather {
        val new = download(spot)
        synchronized(LOCK) {
            setting.spot = spot
            save(new)
        }
        return new
    }

    /** Gets new weather in the background, unless the saved weather is recent. */
    fun refresh() {
        val spot = setting.spot
        if (spot.isEmpty() || saved()?.needsRefresh(now()) == false) return
        val new = download(spot)
        synchronized(LOCK) {
            // The person may have chosen another spot during the download.
            if (setting.spot == spot) save(new)
        }
    }

    private fun download(spot: String): SavedWeather {
        val weather = keepTodaysHigh(service.weather(spot), store.load()?.weather)
        return SavedWeather(spot, now(), weather)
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
            PhoneSpotSetting(context),
        )
    }
}
