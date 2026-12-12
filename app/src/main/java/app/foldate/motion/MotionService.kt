// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.motion

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.view.Choreographer
import app.foldate.FoldateApp
import app.foldate.MainActivity
import app.foldate.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Live mode: follows the hinge through a [PowerLink], runs [MotionSession], draws [VeilOverlay], holds the
 * screen's rotation around each animation and carries out Early wake. Everything runs on one high-priority
 * thread so the app's own UI can't make it stutter.
 */
class MotionService : Service(), PowerLink.Listener, Choreographer.FrameCallback {

    private lateinit var hub: MotionHub
    private lateinit var thread: HandlerThread
    private lateinit var handler: Handler
    private lateinit var session: MotionSession
    private lateinit var link: PowerLink
    private var overlay: VeilOverlay? = null
    private var rotation: RotationLock? = null
    private var rotationHeld = false
    private var lockCheck = 0
    private val releaseRotation = Runnable { rotation?.release() }
    private var choreographer: Choreographer? = null
    private var framing = false
    private var lastFrameNanos = 0L
    private val palettes = HashMap<VeilLook, VeilPalette>()
    private var settings = MotionSettings()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val actions = ArrayList<WakeAction>(4)

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val awake = intent.action == Intent.ACTION_SCREEN_ON
            handler.post {
                session.onScreen(awake, now(), actions)
                perform()
                kick()
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        hub = (application as FoldateApp).container.motion
        settings = hub.settings.settings.value
        session = MotionSession(settings)
        thread = HandlerThread("foldate-motion", Process.THREAD_PRIORITY_DISPLAY).also { it.start() }
        handler = Handler(thread.looper)
        handler.post { choreographer = Choreographer.getInstance() }

        startForeground(NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        registerReceiver(screenReceiver, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        })

        handler.post {
            try {
                overlay = VeilOverlay(
                    this,
                    onInner = { inner -> session.onInner(inner, now()); kick() },
                    onTouch = { session.onTouch(now()); kick() },
                )
                rotation = RotationLock(this)
                val blur = if (overlay?.blurWorks == true) "Blur: works on this phone" else "Blur: off on this phone right now, glass styles use a tint"
                hub.setStatus { it.copy(overlayFlag = listOf(overlay?.samsungFlag.orEmpty(), blur).joinToString("\n")) }
            } catch (e: Exception) {
                hub.setStatus { it.copy(error = e.message) }
            }
        }
        scope.launch {
            hub.settings.settings.collect { s ->
                handler.post {
                    settings = s
                    palettes.clear()
                    session.settings = s
                    session.early.enabled = s.earlyWake && ::link.isInitialized && link.canSwitchScreens
                }
            }
        }

        val kind = hub.desiredLink()
        link = when (kind) {
            LinkKind.SHIZUKU -> ShizukuLink(packageName)
            LinkKind.BRIDGE -> BridgeLink()
            LinkKind.STANDARD -> StandardLink(this)
        }
        session.early.enabled = settings.earlyWake && link.canSwitchScreens
        val waiting = when (kind) {
            LinkKind.SHIZUKU -> "Starting the Shizuku helper…"
            LinkKind.BRIDGE -> "Waiting for the bridge on your Mac…"
            LinkKind.STANDARD -> "Starting…"
        }
        hub.setStatus { LiveStatus(running = true, link = kind, feed = waiting, overlayFlag = it.overlayFlag) }
        link.start(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            hub.settings.update { it.copy(live = false) }
            stopSelf()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        runCatching { unregisterReceiver(screenReceiver) }
        // Let go of any request and remove the overlay on the motion thread before the link closes.
        val done = CountDownLatch(1)
        handler.post {
            session.shutdown(now(), actions)
            perform()
            choreographer?.removeFrameCallback(this)
            overlay?.detach()
            handler.removeCallbacks(releaseRotation)
            rotation?.release()
            done.countDown()
        }
        done.await(500, TimeUnit.MILLISECONDS)
        link.stop()
        thread.quitSafely()
        hub.setStatus { LiveStatus() }
        super.onDestroy()
    }

    // ── PowerLink.Listener (bridge thread) ───────────────────────────────────

    override fun onConnected(info: String) {
        hub.setStatus { it.copy(connected = true, feed = "Connected: $info", error = null) }
        // Start clean: clear any request a crash may have left behind, then learn this phone's state ids.
        link.run(DeviceStateCommand.Reset)
        link.run(DeviceStateCommand.PrintStates) { _, out ->
            val states = HingeLog.parseStates(out)
            link.run(DeviceStateCommand.PrintState) { _, cur ->
                val name = HingeLog.parseCurrentState(cur, states)
                handler.post {
                    session.states = states
                    session.coverAwake = isAwake()
                    session.start(name)
                    hub.setStatus {
                        it.copy(
                            states = states.entries.sortedBy { e -> e.value }.joinToString { e -> "${e.key} ${e.value}" },
                            earlyWake = when {
                                !link.canSwitchScreens -> "Needs the Shizuku boost"
                                states.containsKey("OPENED") -> "Ready (now ${name ?: "unknown"})"
                                else -> "This phone has no OPENED state"
                            },
                        )
                    }
                }
            }
        }
    }

    override fun onLine(line: String) {
        val at = now()
        handler.post {
            // Both can change at any moment (a fold may lock the phone), and a fold starts on an angle line.
            session.coverAwake = isAwake()
            session.veilAllowed = !getSystemService(KeyguardManager::class.java).isKeyguardLocked
            session.onLine(line, at, actions)
            perform()
            scheduleWake()
            kick()
        }
    }

    /** Send a pending Early wake request at its exact time, not on the next frame. */
    private val wakeTick = Runnable {
        session.tickWake(now(), actions)
        perform()
    }

    private fun scheduleWake() {
        handler.removeCallbacks(wakeTick)
        if (session.early.pending) handler.postDelayed(wakeTick, (session.early.pendingAtMs - now()).coerceAtLeast(0))
    }

    override fun onDisconnected(why: String) {
        handler.post {
            // The bridge resets the phone's state on its side when the connection drops.
            session.shutdown(now(), ArrayList())
            overlay?.detach()
            holdRotation(false)
        }
        hub.setStatus {
            val feed = when (it.link) {
                LinkKind.BRIDGE -> {
                    val lost = if (it.connected) " The connection dropped; the bridge reset the phone's screen state." else ""
                    "Waiting for the bridge on your Mac…$lost"
                }
                else -> why
            }
            it.copy(connected = false, feed = feed)
        }
    }

    // ── Frames (motion thread) ───────────────────────────────────────────────

    /** Make sure frames are running while there is something to animate or a timer to watch. */
    private fun kick() {
        if (!framing) {
            framing = true
            lastFrameNanos = 0L
            choreographer?.postFrameCallback(this)
        }
    }

    override fun doFrame(frameTimeNanos: Long) {
        // The phone can lock as it closes, with no log line to notice it by; overlays can't show then.
        if (overlay?.attached == true && ++lockCheck % 4 == 0) {
            session.veilAllowed = !getSystemService(KeyguardManager::class.java).isKeyguardLocked
        }
        val frame = session.frame(frameTimeNanos / 1_000_000, actions)
        perform()
        val ov = overlay
        if (ov != null) {
            if (frame.attached && !ov.attached) {
                try {
                    ov.attach()
                } catch (e: Exception) {
                    hub.setStatus { it.copy(error = e.message) }
                }
            }
            if (frame.attached) ov.show(frame, paletteFor(frame.look)) else if (ov.attached) ov.detach()
        }
        holdRotation(frame.holdRotation)
        if (frame.visible && lastFrameNanos != 0L) session.noteFrame((frameTimeNanos - lastFrameNanos) / 1_000_000)
        if (frame.attached && ++debugCount % 6 == 0 && Log.isLoggable(TAG, Log.DEBUG)) {
            Log.d(TAG, "frame=${frameTimeNanos / 1_000_000} now=${now()} ${session.debugLine(frameTimeNanos / 1_000_000)}")
        }
        lastFrameNanos = if (frame.visible) frameTimeNanos else 0L

        val busy = frame.attached || session.early.pending || (session.early.active && !session.early.held)
        if (busy) choreographer?.postFrameCallback(this) else framing = false
        hub.setReports(session.reports)
    }

    /** Hold the rotation while the animation needs it, and for the chosen time after. */
    private fun holdRotation(want: Boolean) {
        val hold = rotation ?: return
        val afterMs = settings.rotationHold.ms
        if (want && afterMs > 0) {
            handler.removeCallbacks(releaseRotation)
            hold.hold()
            rotationHeld = true
        } else if (rotationHeld) {
            rotationHeld = false
            handler.removeCallbacks(releaseRotation)
            if (afterMs > 0) handler.postDelayed(releaseRotation, afterMs) else hold.release()
        }
    }

    private fun paletteFor(look: VeilLook): VeilPalette = palettes.getOrPut(look) { look.palette(this) }

    private fun perform() {
        val opened = session.states["OPENED"]
        for (a in actions) {
            when (a) {
                WakeAction.Request -> if (opened != null) {
                    link.run(DeviceStateCommand.Request(opened))
                    link.note("early wake: asked for OPENED")
                }
                is WakeAction.Release -> {
                    link.run(DeviceStateCommand.Reset)
                    link.note("early wake: let go (${a.reason})")
                }
            }
        }
        actions.clear()
        session.reports.firstOrNull()?.let { r ->
            if (r.number != lastNoted) {
                lastNoted = r.number
                link.note("${if (r.fold) "fold" else "unfold"} ${r.number}: ${r.summary()}")
            }
        }
    }

    private var lastNoted = -1
    private var debugCount = 0

    private fun isAwake() = getSystemService(PowerManager::class.java).isInteractive

    private fun now() = SystemClock.uptimeMillis()

    private fun notification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Live unfold animation", NotificationManager.IMPORTANCE_LOW),
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, MotionService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Unfold animation is on")
            .setContentText("Following the hinge so opening feels instant")
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, "Stop", stop).build())
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val TAG = "FoldateMotion"
        private const val CHANNEL = "live_motion"
        private const val NOTIFICATION_ID = 7
        private const val ACTION_STOP = "app.foldate.motion.STOP"

        fun start(context: Context) {
            context.startForegroundService(Intent(context, MotionService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, MotionService::class.java))
        }
    }
}
