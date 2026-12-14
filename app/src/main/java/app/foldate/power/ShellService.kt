// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.power

import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import app.foldate.motion.DeviceStateShell
import app.foldate.motion.HingeLog
import kotlin.concurrent.thread
import kotlin.system.exitProcess

/**
 * Foldate's Shizuku user service. Shizuku starts it in its own process with shell access; the app talks to it
 * through [IShell]. It does the same two jobs as the Mac bridge (tools/bridge/foldate_bridge.py), with the same
 * allowlist and the same safety net: the screen state is reset when the app goes quiet, dies or disconnects.
 */
class ShellService : IShell.Stub() {
    @Volatile private var overrideActive = false
    @Volatile private var lastPing = SystemClock.elapsedRealtime()
    @Volatile private var log: Process? = null
    @Volatile private var sinkBinder: IBinder? = null

    /** How commands reach the screen-state service: straight over binder when it answers, else the `cmd` tool. */
    @Volatile private var route: String? = null
    private val appGone = IBinder.DeathRecipient { onAppGone("the app died") }

    init {
        thread(name = "foldate-shell-watchdog", isDaemon = true) {
            while (true) {
                Thread.sleep(500)
                if (overrideActive && SystemClock.elapsedRealtime() - lastPing > QUIET_MS) {
                    reset("the app went quiet with a request active")
                }
            }
        }
    }

    override fun destroy() {
        onAppGone("destroy")
        exitProcess(0)
    }

    override fun deviceState(args: String): String {
        lastPing = SystemClock.elapsedRealtime()
        if (!ALLOWED.matches(args)) return "1\nnot allowed: $args"
        val r = route ?: (DeviceStateShell.probe() ?: DeviceStateShell.ROUTE_CMD).also { route = it }
        val (code, out) = DeviceStateShell.send(r, args.split(' ').toTypedArray())
        // The command ran but its exit code didn't come back: count it as done, so it's let go later.
        val rc = if (code == DeviceStateShell.UNKNOWN) 0 else code
        if (rc == 0 && args.startsWith("state ")) overrideActive = args != "state reset"
        return "$rc\n$out"
    }

    override fun startLog(sink: ILineSink, regex: String, tags: Array<String>) {
        // Only the fold lines: with shell access logcat could read every app's log, so the filter is fixed here.
        if (regex != HingeLog.LOGCAT_REGEX || tags.toList() != HingeLog.LOGCAT_TAGS) {
            runCatching { sink.onEnd("not allowed") }
            return
        }
        stopLog()
        lastPing = SystemClock.elapsedRealtime()
        sinkBinder = sink.asBinder().also { runCatching { it.linkToDeath(appGone, 0) } }
        val startedMs = System.currentTimeMillis() - 500
        val p = ProcessBuilder(listOf("logcat", "-v", "epoch", "-T", "1", "-e", regex) + tags).start()
        log = p
        thread(name = "foldate-shell-log", isDaemon = true) {
            var why = "the log ended"
            try {
                p.inputStream.bufferedReader().forEachLine { line ->
                    // `-T 1` repeats the newest old line; only pass on what happened after the app asked.
                    val stamp = STAMP.find(line)?.groupValues?.get(1)?.toDoubleOrNull()
                    if (stamp != null && stamp * 1000 >= startedMs) sink.onLine(line)
                }
            } catch (e: Exception) {
                why = e.message ?: e.javaClass.simpleName
            }
            if (log === p) runCatching { sink.onEnd(why) }
        }
    }

    override fun stopLog() {
        val p = log ?: return
        log = null
        runCatching { p.destroy() }
        sinkBinder?.let { runCatching { it.unlinkToDeath(appGone, 0) } }
        sinkBinder = null
    }

    override fun ping() {
        lastPing = SystemClock.elapsedRealtime()
    }

    private fun onAppGone(why: String) {
        stopLog()
        if (overrideActive) reset(why)
    }

    private fun reset(why: String) {
        Log.i(TAG, "resetting the screen state: $why")
        deviceState("state reset")
        overrideActive = false
    }

    companion object {
        private const val TAG = "FoldateShell"
        private const val QUIET_MS = 2_500L
        private val ALLOWED = Regex("""print-states|print-state|state (\d{1,2}|reset)""")
        private val STAMP = Regex("""^\s*(\d+\.\d+)""")
    }
}
