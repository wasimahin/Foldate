// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.split

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.ClipData
import android.content.ClipDescription
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Point
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.Toast
import app.foldate.BuildConfig
import app.foldate.FoldateApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.lang.ref.WeakReference

/**
 * What Side Home needs. Turned on in Android's Accessibility settings, this service:
 *
 * - reads which app is on screen, or where a split's halves are, from the window list (window positions and the
 *   package name each belongs to; never what's in them, except the one picture [picture] takes when asked);
 * - draws a bar under each half of a split ([SideBars]) and passes a tap on a bar on to the app beneath;
 * - when you swipe up a bar, or tap the Side Home tile, puts Side Home into that half or beside that app
 *   ([SideHop], or by dropping it there like an app dragged from the taskbar);
 * - and works the divider's own controls for Side Home's "Full screen" and "Swap".
 *
 * It does nothing else. With the bars off and the tile out of Quick Settings, the system sends it nothing at all.
 */
class SplitAccess : AccessibilityService() {
    private val container by lazy { (application as FoldateApp).container }
    private val main = Handler(Looper.getMainLooper())

    /** Reading the window list asks the system, which can take a while mid-transition; that runs here, off the main thread. */
    private val reader = HandlerThread("FoldateSplitRead").apply { start() }
    private val background = Handler(reader.looper)

    /** Until then (uptime ms), the screen is changing because of the tile, so there's no need to look. */
    @Volatile private var quietUntil = 0L
    private var scope: CoroutineScope? = null
    private var bars: SideBars? = null
    private var hopMisses = 0
    @Volatile private var homes: Set<String> = setOf(SYSTEM_UI)
    @Volatile private var homesAt = 0L
    private var dropSource: View? = null

