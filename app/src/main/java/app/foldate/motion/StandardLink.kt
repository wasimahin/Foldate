// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.motion

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.util.Log
import java.util.Locale
import java.util.concurrent.Executor

/**
 * The phone itself, through what any app may use.
 * - Screen-state commits come from Android's screen-state service (read through reflection, no permission; on the
 *   Fold 8 they arrive about 5 ms after the system's own).
 * - The angle is paced between checkpoints by [HingeTracker].
 * - Screens switch through the service's own command interface ([StateSwitch]), so Early wake works here too: the
 *   inner screen comes on as the phone starts to open instead of at about 92°.
 *
 * While an Early wake request holds the inner screen, the committed state says OPENED whatever the hinge does. The
 * hinge's own state (the "base" state) is still in the state info Android sends the app, so this link follows that
 * for the angle and reports its changes the way the phone's log does (as policy lines), which is how
 * [EarlyWake] learns that One UI has caught up.
 *
 * It speaks the same line format as the bridge feed, so [MotionSession] runs unchanged.
 */
class StandardLink(context: Context) : PowerLink {
    override val name = "This phone"
    override val exactAngle = false

    @Volatile override var canSwitchScreens = false
        private set

    private val app = context.applicationContext
    private val states = DeviceStates(app)
    private val switch = StateSwitch(app)
    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    @Volatile private var listener: PowerLink.Listener? = null
    @Volatile private var current: Int? = null
    private var estimator: HingeEstimator? = null

    /** Our Early wake request is in force. */
    private var holding = false

    /** The hinge's own state, as last seen; null if this phone doesn't show it. */
    private var base: String? = null
    private var baseVisible = false

    private val watchBase = object : Runnable {
        override fun run() {
            followBase(null)
            if (holding) handler?.postDelayed(this, if (relaxed) RELAXED_POLL_MS else BASE_POLL_MS)
        }
    }
    private var relaxed = false

    override fun relax(on: Boolean) {
        val h = handler ?: return
        h.post {
            if (relaxed == on) return@post
            relaxed = on
            if (!on && holding) {
                h.removeCallbacks(watchBase)
                h.post(watchBase)
            }
        }
    }

    override fun start(listener: PowerLink.Listener) {
        if (thread != null) return
        this.listener = listener
        val t = HandlerThread("foldate-standard", Process.THREAD_PRIORITY_DISPLAY).also { it.start() }
        val h = Handler(t.looper)
        thread = t
        handler = h
        val executor = Executor { h.post(it) }
        h.post {
            // Can this phone switch screens for us? Then let go of anything a crash left behind.
            val probeMs = switch.probe()
            canSwitchScreens = switch.route != null
            if (canSwitchScreens) switch.cleanUp()
            Log.i(TAG, "screen switching: ${switch.route?.let { "$it, $probeMs ms" } ?: "not available"}")

            val estimator = HingeEstimator(app, h) { degrees -> emit("lid_angle_fusion ts=0 ns value [ 0/ $degrees/") }
            this.estimator = estimator
            var first = true
            val access = states.listen(executor) { ev ->
                if (ev.method == "onDeviceStateChanged" && ev.id != null && ev.name != null) {
                    current = ev.id
                    if (first) {
                        // Registering reports the current state: a starting point, not a change.
                        first = false
                        val b = states.baseState()?.second
                        baseVisible = b != null
                        base = b ?: ev.name
                        estimator.start(base)
                    } else {
                        emit("Committing state: DeviceState{identifier=${ev.id}, name='${ev.name}'}")
                        if (ev.name == "CLOSED" && holding) {
                            // The phone drops requests itself when it closes.
                            holding = false
                            switch.forget()
                        }
                        followBase(ev.name)
                    }
                } else if (ev.method == "onBaseStateChanged") {
                    followBase(null)
                }
            }
            if (access.startsWith("blocked")) estimator.start(null)
            // Posted after the registration's first callbacks, so the state list is known by now.
            h.post {
                val how = when {
                    access.startsWith("blocked") -> "hinge sensor only ($access)"
                    canSwitchScreens -> "screen states, the hinge sensor and screen switching (${switch.route})"
                    else -> "screen states and the hinge sensor"
                }
                Log.i(TAG, "hinge state visible during Early wake: $baseVisible")
                listener.onConnected("This phone: $how")
            }
        }
    }

    /**
     * Keeps the angle on the hinge's own state. [committed] is a new committed state, or null when only the base
     * state may have changed. Without a visible base state, the commits are the hinge's, except the ones our own
     * requests caused.
     */
    private fun followBase(committed: String?) {
        val est = estimator ?: return
        val b = states.baseState()?.second
        if (b != null) {
            baseVisible = true
            if (b != base) {
                val before = base
                base = b
                val id = states.supported[b] ?: -1
                val was = before?.let { states.supported[it] } ?: -1
                emit("DeviceStatePolicy: notifyDeviceStateChangedIfNeeded: newState=$id, lastState=$was, caller=a.b:0 a.c:0 a.baseState:0")
                est.onCommit(b)
            }
        } else if (committed != null && !(holding && (committed == "OPENED" || committed == BOTH_STATE || committed == COVER_STATE))) {
            base = committed
            est.onCommit(committed)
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
                DeviceStateCommand.Reset -> {
                    // Only ever undoes our own request, never another app's.
                    if (holding || switch.ownRequest) {
                        holding = false
                        h.removeCallbacks(watchBase)
                        val (rc, out) = switch.run(command)
                        onResult?.invoke(rc, out)
                    } else {
                        onResult?.invoke(0, "")
                    }
                }
                is DeviceStateCommand.Request -> {
                    val (rc, out) = switch.run(command)
                    // An unconfirmed request is treated as in force, so it's let go like any other.
                    if (rc == 0 || rc == DeviceStateShell.UNKNOWN) {
                        holding = true
                        h.removeCallbacks(watchBase)
                        h.postDelayed(watchBase, BASE_POLL_MS)
                    }
                    onResult?.invoke(rc, out)
                }
            }
        }
    }

    override fun stop() {
        val h = handler ?: return
        h.post {
            h.removeCallbacks(watchBase)
            if (holding) switch.run(DeviceStateCommand.Reset)
            holding = false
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

    private companion object {
        const val TAG = "FoldateMotion"

        /** While Early wake holds the screen, how often to look at the hinge's own state. */
        const val BASE_POLL_MS = 16L

        /** While the always-on cover screen holds it for hours. The hinge sensor and commits still arrive at once. */
        const val RELAXED_POLL_MS = 500L
    }
}
