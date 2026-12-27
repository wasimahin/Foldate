// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.widgets.own

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.drawable.Animatable
import android.graphics.drawable.Drawable
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.Sensor
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.format.DateFormat
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import app.foldate.R
import app.foldate.split.AppPair
import app.foldate.widgets.OnGrid
import app.foldate.widgets.PlacedWidget
import java.util.Calendar
import java.util.TimeZone
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * One of Foldate's own widgets, live. It draws again only when something it shows has changed: the minute, the battery, a fold.
 * Like other widgets, it belongs to the thread it was made on. The cover screen's is the one the fold animation runs on, so
 * anything slow happens elsewhere.
 */
@SuppressLint("ViewConstructor")
class OwnView(context: Context, private val source: OwnSource, placed: PlacedWidget) : View(context), OnGrid {
    override var placed: PlacedWidget = placed
        set(value) {
            val before = field
            field = value
            if (before == value) return
            if (isAttachedToWindow && (before.own?.kind != value.own?.kind || before.own?.pair != value.own?.pair || before.own?.pictures != value.own?.pictures)) reload()
            if (before.own?.every != value.own?.every) tick()
            refresh()
        }

    /** Shows believable numbers where there are none yet, for choosing a widget. */
    var sample = false

    override var onHold: (() -> Unit)? = null

    /** What a tap opens: null while it's only for looking at. */
    var onOpen: ((Intent) -> Unit)? = null
    var onPair: ((AppPair) -> Unit)? = null

    private val home = Handler(Looper.myLooper()!!)
    private val painter = OwnPainter(context)
    private var scope: CoroutineScope? = null
    private var loading: Job? = null
    private var wallpaper = OwnLook.WHITE
    private var battery = BatteryNow(100)
    private var pairs: List<PairPicture>? = null
    private var picture: Drawable? = null

    /** Which picture is shown, and how many taps have moved it on. */
    private var shown = ""
    private var skipped = 0

    private var hingeAngle = 180f
    private var exact = false
    private var listening = false

    private val hinge = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            if (abs(event.values[0] - hingeAngle) < 0.5f) return
            hingeAngle = event.values[0]
            refresh()
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    private val ticker = Runnable { tick() }

