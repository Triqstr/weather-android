package io.github.triqstr.weather

import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.text.format.DateUtils
import android.view.View
import android.widget.RemoteViews
import kotlin.concurrent.thread
import kotlin.math.roundToInt

private const val JOB_ID = 1
private const val UPDATE_EVERY_MS = 30 * 60 * 1000L

/** The home screen widget. It draws the saved weather, and WidgetUpdateJob keeps that up to date. */
class WeatherWidget : AppWidgetProvider() {

    /** Runs when a widget is added, when the phone starts, and when the app is updated. */
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        draw(context)
        startUpdates(context)
    }

    /** Runs when the last widget is removed. */
    override fun onDisabled(context: Context) {
        context.getSystemService(JobScheduler::class.java).cancel(JOB_ID)
    }

    private fun startUpdates(context: Context) {
        val scheduler = context.getSystemService(JobScheduler::class.java)
        if (scheduler.getPendingJob(JOB_ID) != null) return
        scheduler.schedule(
            JobInfo.Builder(JOB_ID, ComponentName(context, WidgetUpdateJob::class.java))
                .setPeriodic(UPDATE_EVERY_MS)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .build()
        )
    }

    companion object {
        /** Draws every weather widget on the home screen. Does nothing if there are none. */
        fun draw(context: Context) {
            AppWidgetManager.getInstance(context)
                .updateAppWidget(ComponentName(context, WeatherWidget::class.java), content(context))
        }

        private fun content(context: Context): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget)
            val openApp = PendingIntent.getActivity(
                context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(android.R.id.background, openApp)

            val saved = WeatherUpdater.on(context).saved()
            views.setViewVisibility(R.id.widget_empty, if (saved == null) View.VISIBLE else View.GONE)
            views.setViewVisibility(R.id.widget_weather, if (saved == null) View.GONE else View.VISIBLE)
            if (saved != null) {
                val reading = saved.weather.reading
                views.setTextViewText(R.id.widget_place, saved.weather.place.name)
                views.setTextViewText(
                    R.id.widget_temperature, context.getString(R.string.temperature, reading.tempF.roundToInt())
                )
                views.setTextViewText(R.id.widget_conditions, reading.conditions)
                // The day is always shown. Without internet the widget may not be redrawn until tomorrow.
                views.setTextViewText(
                    R.id.widget_time,
                    DateUtils.formatDateTime(
                        context, reading.time.toEpochMilli(),
                        DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY
                    )
                )
            }
            return views
        }
    }
}

/** Android runs this about every 30 minutes while there is a widget and an internet connection. */
class WidgetUpdateJob : JobService() {

    override fun onStartJob(params: JobParameters): Boolean {
        thread {
            // If this fails, the widget keeps its old weather and time until the next try.
            runCatching { WeatherUpdater.on(this).refresh() }
            WeatherWidget.draw(this)
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters) = false
}
