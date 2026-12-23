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
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.view.Choreographer
import app.foldate.FoldateApp
import app.foldate.MainActivity
import app.foldate.R
import app.foldate.split.SplitAccess
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Live mode: follows the hinge through a [PowerLink], runs [MotionSession], draws [VeilOverlay], holds the
 * screen's rotation around each animation and carries out Early wake. Everything runs on one high-priority
 * thread so the app's own UI can't make it stutter.
 */
class MotionService : Service(), Choreographer.FrameCallback {

    private lateinit var hub: MotionHub
    private lateinit var thread: HandlerThread
    private lateinit var handler: Handler
    private lateinit var session: MotionSession
    private val main = Handler(Looper.getMainLooper())

    /** Where the hinge comes from and screen switches go. */
    @Volatile private lateinit var link: PowerLink

    private var overlay: VeilOverlay? = null

    /** What the cover screen shows while both screens are lit. */
    private var cover: CoverScreen? = null
    private var sense: FoldSense? = null
    private var watch: AlwaysWatch? = null
    private var relaxed = false
    private var coverWorks = true
    @Volatile private var hot = false
    private val thermal = PowerManager.OnThermalStatusChangedListener {
        val now = it >= PowerManager.THERMAL_STATUS_SEVERE
        if (now != hot) {
            hot = now
            if (::handler.isInitialized) handler.post { look() }
        }
    }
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
    private var shownVisible = false
    private var shownPhase = VeilPhase.IDLE

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != Intent.ACTION_SCREEN_ON && intent.action != Intent.ACTION_SCREEN_OFF) {
                // Unlocked, on or off the charger, or battery saver: the always-on cover screen may come or go.
                handler.post { look() }
                return
            }
            val awake = intent.action == Intent.ACTION_SCREEN_ON
            handler.post {
                allow()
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
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
        })

        runCatching { getSystemService(PowerManager::class.java).addThermalStatusListener(thermal) }

        handler.post {
            try {
                overlay = VeilOverlay(
                    this,
                    crease = (application as FoldateApp).container.motion.crease,
                    onInner = { inner ->
                        Log.i(TAG, "animation window is on the ${if (inner) "inner" else "cover"} screen")
                        session.onInner(inner, now())
                        kick()
                    },
                    onTouch = { session.onTouch(now(), actions); perform(); kick() },
                )
                cover = CoverScreen(this)
                sense = FoldSense(this, handler).also { s ->
                    session.early.stillFor = { s.motion.stillFor(it) }
                    session.early.closedBy = { s.motion.closed() }
                    session.early.quick = { s.motion.quick(it) }
                }
                watch = AlwaysWatch(this, handler) { look() }.also { it.listen(settings.always.on) }
                rotation = RotationLock(this)
                val blur = when {
                    overlay?.blurWorks == true -> "Blur: Android's, in step with each frame"
                    overlay?.canBlur == true -> "Blur: One UI's"
                    else -> "Blur: off on this phone right now, so glass is tinted"
                }
                hub.setStatus { it.copy(overlayFlag = listOf(overlay?.samsungFlag.orEmpty(), blur).joinToString("\n")) }
            } catch (e: Exception) {
                Log.w(TAG, "overlay: ${e.message}")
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
                    watch?.listen(s.always.on)
                    if (::link.isInitialized) look()
                }
            }
        }

        connect()
        // Foldate mostly works without being opened, so look for updates from here too. The wait stands still while the
        // phone sleeps, so it's short; the updater keeps the time and asks GitHub about twice a day.
        scope.launch {
            val updater = (application as FoldateApp).container.updater
            while (true) {
                delay(UPDATE_CHECK_DELAY_MS)
                updater.checkInBackground()
                delay(UPDATE_CHECK_EVERY_MS)
            }
        }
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
        runCatching { getSystemService(PowerManager::class.java).removeThermalStatusListener(thermal) }
        // Let go of any request and remove the overlay on the motion thread before the link closes.
        val done = CountDownLatch(1)
        handler.post {
            session.shutdown(now(), actions)
            perform()
            choreographer?.removeFrameCallback(this)
            overlay?.detach()
            cover?.detach()
            sense?.listen(false)
            watch?.listen(false)
            handler.removeCallbacks(lookAgain)
            handler.removeCallbacks(releaseRotation)
            rotation?.release()
            done.countDown()
        }
        done.await(500, TimeUnit.MILLISECONDS)
        link.stop()
        thread.quitSafely()
        hub.setStatus { LiveStatus() }
        Log.i(TAG, "stopped")
        super.onDestroy()
    }

    // ── The feed (main thread) ───────────────────────────────────────────────

    private fun connect() {
        val kind = hub.linkKind
        val l = when (kind) {
            LinkKind.PHONE -> StandardLink(this)
            LinkKind.BRIDGE -> BridgeLink()
        }
        link = l
        handler.post {
            session.early.enabled = settings.earlyWake && l.canSwitchScreens
            session.estimated = !l.exactAngle
        }
        val waiting = if (kind == LinkKind.BRIDGE) WAITING_FOR_BRIDGE else "Starting…"
        hub.setStatus { LiveStatus(running = true, link = kind, feed = waiting, overlayFlag = it.overlayFlag) }
        Log.i(TAG, "feed: ${kind.label}")
        l.start(object : PowerLink.Listener {
            override fun onConnected(info: String) = connected(info)
            override fun onLine(line: String) = this@MotionService.onLine(line)
            override fun onDisconnected(why: String) = disconnected(why)
        })
    }

    // ── Feed events (feed threads) ───────────────────────────────────────────

    private fun connected(info: String) {
        Log.i(TAG, "connected: $info")
        hub.setStatus { it.copy(connected = true, feed = info, error = null) }
        // Start clean: let go of a request of ours a crash may have left behind, then learn this phone's state ids.
        link.run(DeviceStateCommand.Reset)
        link.run(DeviceStateCommand.PrintStates) { _, out ->
            val states = HingeLog.parseStates(out)
            link.run(DeviceStateCommand.PrintState) { _, cur ->
                val name = HingeLog.parseCurrentState(cur, states)
                handler.post {
                    session.states = states
                    session.coverAwake = isAwake()
                    // [StandardLink] only knows whether it can switch screens once it has started.
                    session.early.enabled = settings.earlyWake && link.canSwitchScreens
                    session.start(name)
                    relaxed = false
                    look()
                    Log.i(TAG, "states: $states, now ${name ?: "unknown"}")
                    hub.setStatus {
                        it.copy(
                            states = states.entries.sortedBy { e -> e.value }.joinToString { e -> "${e.key} ${e.value}" },
                            canSwitch = link.canSwitchScreens && states.containsKey("OPENED"),
                            canLightBoth = link.canSwitchScreens && states.containsKey(BOTH_STATE),
                            earlyWake = when {
                                !link.canSwitchScreens -> "This phone doesn't let Foldate switch screens"
                                states.containsKey("OPENED") -> "Ready (now ${name ?: "unknown"})"
                                else -> "This phone has no OPENED state"
                            },
                        )
                    }
                }
            }
        }
    }

    private fun onLine(line: String) {
        val at = now()
        handler.post {
            // All of it can change at any moment (a fold may lock the phone), and a fold starts on an angle line.
            allow()
            session.onLine(line, at, actions)
            takePicture()
            perform()
            sense?.listen(session.wantsMotion)
            scheduleWake()
            kick()
        }
    }

    /** What Foldate may do right now. */
    private fun allow() {
        val power = getSystemService(PowerManager::class.java)
        session.coverAwake = power.isInteractive
        session.veilAllowed = !getSystemService(KeyguardManager::class.java).isKeyguardLocked
        session.bothAllowed = link.canSwitchScreens && coverWorks && !hot && !power.isPowerSaveMode
        session.alwaysAllowed = watch?.allows(settings.always) ?: false
    }

    /** Something other than the hinge changed: see whether the always-on cover screen should come on or go off. */
    private fun look() {
        if (!::link.isInitialized) return
        allow()
        session.tickWake(now(), actions)
        perform()
        kick()
    }

    private val lookAgain = Runnable { look() }

    private fun disconnected(why: String) {
        Log.i(TAG, "disconnected: $why")
        handler.post {
            // The bridge resets the phone's state on its side when the connection drops.
            session.shutdown(now(), ArrayList())
            overlay?.detach()
            cover?.detach()
            holdRotation(false)
        }
        hub.setStatus {
            val feed = if (it.link == LinkKind.BRIDGE) {
                val lost = if (it.connected) " The connection dropped; the bridge reset the phone's screen state." else ""
                "$WAITING_FOR_BRIDGE$lost"
            } else {
                why
            }
            it.copy(connected = false, feed = feed)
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
        sense?.listen(session.wantsMotion)
        val ov = overlay
        if (ov != null) {
            if (frame.attached && !ov.attached) {
                try {
                    ov.attach()
                } catch (e: Exception) {
                    Log.w(TAG, "overlay: ${e.message}")
                    hub.setStatus { it.copy(error = e.message) }
                }
            }
            if (frame.attached) ov.show(frame, paletteFor(frame.look)) else if (ov.attached) ov.detach()
        }
        showCover(frame)
        holdRotation(frame.holdRotation)
        if (frame.visible && lastFrameNanos != 0L) session.noteFrame((frameTimeNanos - lastFrameNanos) / 1_000_000)
        logChanges(frame)
        if (frame.attached && ++debugCount % 6 == 0 && Log.isLoggable(TAG, Log.DEBUG)) {
            Log.d(TAG, "frame=${frameTimeNanos / 1_000_000} now=${now()} ${session.debugLine(frameTimeNanos / 1_000_000)}")
        }
        lastFrameNanos = if (frame.visible) frameTimeNanos else 0L

        val busy = frame.attached || session.early.pending || session.wantsMotion || session.early.wantsRest(now()) || (session.early.active && !session.early.held && !session.coverSteady)
        if (busy) choreographer?.postFrameCallback(this) else framing = false
        if (relaxed != session.coverSteady) {
            relaxed = session.coverSteady
            link.relax(relaxed)
        }
        // The phone took the always-on cover screen away: ask again later.
        val wait = session.early.stayAfter - now()
        if (!busy && session.early.stay && !session.early.resting && wait > 0) {
            handler.removeCallbacks(lookAgain)
            handler.postDelayed(lookAgain, wait + 50)
        }
        if (session.reportsVersion != publishedReports) {
            publishedReports = session.reportsVersion
            hub.setReports(session.reports)
        }
    }

    /** The cover screen's own window, while both screens are lit. */
    private fun showCover(frame: VeilFrame) {
        val c = cover ?: return
        if (!frame.coverLit) {
            c.detach()
            if (!session.early.pending) c.dropPicture()
            return
        }
        if (!c.attached) {
            val error = c.attach()
            if (error != null) {
                // Lit with nothing on it would be worse than off. Don't try again until the service restarts.
                Log.w(TAG, "cover screen: $error")
                coverWorks = false
                session.coverFailed(now(), actions)
                perform()
                return
            }
            Log.i(TAG, "both screens: drawing on display ${c.displayId}")
        }
        c.show(settings.cover, frame.coverOpen, frame.coverLight, settings.always, frame.coverRest)
    }

    /** Which opening or fold the last app picture was asked for. */
    private var pictured = false

    /**
     * For the "Your app" cover screen: one picture of the main screen, just before both screens are asked for. It
     * stays in memory until this opening or fold is over. Only with that look chosen, and only with Foldate split
     * screen on, which is what may take it.
     */
    private fun takePicture() {
        // Never for the always-on cover screen, which shows nothing of the app in use.
        val soon = session.early.both && !session.early.resting &&
            (session.early.pending || actions.any { it == WakeAction.RequestBoth })
        if (!soon) {
            if (!session.early.lit) pictured = false
            return
        }
        if (pictured || settings.cover.style != CoverStyle.APP) return
        pictured = true
        val folding = session.early.folding
        val from = now()
        cover?.dropPicture()
        SplitAccess.running()?.picture { bitmap ->
            handler.post {
                Log.i(TAG, "app picture: ${if (bitmap == null) "none" else "${bitmap.width}x${bitmap.height}"}, ${now() - from} ms")
                // Too late if the screens have already gone back to one.
                if (bitmap != null && (session.early.lit || session.early.pending)) cover?.picture(bitmap, folding)
            }
        }
    }

    /** One line when the animation appears, disappears or changes phase, so a log shows what the screen showed. */
    private fun logChanges(frame: VeilFrame) {
        if (frame.visible == shownVisible && frame.phase == shownPhase) return
        shownVisible = frame.visible
        shownPhase = frame.phase
        Log.i(
            TAG,
            String.format(
                Locale.US, "animation %s: %s %s, %.0f%% revealed",
                if (frame.visible) "showing" else "hidden", frame.phase, frame.motion, frame.progress * 100,
            ),
        )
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
        val l = link
        val opened = session.states["OPENED"]
        for (a in actions) {
            when (a) {
                WakeAction.Request -> if (opened != null) {
                    l.run(DeviceStateCommand.Request(opened))
                    l.note("early wake: asked for OPENED")
                }
                WakeAction.RequestBoth -> session.states[BOTH_STATE]?.let { id ->
                    l.run(DeviceStateCommand.Request(id))
                    l.note("both screens: asked for $BOTH_STATE")
                }
                WakeAction.RequestCover -> session.states[COVER_STATE]?.let { id ->
                    l.run(DeviceStateCommand.Request(id))
                    l.note("both screens: asked for $COVER_STATE")
                }
                is WakeAction.Release -> {
                    l.run(DeviceStateCommand.Reset)
                    l.note("early wake: let go (${a.reason})")
                }
            }
        }
        actions.clear()
        session.reports.firstOrNull()?.let { r ->
            if (r.number != lastNoted) {
                lastNoted = r.number
                val text = "${if (r.fold) "fold" else "unfold"} ${r.number}: ${r.summary()}"
                Log.i(TAG, text)
                l.note(text)
            }
        }
    }

    private var lastNoted = -1
    private var debugCount = 0
    private var publishedReports = -1

    private fun isAwake() = getSystemService(PowerManager::class.java).isInteractive

    private fun now() = SystemClock.uptimeMillis()

    private fun notification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Fold and unfold animation", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Shown while Foldate follows the hinge. Android needs it to keep the animation running."
                setShowBadge(false)
            },
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, MotionService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Fold animation is on")
            .setContentText("Following the hinge")
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, "Turn off", stop).build())
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val TAG = "FoldateMotion"
        private const val CHANNEL = "live_motion"
        private const val NOTIFICATION_ID = 7
        private const val ACTION_STOP = "app.foldate.motion.STOP"
        private const val WAITING_FOR_BRIDGE = "Waiting for the bridge on your Mac…"
        private const val UPDATE_CHECK_DELAY_MS = 60_000L
        private const val UPDATE_CHECK_EVERY_MS = 30 * 60_000L

        fun start(context: Context) {
            context.startForegroundService(Intent(context, MotionService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, MotionService::class.java))
        }
    }
}