    private val power = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (placed.own?.kind == Kind.BATTERY) refresh()
        }
    }

    init {
        isLongClickable = true
        isClickable = true
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val mine = CoroutineScope(SupervisorJob() + home.asCoroutineDispatcher())
        scope = mine
        context.registerReceiver(power, IntentFilter(Intent.ACTION_BATTERY_CHANGED), null, home, Context.RECEIVER_NOT_EXPORTED)
        mine.launch {
            wallpaper = withContext(OwnSource.READER) { source.wallpaper() }
            refresh()
        }
        mine.launch {
            source.changes.collect {
                // Comes once straight away, too.
                if (placed.own?.kind == Kind.PAIRS) reload()
                refresh()
            }
        }
        if (placed.own?.kind == Kind.PAIRS) pairs = source.knownPairs(placed.own?.pair) else reload()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        runCatching { context.unregisterReceiver(power) }
        scope?.cancel()
        scope = null
        home.removeCallbacks(ticker)
        listen(false)
        show(null)
        shown = ""
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        home.removeCallbacks(ticker)
        listen(isVisible && placed.own?.kind == Kind.HINGE)
        (picture as? Animatable)?.let { if (isVisible) it.start() else it.stop() }
        if (isVisible) tick()
    }

    private fun listen(on: Boolean) {
        if (on == listening) return
        val sensors = context.getSystemService(SensorManager::class.java) ?: return
        if (on) {
            val sensor = HingeNow.sensor(context) ?: return
            exact = HingeNow.isExact(sensor)
            listening = sensors.registerListener(hinge, sensor, SensorManager.SENSOR_DELAY_UI, home)
        } else {
            sensors.unregisterListener(hinge)
            listening = false
        }
    }

    /** A new minute, or time for the next picture. */
    private fun tick() {
        home.removeCallbacks(ticker)
        if (!isAttachedToWindow) return
        refresh()
        val spec = placed.own ?: return
        val every = if (spec.kind == Kind.PHOTO && spec.pictures.size > 1) minOf(spec.every.ms, MINUTE_MS) else MINUTE_MS
        if (spec.kind == Kind.PHOTO) loadPicture()
        home.postDelayed(ticker, every - System.currentTimeMillis() % every + 5)
    }

    private fun refresh() {
        if (placed.own?.kind == Kind.BATTERY || sample) battery = BatteryNow.read(context)
        // Sample numbers aren't to be read out as if they were real.
        contentDescription = if (sample) null else placed.own?.let { painter.describe(it, data()) }
        invalidate()
    }

    private fun reload() {
        val spec = placed.own ?: return
        when (spec.kind) {
            Kind.PAIRS -> {
                loading?.cancel()
                pairs = source.knownPairs(spec.pair)
                loading = scope?.launch {
                    pairs = source.pairPictures(spec.pair)
                    refresh()
                }
            }
            Kind.PHOTO -> loadPicture()
            else -> Unit
        }
    }

    private fun loadPicture() {
        val spec = placed.own ?: return
        if (width <= 0 || height <= 0) return
        val names = spec.pictures
        if (names.isEmpty()) {
            shown = ""
            return show(null)
        }
        // By the phone's own clock, so a new day's picture comes at midnight.
        val wall = System.currentTimeMillis().let { it + TimeZone.getDefault().getOffset(it) }
        val name = names[Math.floorMod(wall / spec.every.ms + skipped, names.size.toLong()).toInt()]
        val key = "$name $width $height"
        if (key == shown) return
        shown = key
        loading?.cancel()
        loading = scope?.launch {
            val next = withContext(OwnSource.READER) { source.pictures.load(name, width, height) }
            if (next == null) shown = ""
            show(next)
        }
    }

    private fun show(next: Drawable?) {
        (picture as? Animatable)?.stop()
        picture?.callback = null
        picture = next
        next?.callback = this
        (next as? Animatable)?.start()
        invalidate()
    }

    /** An animated picture asks for its next frame here. */
    override fun verifyDrawable(who: Drawable) = who === picture || super.verifyDrawable(who)

    override fun invalidateDrawable(who: Drawable) = if (who === picture) invalidate() else super.invalidateDrawable(who)

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (placed.own?.kind == Kind.PHOTO && isAttachedToWindow) loadPicture()
    }

    private fun data(): OwnData {
        val now = Calendar.getInstance()
        val kind = placed.own?.kind
        val counted = kind == Kind.SCREENS || kind == Kind.FOLDS
        val data = OwnData(
            now = now,
            battery = battery,
            folds = if (counted) source.folds.read() else FoldNow(listOf(FoldDay(0))),
            counting = source.isCounting,
            hinge = HingeNow(hingeAngle, exact),
            pairs = pairs,
            picture = picture,
            twentyFour = DateFormat.is24HourFormat(context),
        )
        return if (sample) data.sampled() else data
    }

    override fun onDraw(canvas: Canvas) {
        val spec = placed.own ?: return
        painter.draw(canvas, width.toFloat(), height.toFloat(), placed.w, placed.h, spec, spec.look ?: source.look.value, data(), wallpaper)
        if (painter.moving) postInvalidateOnAnimation()
    }

    // ── Taps ─────────────────────────────────────────────────────────────────

    private var tapX = 0f
    private var tapY = 0f

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (onOpen == null && onHold == null) return false
        tapX = event.x
        tapY = event.y
        return super.onTouchEvent(event)
    }

    override fun performLongClick(): Boolean {
        val then = onHold ?: return super.performLongClick()
        then()
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        val spec = placed.own ?: return false
        val open = onOpen ?: return false
        if (spec.opens == null && spec.kind == Kind.PAIRS) {
            // From a screen reader there's no place: the first one.
            val pair = (painter.pairSpots.firstOrNull { it.first.contains(tapX, tapY) } ?: painter.pairSpots.firstOrNull())?.second ?: return false
            performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
            onPair?.invoke(pair)
            return true
        }
        if (spec.opens == null && spec.kind == Kind.PHOTO && spec.pictures.size > 1) {
            skipped++
            loadPicture()
            return true
        }
        val intent = source.opens(spec) ?: return false
        performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
        open(intent)
        return true
    }

    // ── Screen readers ───────────────────────────────────────────────────────

    /** Each pair the widget shows, with its apps' names: a screen reader has no place to tap, so each gets an action. */
    private fun pairActions(): List<Triple<Int, String, AppPair>> {
        val spec = placed.own ?: return emptyList()
        if (onPair == null || spec.kind != Kind.PAIRS || spec.opens != null) return emptyList()
        return painter.pairSpots.zip(PAIR_ACTIONS.toList()).mapNotNull { (spot, id) ->
            val names = pairs?.firstOrNull { it.pair == spot.second }?.names ?: return@mapNotNull null
            Triple(id, "Open ${names.first} and ${names.second}", spot.second)
        }
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        val all = pairActions()
        val spec = placed.own
        val taps = onOpen != null && spec != null &&
            (all.isNotEmpty() || source.opens(spec) != null || spec.opens == null && spec.kind == Kind.PHOTO && spec.pictures.size > 1)
        // Nothing opens: don't offer it.
        if (!taps) {
            info.isClickable = false
            info.removeAction(AccessibilityAction.ACTION_CLICK)
        }
        if (all.size > 1) all.forEach { (id, label, _) -> info.addAction(AccessibilityAction(id, label)) }
    }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean {
        val pair = pairActions().firstOrNull { it.first == action }?.third ?: return super.performAccessibilityAction(action, arguments)
        onPair?.invoke(pair)
        return true
    }

    private companion object {
        val PAIR_ACTIONS = intArrayOf(R.id.pair_1, R.id.pair_2, R.id.pair_3)
        const val MINUTE_MS = 60_000L
    }
}
