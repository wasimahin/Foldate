// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.report

import android.content.Context
import app.foldate.BuildConfig
import java.io.File
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

/**
 * Remembers what went wrong the last time Foldate crashed: one note, in Foldate's own storage, never sent anywhere. It's
 * only seen in the report the user can make under About.
 */
object CrashNote {
    private const val FILE = "last_crash.txt"
    private const val MOST = 6_000

    fun watch(context: Context) {
        val file = File(context.filesDir, FILE)
        val next = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                val at = LocalDateTime.now().truncatedTo(ChronoUnit.MINUTES)
                file.writeText("$at, version ${BuildConfig.VERSION_NAME}, thread ${thread.name}\n${error.stackTraceToString().take(MOST)}")
            }
            next?.uncaughtException(thread, error)
        }
    }

    fun read(context: Context): String? = runCatching { File(context.filesDir, FILE).takeIf { it.exists() }?.readText() }.getOrNull()
}