    /** Package names by window id; looking one up asks the app's window, so each is asked once. Reader thread only. */
    private val packages = HashMap<Int, String>()
    private val readNow = Runnable { refresh() }
    private val readSettled = Runnable { refresh() }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = WeakReference(this)
        val s = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        scope = s
        bars = SideBars(this, { pane, split -> open(pane, split) }, ::passTap)
        s.launch {
            container.sideHome.state.collect {
                listen(it.watching)
                schedule(0)
            }
        }
        // Side Home's app list, ready before the first swipe or tap.
        s.launch { container.sideHome.state.map { it.watching }.distinctUntilChanged().filter { it }.collect { container.launchables.all() } }
        // The home screen and Recents are never "an app" to put Side Home beside.
        background.post { homes = homeApps() }
        _connected.value = true
        Log.i(TAG, "connected")
        // Just turned on from Foldate's setup: back to Foldate.
        SetupReturn.serviceConnected(this)
    }

    /** With the bars off and the tile out of Quick Settings, the system sends this nothing at all. */
    private fun listen(on: Boolean) {
        val info = serviceInfo ?: return
        val types = if (on) AccessibilityEvent.TYPE_WINDOWS_CHANGED else 0
        if (info.eventTypes == types) return
        info.eventTypes = types
        serviceInfo = info
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED) schedule(READ_DELAY_MS)
    }

    override fun onInterrupt() = Unit

    /**
     * One picture of the main screen, for the cover screen's "Your app" look, which is off unless chosen. [done] gets
     * null when there's none to show: Android refused, or the app hides itself from screenshots and came out black.
     * It's only handed back, never written anywhere.
     */
    fun picture(done: (Bitmap?) -> Unit) {
        val callback = object : TakeScreenshotCallback {
            override fun onSuccess(screenshot: ScreenshotResult) {
                val buffer = screenshot.hardwareBuffer
                val bitmap = runCatching { Bitmap.wrapHardwareBuffer(buffer, screenshot.colorSpace) }.getOrNull()
                buffer.close()
                done(bitmap?.takeUnless(::allBlack))
            }

            override fun onFailure(errorCode: Int) {
                Log.i(TAG, "picture refused: $errorCode")
                done(null)
            }
        }
        runCatching { takeScreenshot(Display.DEFAULT_DISPLAY, { background.post(it) }, callback) }.onFailure { done(null) }
    }

    /** Looks at a grid of points only. */
    private fun allBlack(bitmap: Bitmap): Boolean {
        val copy = bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: return true
        val black = (1 until BLACK_GRID).all { y ->
            (1 until BLACK_GRID).all { x ->
                copy.getPixel(copy.width * x / BLACK_GRID, copy.height * y / BLACK_GRID) and 0xFFFFFF == 0
            }
        }
        copy.recycle()
        return black
    }

    override fun onUnbind(intent: Intent?): Boolean {
        shutDown()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        shutDown()
        reader.quitSafely()
        super.onDestroy()
    }

    private fun shutDown() {
        if (instance?.get() === this) instance = null
        main.removeCallbacksAndMessages(null)
        background.removeCallbacksAndMessages(null)
        scope?.cancel()
        scope = null
        bars?.detach()
        bars = null
        removeDropSource()
        scene = null
        _connected.value = false
    }

    /**
     * Reads soon, without letting a stream of events push the read back, then once more after the windows go quiet:
     * apps can rejoin the window list at the end of a transition without another event.
     */
    /** The app in the other half than [side], if a split is on screen and that half is known. */
    fun beside(side: Side): String? = scene?.takeUnless { it.single }?.other(side)?.pkg?.takeIf { it != packageName }

    private fun schedule(delay: Long) {
        val quiet = quietUntil - SystemClock.uptimeMillis()
        if (!background.hasCallbacks(readNow)) background.postDelayed(readNow, maxOf(delay, quiet))
        background.removeCallbacks(readSettled)
        background.postDelayed(readSettled, maxOf(SETTLE_MS, quiet))
    }

    /** On the reader thread: reads the screen, and hands it to the main thread. */
    private fun refresh() {
        if (SystemClock.uptimeMillis() < quietUntil) return schedule(0)
        background.removeCallbacks(readNow)
        val settings = container.sideHome.state.value
        val now = if (settings.watching) read() else null
        main.post {
            if (scope == null) return@post
            // Bars under the halves of a split; none while the shade, Recents or the keyboard is up.
            bars?.show(if (settings.bars && now?.covered == false) now.split else null)
            // What the tile acts on: what was on screen before the shade came down over it.
            val was = scene
            if (now == null) scene = null else if (!now.covered) scene = now.split ?: now.single
            if (BuildConfig.DEBUG && scene != was) {
                Log.d(TAG, "${if (scene?.single == true) "one app" else "split"}: ${scene?.panes?.joinToString { "${it.side}=${it.pkg}" }}")
            }
        }
    }

    /** What's on screen: a split, or one app filling it; [covered] while the shade, Recents or the keyboard is up. */
    private class Reading(val split: SplitSnapshot?, val single: SplitSnapshot?, val covered: Boolean)

    private fun read(): Reading? {
        val list = runCatching { windows }.getOrNull() ?: return null
        val seen = HashSet<Int>()
        val rect = Rect()
        val wins = list.map { w ->
            seen += w.id
            w.getBoundsInScreen(rect)
            val kind = when {
                w.isInPictureInPictureMode -> Win.Kind.OTHER
                w.type == AccessibilityWindowInfo.TYPE_APPLICATION -> Win.Kind.APP
                w.type == AccessibilityWindowInfo.TYPE_SPLIT_SCREEN_DIVIDER -> Win.Kind.DIVIDER
                w.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD -> Win.Kind.KEYBOARD
                w.type == AccessibilityWindowInfo.TYPE_SYSTEM -> Win.Kind.SYSTEM
                else -> Win.Kind.OTHER
            }
            val pkg = if (kind == Win.Kind.APP) packages[w.id] ?: packageOf(w)?.also { packages[w.id] = it } else null
            Win(kind, Box(rect.left, rect.top, rect.right, rect.bottom), pkg, w.title?.toString(), w.layer, w.isFocused)
        }
        packages.keys.retainAll(seen)
        val display = screen()
        // Someone may have switched home screen apps.
        if (SystemClock.uptimeMillis() - homesAt > HOMES_STALE_MS) homes = homeApps()
        val split = WindowSplit.split(wins, display, packageName)
        val single = if (split == null && large(display)) WindowSplit.fullScreen(wins, display, packageName, homes) else null
        if (BuildConfig.DEBUG) {
            Log.v(TAG, "read ${if (split != null) "split" else if (single != null) "one app" else "-"}: " + wins.joinToString { "${it.kind}:${it.pkg ?: it.title}@${it.bounds.left},${it.bounds.top},${it.bounds.right},${it.bounds.bottom}" })
        }
        return Reading(split, single, WindowSplit.covered(wins, display))
    }

    /** The inner screen, not the cover screen: one app on the cover screen has no room for another beside it. */
    private fun large(display: Box) = minOf(display.width, display.height) / resources.displayMetrics.density >= LARGE_DP

    /**
     * The home screen app in use (it also shows Recents), and System UI. Not every app with a "home" screen: Settings
     * has one, for while the phone starts up.
     */
    private fun homeApps(): Set<String> {
        homesAt = SystemClock.uptimeMillis()
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val current = runCatching {
            packageManager.resolveActivity(home, PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong()))
                ?.activityInfo?.packageName
        }.getOrNull()
        return setOfNotNull(current, SYSTEM_UI)
    }

    private fun packageOf(w: AccessibilityWindowInfo): String? = runCatching { w.root?.packageName?.toString() }.getOrNull()

    private fun screen(): Box {
        val b = getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds
        return Box(b.left, b.top, b.right, b.bottom)
    }

    // ── Side Home into a half ────────────────────────────────────────────────

    /**
     * A stepping stone didn't land in a half. Android 16 and up refuse "beside" for a second after a split forms, and
     * some phones never place it the way stock Android does (Android 17's three-app split has nowhere it sends it).
     * Once the stone has gone, if the split is still there, Side Home is dragged in instead; after two misses in a
     * row, from then on.
     */
    fun hopMissed(side: Side, tries: Int = 2) {
        background.postDelayed({
            val now = read()?.split
            main.post {
                val pane = now?.pane(side)
                when {
                    pane != null -> {
                        hopMisses++
                        Log.w(TAG, "hop missed ($hopMisses in a row); dragging Side Home in")
                        if (hopMisses >= HOP_MISSES_TO_SWITCH) container.sideHome.placement = Placement.DROP
                        open(pane, now, Placement.DROP)
                    }
                    // The stone may not have left the window list yet.
                    tries > 1 -> hopMissed(side, tries - 1)
                    else -> Log.w(TAG, "hop missed and the split has gone")
                }
            }
        }, HOP_GONE_MS)
    }

    /** A stepping stone landed in a half. */
    fun hopLanded() {
        hopMisses = 0
    }

    /**
     * What the Quick Settings tile acts on: the split or the one app that was on screen before the shade came down,
     * or null for the home screen (or nothing Side Home can go beside). Main thread.
     */
    var scene: SplitSnapshot? = null
        private set

    /**
     * From the Quick Settings tile: closes the shade, then opens Side Home beside the app you're using. One app on
     * screen moves to the left and Side Home takes the right. In a split, every half gets its own Side Home, each
     * keeping its app for Back: back on the side you want to keep, and pick a new app on the other.
     */
    fun besideCurrent() {
        performGlobalAction(GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE)
        tryBeside(SystemClock.uptimeMillis() + SHADE_WAIT_MS)
    }

    private fun tryBeside(until: Long) {
        background.postDelayed({
            val r = read()
            main.post {
                val target = r?.takeUnless { it.covered }?.let { it.split ?: it.single }
                when {
                    // The shade's window lingers a moment after it's gone from the list; let it finish.
                    target != null && target.single -> main.postDelayed({ open(target.panes.last(), target) }, SHADE_SETTLE_MS)
                    target != null -> main.postDelayed({ fillSplit(target) }, SHADE_SETTLE_MS)
                    SystemClock.uptimeMillis() < until -> tryBeside(until)
                    else -> {
                        Log.w(TAG, "tile: no app to open Side Home beside")
                        couldNotOpen()
                    }
                }
            }
        }, SHADE_POLL_MS)
    }

    /**
     * In a split: Side Home into each half in turn (the one you're not using first), each remembering the app it
     * covers so Back brings that app back. One at a time, since each placement changes the split the next one reads.
     */
    private fun fillSplit(split: SplitSnapshot) {
        val pane = split.panes.filter { !isSideHome(it) }.minByOrNull { if (it.side == split.focused) 1 else 0 }
        if (pane == null) {
            Log.i(TAG, "tile: Side Home is in every half already")
            return
        }
        fillingUntil = SystemClock.uptimeMillis() + PLACE_WAIT_MS
        open(pane, split)
        whenPlaced(pane.side, fillingUntil)
    }

    /** Until when the tile is filling a split with Side Homes (a missed stepping stone's retry included). */
    private var fillingUntil = 0L

    /** Once Side Home shows in [side], goes on to the next half that still has an app. */
    private fun whenPlaced(side: Side, until: Long) {
        background.postDelayed({
            val now = read()?.split
            main.post {
                when {
                    now?.pane(side)?.let(::isSideHome) == true -> fillSplit(now)
                    SystemClock.uptimeMillis() < until -> whenPlaced(side, until)
                    // A drop that fails says so itself.
                    else -> Log.w(TAG, "tile: Side Home didn't show in the $side half")
                }
            }
        }, PLACE_POLL_MS)
    }

    /** A tap on a bar, passed on to the app under it. */
    private fun passTap(x: Float, y: Float): Boolean {
        val tap = GestureDescription.StrokeDescription(android.graphics.Path().apply { moveTo(x, y) }, 0, TAP_MS)
        return dispatchGesture(GestureDescription.Builder().addStroke(tap).build(), null, null)
    }

    /** Says so, rather than leaving a tap on the tile with nothing to show for it. */
    private fun couldNotOpen() {
        Toast.makeText(this, "Side Home couldn't open here. Try the tile again.", Toast.LENGTH_SHORT).show()
    }

    private fun isSideHome(p: Pane) = p.pkg == packageName && p.task.activity == SideHomeActivity::class.java.name

    private fun open(pane: Pane, split: SplitSnapshot, how: Placement = container.sideHome.placement) {
        // The screen is about to change on purpose; look again once it has.
        quietUntil = SystemClock.uptimeMillis() + QUIET_MS
        schedule(0)
        // With Side Home going into every half, the app beside this one is about to go too.
        val filling = SystemClock.uptimeMillis() < fillingUntil
        val other = split.other(pane.side).takeUnless { filling || it == null || isSideHome(it) }
        // One app on its own moves over (only a drop does that); Back then closes Side Home and gives it the screen.
        val home = SideHomeActivity.intent(this, side = pane.side, other = other?.pkg, previous = pane.pkg.takeUnless { split.single })
        when {
            split.single || how == Placement.DROP -> drop(pane, home)
            else -> SideHop.open(this, pane.side, home)
        }
    }

    /**
     * Drops Side Home into [pane]'s half the way an app dragged from the taskbar is dropped: a system app-drag of
     * Side Home, carried there by a short touch. Android (and One UI) then swaps just that half.
     */
    private fun drop(pane: Pane, home: Intent, attempt: Int = 0) {
        removeDropSource()
        // The drop may send the old app out of the half, so Back reopens it.
        home.putExtra(SideHomeActivity.EXTRA_REOPEN_ON_BACK, true)
        val sent = PendingIntent.getActivity(this, DROP_REQUEST, home, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val clip = ClipData(
            ClipDescription(WindowSplit.SIDE_HOME_TITLE, arrayOf(MIME_ACTIVITY)),
            ClipData.Item(Intent().putExtra(EXTRA_PENDING_INTENT, sent).putExtra(Intent.EXTRA_USER, Process.myUserHandle())),
        )
        val b = pane.bounds
        val size = (48 * resources.displayMetrics.density).toInt()
        val from = Point(b.centerX, b.bottom - b.height / 4)
        val to = Point(b.centerX, b.centerY)
        var dragging = false
        val source = object : View(this) {
            // Invisible, and touched only by the gesture below.
            @SuppressLint("ClickableViewAccessibility")
            override fun onTouchEvent(e: MotionEvent): Boolean {
                if (e.actionMasked == MotionEvent.ACTION_DOWN && !dragging) {
                    dragging = startDragAndDrop(clip, Invisible(), null, View.DRAG_FLAG_GLOBAL)
                    Log.i(TAG, "drag started: $dragging")
                }
                return true
            }
        }
        val lp = LayoutParams(
            size, size, LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_LAYOUT_IN_SCREEN or LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = from.x - size / 2
            y = from.y - size / 2
            title = "Foldate Side Home drop"
        }
        // Next to nothing, but drawn: a window takes touches only once it has a frame on screen.
        source.setBackgroundColor(Color.argb(1, 0, 0, 0))
        val wm = getSystemService(WindowManager::class.java)
        if (runCatching { wm.addView(source, lp) }.isFailure) return
        dropSource = source
        // Pressed a moment, then carried to the middle of the half: shorter and One UI ignores the drop.
        val press = GestureDescription.StrokeDescription(
            android.graphics.Path().apply { moveTo(from.x.toFloat(), from.y.toFloat()) }, 0, PRESS_MS, true,
        )
        var pressed = false

        /**
         * Once the press is in: carries the drag to the middle of the half, or, if no drag has started, tries again.
         * The press can be reported done before the touch reaches the source (the first time after Foldate starts,
         * its window may not take touches yet), so this waits a moment for the drag first.
         */
        fun carryOrRetry(waited: Long) {
            if (dropSource !== source) return
            if (!dragging && waited < DRAG_WAIT_MS) {
                main.postDelayed({ carryOrRetry(waited + DRAG_POLL_MS) }, DRAG_POLL_MS)
                return
            }
            if (!dragging) {
                Log.w(TAG, "drop: press didn't start a drag${if (attempt < DROP_RETRIES) "; again" else ""}")
                // Lift the finger that's still down, then try again.
                dispatchGesture(GestureDescription.Builder().addStroke(press.continueStroke(
                    android.graphics.Path().apply { moveTo(from.x.toFloat(), from.y.toFloat()) }, 0, TAP_MS, false,
                )).build(), null, null)
                removeDropSource()
                if (attempt < DROP_RETRIES) main.postDelayed({ drop(pane, home, attempt + 1) }, DROP_RETRY_MS) else couldNotOpen()
                return
            }
            Log.d(TAG, "drop: pressed")
            val carry = press.continueStroke(
                android.graphics.Path().apply {
                    moveTo(from.x.toFloat(), from.y.toFloat())
                    lineTo(to.x.toFloat(), to.y.toFloat())
                },
                0, CARRY_MS, true,
            )
            // Held still over the half before letting go, so the system has its drop zone in place.
            val hold = carry.continueStroke(
                android.graphics.Path().apply {
                    moveTo(to.x.toFloat(), to.y.toFloat())
                    lineTo(to.x + 1f, to.y.toFloat())
                },
                0, HOLD_MS, false,
            )
            dispatchGesture(GestureDescription.Builder().addStroke(carry).build(), object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    dispatchGesture(GestureDescription.Builder().addStroke(hold).build(), null, null)
                }
            }, null)
            main.postDelayed({ removeDropSource() }, CARRY_MS + HOLD_MS + DROP_CLEANUP_MS)
        }

        val pressNow = Runnable {
            if (pressed || dropSource !== source) return@Runnable
            pressed = true
            val sentPress = dispatchGesture(GestureDescription.Builder().addStroke(press).build(), object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) = carryOrRetry(0)

                override fun onCancelled(gestureDescription: GestureDescription?) {
                    Log.w(TAG, "drop: press cancelled")
                    removeDropSource()
                    if (attempt < DROP_RETRIES) main.postDelayed({ drop(pane, home, attempt + 1) }, DROP_RETRY_MS) else couldNotOpen()
                }
            }, null)
            Log.d(TAG, "drop: press at $from sent=$sentPress")
        }
        // Pressed once the system lists the window: then touches there reach it.
        whenListed(source, from) { pressNow.run() }
    }

    /**
     * Runs [then] once the window list shows [source]'s window over [at], a frame later. The list comes from the same
     * place input does, so a press before then can miss the window (the first time after Foldate starts, often).
     */
    private fun whenListed(source: View, at: Point, waited: Long = 0, then: () -> Unit) {
        if (dropSource !== source) return
        val rect = Rect()
        val listed = runCatching { windows }.getOrNull().orEmpty().any { w ->
            w.type == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY && rect.also { w.getBoundsInScreen(it) }.contains(at.x, at.y)
        }
        when {
            listed -> source.postDelayed(then, INPUT_READY_MS)
            waited >= LISTED_WAIT_MS -> {
                Log.w(TAG, "drop: source not listed after ${waited}ms; pressing anyway")
                then()
            }
            else -> main.postDelayed({ whenListed(source, at, waited + LISTED_POLL_MS, then) }, LISTED_POLL_MS)
        }
    }

    private fun removeDropSource() {
        val v = dropSource ?: return
        dropSource = null
        runCatching { getSystemService(WindowManager::class.java).removeViewImmediate(v) }
    }

    /** No picture follows the touch: it's the service's, not yours. */
    private class Invisible : View.DragShadowBuilder() {
        override fun onProvideShadowMetrics(size: Point, touch: Point) {
            size.set(1, 1)
            touch.set(0, 0)
        }

        override fun onDrawShadow(canvas: Canvas) = Unit
    }

    // ── The divider ─────────────────────────────────────────────────────────

    /** The divider's own control that gives [keep]'s app the whole screen; false if it has none. */
    fun fullScreen(keep: Side): Boolean {
        val words = when (keep) {
            Side.LEFT -> listOf("left")
            Side.RIGHT -> listOf("right")
            Side.TOP -> listOf("top")
            Side.BOTTOM -> listOf("bottom")
            Side.MIDDLE -> return false
        }
        if (dividerAction { label -> words.any { it in label } && "full" in label }) return true
        // No such control (another language, say): drag the divider to the far edge, away from [keep].
        val d = divider() ?: return false
        val s = screen()
        val (tx, ty) = when (keep) {
            Side.LEFT -> s.right - 2 to d.centerY()
            Side.RIGHT -> s.left + 2 to d.centerY()
            Side.TOP -> d.centerX() to s.bottom - 2
            else -> d.centerX() to s.top + 2
        }
        val path = android.graphics.Path().apply {
            moveTo(d.exactCenterX(), d.exactCenterY())
            lineTo(tx.toFloat(), ty.toFloat())
        }
        return dispatchGesture(
            GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, DIVIDER_DRAG_MS)).build(),
            null, null,
        )
    }

    /** Swaps the two halves with the divider's own control. */
    fun swap(): Boolean {
        if (dividerAction { "swap" in it || "switch" in it }) return true
        // Stock Android swaps on a double tap of the divider.
        val d = divider() ?: return false
        val x = d.exactCenterX()
        val y = d.exactCenterY()
        val first = GestureDescription.StrokeDescription(android.graphics.Path().apply { moveTo(x, y) }, 0, TAP_MS)
        val second = GestureDescription.StrokeDescription(android.graphics.Path().apply { moveTo(x, y) }, DOUBLE_TAP_GAP_MS, TAP_MS)
        return dispatchGesture(GestureDescription.Builder().addStroke(first).addStroke(second).build(), null, null)
    }

    private fun divider(): Rect? = runCatching { windows }.getOrNull()
        ?.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_SPLIT_SCREEN_DIVIDER }
        ?.let { w -> Rect().also { w.getBoundsInScreen(it) } }

    /** Runs the first action on the divider (or anything in it) whose label passes [match], in lower case. */
    private fun dividerAction(match: (String) -> Boolean): Boolean {
        val (node, action) = dividerControls().firstOrNull { (_, a) -> a.label?.toString()?.lowercase()?.let(match) == true }
            ?: return false
        Log.i(TAG, "divider: ${action.label}")
        return node.performAction(action.id)
    }

    /** Every labelled control on the divider and the nodes inside it. */
    private fun dividerControls(): List<Pair<AccessibilityNodeInfo, AccessibilityNodeInfo.AccessibilityAction>> {
        val root = runCatching { windows }.getOrNull()
            ?.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_SPLIT_SCREEN_DIVIDER }?.root ?: return emptyList()
        val found = mutableListOf<Pair<AccessibilityNodeInfo, AccessibilityNodeInfo.AccessibilityAction>>()
        val queue = ArrayDeque<AccessibilityNodeInfo>().apply { add(root) }
        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            node.actionList.filter { it.label != null }.forEach { found += node to it }
            for (i in 0 until node.childCount) node.getChild(i)?.let(queue::add)
        }
        return found
    }

    /** The divider's labelled controls, for the logs (debug builds use this to learn a phone's divider). */
    fun dividerActions(): List<String> = dividerControls().map { (_, a) -> a.label.toString() }

    /** How Side Home gets into a half. */
    enum class Placement { HOP, DROP }

    companion object {
        private const val TAG = "FoldateSplitAccess"
        private const val SETTINGS_KEY = ":settings:fragment_args_key"
        private const val SETTINGS_ARGS = ":settings:show_fragment_args"
        private const val READ_DELAY_MS = 60L
        private const val QUIET_MS = 1_200L
        private const val SETTLE_MS = 700L
        private const val HOP_GONE_MS = 250L
        private const val SHADE_WAIT_MS = 1_500L
        private const val SHADE_POLL_MS = 120L
        private const val SHADE_SETTLE_MS = 250L

        /** How long one half's Side Home may take to show (a drop retries for about a second), and how often to look. */
        private const val PLACE_WAIT_MS = 4_000L
        private const val PLACE_POLL_MS = 120L
        private const val DROP_RETRIES = 3
        private const val DROP_RETRY_MS = 300L
        private const val DRAG_WAIT_MS = 160L
        private const val DRAG_POLL_MS = 20L
        private const val LARGE_DP = 600
        private const val HOMES_STALE_MS = 60_000L
        private const val SYSTEM_UI = "com.android.systemui"
        private const val HOP_MISSES_TO_SWITCH = 2
        private const val BLACK_GRID = 24
        private const val TAP_MS = 40L
        private const val DOUBLE_TAP_GAP_MS = 120L
        private const val PRESS_MS = 60L
        private const val INPUT_READY_MS = 34L
        private const val LISTED_WAIT_MS = 800L
        private const val LISTED_POLL_MS = 16L
        private const val CARRY_MS = 200L
        private const val HOLD_MS = 150L
        private const val DROP_CLEANUP_MS = 800L
        private const val DIVIDER_DRAG_MS = 450L
        private const val DROP_REQUEST = 31

        /** An app-drag, as the taskbar starts one (`ClipDescription.MIMETYPE_APPLICATION_ACTIVITY`). */
        private const val MIME_ACTIVITY = "application/vnd.android.activity"

        /** Where an app-drag carries what to open (`ClipDescription.EXTRA_PENDING_INTENT`). */
        private const val EXTRA_PENDING_INTENT = "android.intent.extra.PENDING_INTENT"

        private var instance: WeakReference<SplitAccess>? = null
        private val _connected = MutableStateFlow(false)

        /** Whether the service is running now. */
        val connected: StateFlow<Boolean> = _connected.asStateFlow()

        /** The running service, if any. */
        fun running(): SplitAccess? = instance?.get()

        /** Whether it's turned on in Accessibility settings (it may not have connected yet). */
        fun enabled(context: Context): Boolean {
            val me = ComponentName(context, SplitAccess::class.java)
            val list = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
            return list.split(':').any { ComponentName.unflattenFromString(it) == me }
        }

        /**
         * Opens Accessibility settings at Foldate split screen. Settings starts afresh, so it doesn't reopen on
         * whatever page it was left on. Stock Android opens a service's own page only for system apps (it shows the
         * list instead, and loses the highlight), so there the list opens with Foldate's entry highlighted. One UI
         * lists downloaded services on a page of their own, so on Galaxy phones the service's page is tried first.
         */
        fun openSettings(context: Context) {
            val me = ComponentName(context, SplitAccess::class.java).flattenToString()
            if (Build.MANUFACTURER.equals("samsung", ignoreCase = true)) {
                val details = Intent("android.settings.ACCESSIBILITY_DETAILS_SETTINGS")
                    .putExtra(Intent.EXTRA_COMPONENT_NAME, me)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                if (runCatching { context.startActivity(details) }.isSuccess) return
            }
            // Otherwise the list, with Foldate's entry picked out where Settings supports that.
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                        .putExtra(SETTINGS_KEY, me)
                        .putExtra(SETTINGS_ARGS, Bundle().apply { putString(SETTINGS_KEY, me) })
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
                )
            }
        }
    }
}
