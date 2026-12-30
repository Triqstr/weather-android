package io.github.triqstr.weather

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import kotlin.concurrent.thread

private const val JOB_ID = 1
private const val UPDATE_EVERY_MS = 30 * 60 * 1000L

/** Gets new weather about every 30 minutes, but only for people who use the widget or the alerts. */
object BackgroundUpdates {

    /** Call this when the widget or the alerts are turned on or off. */
    fun startOrStop(context: Context) {
        val scheduler = context.getSystemService(JobScheduler::class.java)
        if (!RainNotifier(context).wanted && !hasWidget(context)) {
            scheduler.cancel(JOB_ID)
            return
        }
        val job = JobInfo.Builder(JOB_ID, ComponentName(context, UpdateJob::class.java))
            .setPeriodic(UPDATE_EVERY_MS)
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setPersisted(true) // keep going after the phone restarts
            .build()
        // Scheduling again would start the 30 minutes over, so leave a good one alone.
        val current = scheduler.getPendingJob(JOB_ID)
        if (current == null || current.service != job.service || !current.isPersisted) scheduler.schedule(job)
    }

    private fun hasWidget(context: Context) = AppWidgetManager.getInstance(context)
        .getAppWidgetIds(ComponentName(context, WeatherWidget::class.java)).isNotEmpty()
}

/** One background update. Android runs this when there is an internet connection. */
class UpdateJob : JobService() {

    override fun onStartJob(params: JobParameters): Boolean {
        thread {
            // If this fails, the widget keeps its old weather and time until the next try.
            val updated = runCatching { WeatherUpdater.on(this).refresh() }.isSuccess
            WeatherWidget.draw(this)
            if (updated) RainNotifier(this).check()
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters) = false
}
