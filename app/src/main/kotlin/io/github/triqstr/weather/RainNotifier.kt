package io.github.triqstr.weather

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.text.format.DateFormat
import java.time.Instant
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

private const val CHANNEL = "rain_and_snow"

/** Sends the rain and snow notifications, and remembers which ones were sent. */
class RainNotifier(private val context: Context) {
    private val settings = context.getSharedPreferences("alerts", Context.MODE_PRIVATE)
    private val manager = context.getSystemService(NotificationManager::class.java)

    /** Whether the person turned alerts on in the app. They are off to begin with. */
    var wanted: Boolean
        get() = settings.getBoolean("wanted", false)
        set(value) = settings.edit().putBoolean("wanted", value).apply()

    /** Whether Android lets this app show notifications. */
    val allowed: Boolean get() = manager.areNotificationsEnabled()

    /** Sends a notification if the saved forecast has rain or snow that was not announced yet. */
    fun check() = synchronized(LOCK) {
        if (!wanted || !allowed) return
        val saved = WeatherUpdater.on(context).saved() ?: return
        val now = Instant.now()
        val alert = nextAlert(saved.weather.hours, now) { kind ->
            settings.getLong(key(saved.spot, kind), 0).takeIf { it > 0 }?.let(Instant::ofEpochMilli)
        } ?: return

        send(alert, saved.weather.place)
        val remember = settings.edit()
        alert.kinds.forEach { remember.putLong(key(saved.spot, it), now.toEpochMilli()) }
        remember.apply()
    }

    private fun key(spot: String, kind: Precipitation) = "$spot ${kind.name}"

    private fun send(alert: RainAlert, place: Place) {
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.alerts), NotificationManager.IMPORTANCE_DEFAULT)
        )
        val kinds = alert.kinds.map { context.getString(nameOf(it)) }.reduce { all, next ->
            context.getString(R.string.kind_and_kind, all, next)
        }.replaceFirstChar(Char::uppercase)
        val pattern = if (DateFormat.is24HourFormat(context)) "HH:mm" else "h a"
        val time = alert.hour.start.format(DateTimeFormatter.ofPattern(pattern))
        val title = when {
            alert.alreadyStarted && alert.isLikely -> context.getString(R.string.alert_likely_now, kinds)
            alert.alreadyStarted -> context.getString(R.string.alert_possible_now, kinds)
            alert.isLikely -> context.getString(R.string.alert_likely, kinds, time)
            else -> context.getString(R.string.alert_possible, kinds, time)
        }
        val text = context.getString(
            R.string.alert_text, alert.hour.chanceOfRainOrSnow, place.name,
            alert.hour.conditions, alert.hour.tempF.roundToInt(),
        )
        val openApp = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val notification = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.icon_alert)
            .setColor(context.getColor(R.color.icon_sky))
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(openApp)
            .setAutoCancel(true)
            .build()
        // Each kind has its own notification, so snow does not replace rain.
        manager.notify(alert.kinds.first().name, 1, notification)
    }

    private fun nameOf(kind: Precipitation) = when (kind) {
        Precipitation.FREEZING_RAIN -> R.string.freezing_rain
        Precipitation.SLEET -> R.string.sleet
        Precipitation.SNOW -> R.string.snow
        Precipitation.THUNDERSTORMS -> R.string.thunderstorms
        Precipitation.RAIN -> R.string.rain
    }

    private companion object {
        val LOCK = Any()
    }
}
