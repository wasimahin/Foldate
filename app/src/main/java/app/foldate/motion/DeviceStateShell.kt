// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.motion

import android.content.Context
import androidx.core.content.edit
import app.foldate.power.ShellTransaction
import java.util.concurrent.TimeUnit

/**
 * Sends `cmd device_state` commands. Android's screen-state service answers the same commands as
 * `adb shell cmd device_state`, and its command handler takes them from any caller and carries them out as the
 * system itself, so this works from Foldate's own process and from the Shizuku helper alike.
 *
 * The fast way is the shell-command transaction straight to the service's binder, which is what the `cmd` tool
 * does, without starting a process (a few ms instead of tens). Running `cmd` is the fallback.
 * No Android context needed, so the Shizuku helper uses it too.
 */
object DeviceStateShell {
    const val ROUTE_BINDER = "binder"
    const val ROUTE_CMD = "cmd tool"

    /** The result when the command ran but its exit code never arrived: it may well have worked. */
    const val UNKNOWN = ShellTransaction.UNKNOWN

    private const val SERVICE = "device_state"
    private const val TIMEOUT_MS = 1_500L

    /** The first route that can read the current state, or null if neither can. */
    fun probe(): String? = listOf(ROUTE_BINDER, ROUTE_CMD).firstOrNull { r ->
        val (rc, out) = send(r, arrayOf("print-state"))
        rc == 0 && out.isNotBlank() && !out.contains("Exception")
    }

    /** Runs one command by [route]. Returns the exit code (0 = done, [UNKNOWN] = no code came back) and the output. */
    fun send(route: String, args: Array<String>): Pair<Int, String> = try {
        if (route == ROUTE_BINDER) viaBinder(args) else viaTool(args)
    } catch (e: Throwable) {
        1 to "${e.javaClass.simpleName}: ${e.message}"
    }

    private fun viaBinder(args: Array<String>): Pair<Int, String> {
        val b = ShellTransaction.service(SERVICE) ?: return 1 to "no $SERVICE service"
        return ShellTransaction.run(b, args, TIMEOUT_MS)
    }

    private fun viaTool(args: Array<String>): Pair<Int, String> {
        val p = ProcessBuilder(listOf("/system/bin/cmd", SERVICE) + args).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().use { it.readText() }
        if (!p.waitFor(TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
            p.destroy()
            return 1 to "timed out"
        }
        return p.exitValue() to out.trim()
    }
}

/**
 * Whether a screen request of Foldate's may be in force, kept on disk. A request made through the shell command
 * belongs to the system, not to Foldate, so it outlives Foldate if Foldate is killed; and every app that uses the
 * shell command shares it, so "state reset" would also undo another app's request. So Foldate notes each request
 * before sending it, only resets when the note says the request is its own, and clears the note once it's gone.
 */
class RequestLedger(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("state_switch", Context.MODE_PRIVATE)

    val marked: Boolean get() = prefs.getBoolean(KEY, false)

    /** Written to storage before the request goes out, so a crash right after can't lose it. */
    fun mark() {
        prefs.edit(commit = true) { putBoolean(KEY, true) }
    }

    fun clear() {
        prefs.edit { putBoolean(KEY, false) }
    }

    private companion object {
        const val KEY = "own_request"
    }
}
