// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.update

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.util.Log
import app.foldate.FoldateApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Looks for an update about twice a day, whether or not the fold animation is on or Foldate has been opened. Android
 * runs it when the phone is awake anyway and online, and keeps it across restarts, so it never wakes the phone.
 */
class UpdateJob : JobService() {
    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val updater = (application as FoldateApp).container.updater
        work = CoroutineScope(Dispatchers.Default).launch {
            runCatching { updater.checkInBackground() }
            jobFinished(params, false)
        }
        return true
    }

    /** Android wants it to stop (the network went, say). The next round tries again. */
    override fun onStopJob(params: JobParameters): Boolean {
        work?.cancel()
        return false
    }

    companion object {
        private const val ID = 41

        /** Keeps the check scheduled while [on], and takes it off otherwise. */
        fun keep(context: Context, on: Boolean) {
            runCatching {
                val jobs = context.getSystemService(JobScheduler::class.java)
                val waiting = jobs.getPendingJob(ID)
                if (!on) {
                    if (waiting != null) jobs.cancel(ID)
                    return
                }
                // Scheduling it again would start its wait over, so an app opened often would never get to it.
                if (waiting != null && waiting.intervalMillis == UpdateTiming.BACKGROUND_GAP_MS) return
                jobs.schedule(
                    JobInfo.Builder(ID, ComponentName(context, UpdateJob::class.java))
                        .setPeriodic(UpdateTiming.BACKGROUND_GAP_MS)
                        .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                        .setPersisted(true)
                        .build(),
                )
            }.onFailure { Log.w("FoldateUpdate", "couldn't schedule the update check: ${it.message}") }
        }
    }
}
