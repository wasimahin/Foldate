// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.motion

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import app.foldate.lab.DeviceStates
import java.util.Locale
import java.util.concurrent.Executor

/**
 * No-setup mode: what any app may use. Screen-state commits come from Android's screen-state service (read through
 * reflection, no permission; on the Fold 8 they arrive about 5 ms after the system's own), and the angle is paced
 * between checkpoints by [HingeTracker]. It can't switch screens (the Fold 8 refuses that to apps), so Early wake is
 * off and the inner screen turns on when One UI decides, at about 92°.
 *
 * It speaks the same line format as the bridge and Shizuku feeds, so [MotionSession] runs unchanged.
 */
class StandardLink(context: Context) : PowerLink {
    override val name = "No setup"
    override val canSwitchScreens = false

    private val app = context.applicationContext
    private val states = DeviceStates(app)
    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    @Volatile private var listener: PowerLink.Listener? = null
    @Volatile private var current: Int? = null
    private var estimator: HingeEstimator? = null

    override fun start(listener: PowerLink.Listener) {
        if (thread != null) return
        this.listener = listener
        val t = HandlerThread("foldate-standard", Process.THREAD_PRIORITY_DISPLAY).also { it.start() }
        val h = Handler(t.looper)
        thread = t
        handler = h
        val executor = Executor { h.post(it) }
        h.post {
            val estimator = HingeEstimator(app, h) { degrees -> emit("lid_angle_fusion ts=0 ns value [ 0/ $degrees/") }
            this.estimator = estimator
            var first = true
            val access = states.listen(executor) { ev ->
                if (ev.method == "onDeviceStateChanged" && ev.id != null && ev.name != null) {
                    current = ev.id
                    if (first) {
                        // Registering reports the current state: a starting point, not a change.
                        first = false
                        estimator.start(ev.name)
                    } else {
                        emit("Committing state: DeviceState{identifier=${ev.id}, name='${ev.name}'}")
                        estimator.onCommit(ev.name)
                    }
                }
            }
            if (access.startsWith("blocked")) estimator.start(null)
            // Posted after the registration's first callbacks, so the state list is known by now.
            h.post {
                val how = if (access.startsWith("blocked")) "hinge sensor only ($access)" else "screen states and the hinge sensor"
                listener.onConnected("No setup: $how")
            }
        }
    }

    override fun run(command: DeviceStateCommand, onResult: ((Int, String) -> Unit)?) {
        val h = handler ?: return
        h.post {
            when (command) {
                DeviceStateCommand.PrintStates -> onResult?.invoke(
                    0, states.supported.entries.joinToString("\n") { "DeviceState{identifier=${it.value}, name='${it.key}'}" },
                )
                DeviceStateCommand.PrintState -> onResult?.invoke(0, current?.toString().orEmpty())
                // Nothing to undo: this mode never changes the screen state.
                DeviceStateCommand.Reset -> onResult?.invoke(0, "")
                is DeviceStateCommand.Request -> onResult?.invoke(1, "Switching screens early needs the Shizuku boost")
            }
        }
    }

    override fun stop() {
        val h = handler ?: return
        h.post {
            estimator?.stop()
            states.stop()
            thread?.quitSafely()
        }
        handler = null
        thread = null
        listener = null
    }

    private fun emit(text: String) {
        val stamp = String.format(Locale.US, "%.3f", System.currentTimeMillis() / 1000.0)
        listener?.onLine("$stamp $text")
    }
}
