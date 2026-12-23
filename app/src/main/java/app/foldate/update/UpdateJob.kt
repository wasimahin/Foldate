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
 *
 * An update that may install itself waits for a second job, which Android runs once the phone has lain idle for a while,
 * at night as a rule: installing closes Foldate for a moment, and nobody should notice.
 */
class UpdateJob : JobService() {
    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val updater = (application as FoldateApp).container.updater
        work = CoroutineScope(Dispatchers.Default).launch {
            val again = if (params.jobId == INSTALL_ID) runCatching { updater.installWhileIdle() }.getOrDefault(false) else {
                runCatching { updater.checkInBackground() }
                false
            }
            jobFinished(params, again)
        }
        return true
    }

    /** Android wants it to stop (the network went, or the phone was picked up). The next round tries again. */
    override fun onStopJob(params: JobParameters): Boolean {
        work?.cancel()
        return params.jobId == INSTALL_ID
    }

    companion object {
        private const val ID = 41
        private const val INSTALL_ID = 42

        fun installWhenIdle(context: Context) {
            runCatching {
                val jobs = context.getSystemService(JobScheduler::class.java)
                if (jobs.getPendingJob(INSTALL_ID) != null) return
                jobs.schedule(
                    JobInfo.Builder(INSTALL_ID, ComponentName(context, UpdateJob::class.java))
                        .setRequiresDeviceIdle(true)
                        .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                        .setPersisted(true)
                        .build(),
                )
            }.onFailure { Log.w("FoldateUpdate", "couldn't schedule the install: ${it.message}") }
        }

        fun cancelInstall(context: Context) {
            runCatching { context.getSystemService(JobScheduler::class.java).cancel(INSTALL_ID) }
        }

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
