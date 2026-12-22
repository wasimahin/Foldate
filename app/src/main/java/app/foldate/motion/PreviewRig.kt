// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.motion

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Drives the real [MotionSession] inside the app so the preview shows exactly what live mode would draw.
 * The hinge is fed the way the Fold 8 reports it: 11° steps, about 7 a second. A simulated One UI switches
 * to the inner screen 0.1 s after Early wake asks, or at 90° by itself, and back to the cover screen at 0°.
 */
class PreviewRig(settings: MotionSettings) {
    private val session = MotionSession(settings).apply { states = STATES }
    private val actions = ArrayList<WakeAction>()

    /** The veil's reveal progress; 1 when there's no veil. */
    var progress by mutableFloatStateOf(1f)
        private set
    var veil by mutableStateOf(false)
        private set
    var look by mutableStateOf(settings.unfold)
        private set
    var shownAngle by mutableFloatStateOf(0f)
        private set

    /** How fast the reveal is moving, in progress per second (moving glass catches more light). */
    var speed by mutableFloatStateOf(0f)
        private set

    /** Which screen is on: the inner screen, or the cover screen. */
    var inner by mutableStateOf(false)
        private set
    var phase by mutableStateOf(VeilPhase.IDLE)
        private set
    var motion by mutableStateOf(Motion.OPENING)
        private set
    var caption by mutableStateOf(IDLE_CAPTION)
        private set

    /** Bumped on every input, so an idle frame loop knows to start again. */
    var wake by mutableIntStateOf(0)
        private set

    /** Anything still moving or any timer running? When not, the preview stops drawing frames. */
    val busy: Boolean
        get() = script != null || switchAt >= 0 ||
            abs(hand - sent) >= STEP || (hand < 1f && sent in 1..STEP) || (hand > 179f && sent in 168..179) ||
            (phase != VeilPhase.IDLE && phase != VeilPhase.DONE) ||
            session.early.pending || (session.early.active && !session.early.held)

    /** Where the hand is (slider). */
    private var hand = 0f
    private var sent = 0
    private var sentAt = 0L
    private var base = "CLOSED"
    private var override = false
    private var switchAt = -1L
    private var switchWant = false
    private var script: List<Pair<Long, Int>>? = null
    private var scriptAt = 0L
    private var scriptIndex = 0
    private var unfolds = 0
    private var folds = 0
    private val glideTrack = AngleTrack()

    init {
        session.start("CLOSED")
    }

    fun update(settings: MotionSettings) {
        session.settings = settings
    }

    /** The slider moved. */
    fun setHand(angle: Float, now: Long) {
        script = null
        hand = angle
        wake++
    }

    /** Play the next recorded unfold from the owner's phone, at real speed, from closed. */
    fun playUnfold(now: Long) {
        resetClosed(now)
        val rec = RECORDED_UNFOLDS[unfolds++ % RECORDED_UNFOLDS.size]
        play(rec, now)
    }

    /** Play the next recorded fold from the owner's phone, at real speed, from fully open. */
    fun playFold(now: Long) {
        resetOpen(now)
        val rec = RECORDED_FOLDS[folds++ % RECORDED_FOLDS.size]
        play(rec, now)
    }

    private fun play(rec: Pair<String, List<Pair<Long, Int>>>, now: Long) {
        script = rec.second
        scriptAt = now
        scriptIndex = 0
        caption = rec.first
        wake++
    }

    fun tick(now: Long) {
        // Recorded gesture.
        script?.let { s ->
            while (scriptIndex < s.size && now - scriptAt >= s[scriptIndex].first) {
                feed(s[scriptIndex].second, now)
                scriptIndex++
            }
            if (scriptIndex >= s.size) {
                script = null
                hand = sent.toFloat()
            }
        }
        // Manual: move toward the hand one sensor step at a time.
        if (script == null && now - sentAt >= SAMPLE_MS) {
            val diff = hand - sent
            when {
                abs(diff) >= STEP -> {
                    val next = if (abs(diff) < STEP * 1.5f) hand.roundToInt() else sent + if (diff > 0) STEP else -STEP
                    feed(next.coerceIn(0, 180), now)
                }
                hand < 1f && sent in 1..STEP -> feed(0, now)
                hand > 179f && sent in 168..179 -> feed(180, now)
            }
        }
        if (switchAt in 0..now) {
            switchAt = -1
            if (inner != switchWant) {
                inner = switchWant
                session.onInner(switchWant, now)
            }
        }
        val frame = session.frame(now, actions)
        handle(now)
        veil = frame.visible
        progress = if (frame.visible) frame.progress else 1f
        speed = frame.speed
        look = frame.look
        phase = frame.phase
        motion = session.motion
        shownAngle = if (glideTrack.isEmpty) sent.toFloat() else glideTrack.glide(now)
    }

    private fun feed(angle: Int, now: Long) {
        val prev = sent
        sent = angle
        sentAt = now
        if (prev == 0 && angle > 0) {
            // The lid switch: One UI commits TENT.
            base = "TENT"
            glideTrack.clear()
            signal(HingeSignal.Policy(1, "notifyLidSwitchChanged"), now)
            commit("TENT", now)
        }
        glideTrack.add(now, angle)
        signal(HingeSignal.Angle(angle), now)
        if (angle >= ONE_UI_OPENS && base != "OPENED") {
            base = "OPENED"
            signal(HingeSignal.Policy(3, "onSensorChanged"), now)
            if (!override) commit("OPENED", now)
            switchTo(true, now)
        }
        if (angle == 0) {
            base = "CLOSED"
            override = false
            signal(HingeSignal.Policy(0, "notifyLidSwitchChanged"), now)
            commit("CLOSED", now)
            switchTo(false, now)
            caption = "Closed. Open it again, or play a recording."
        }
    }

    private fun commit(name: String, now: Long) = signal(HingeSignal.Commit(STATES.getValue(name), name), now)

    private fun signal(s: HingeSignal, now: Long) {
        session.onSignal(s, now, actions)
        handle(now)
    }

    private fun handle(now: Long) {
        if (actions.isEmpty()) return
        val todo = actions.toList()
        actions.clear()
        for (a in todo) {
            when (a) {
                WakeAction.Request, WakeAction.RequestBoth -> {
                    override = true
                    commit("OPENED", now)
                    switchTo(true, now)
                }
                // The preview has no second screen, so it never lights both.
                WakeAction.RequestCover -> Unit
                is WakeAction.Release -> {
                    override = false
                    if (base != "OPENED" && base != "CLOSED") {
                        commit(base, now)
                        switchTo(false, now)
                    }
                }
            }
        }
    }

    private fun switchTo(wantInner: Boolean, now: Long) {
        switchWant = wantInner || override
        switchAt = now + SWITCH_MS
    }

    private fun resetClosed(now: Long) {
        clearSession(now)
        hand = 0f
        sent = 0
        base = "CLOSED"
        setInner(false, now)
        session.start("CLOSED")
        caption = IDLE_CAPTION
    }

    private fun resetOpen(now: Long) {
        clearSession(now)
        hand = 180f
        sent = 180
        base = "OPENED"
        setInner(true, now)
        session.start("OPENED")
        glideTrack.add(now, 180)
        signal(HingeSignal.Angle(180), now)
    }

    private fun clearSession(now: Long) {
        script = null
        override = false
        switchAt = -1
        glideTrack.clear()
        session.shutdown(now, actions)
        actions.clear()
    }

    private fun setInner(value: Boolean, now: Long) {
        switchWant = value
        if (inner != value) {
            inner = value
            session.onInner(value, now)
        }
    }

    companion object {
        private val STATES = mapOf("CLOSED" to 0, "TENT" to 1, "HALF_OPENED" to 2, "OPENED" to 3)
        private const val STEP = 11
        private const val SAMPLE_MS = 120L
        private const val SWITCH_MS = 100L
        private const val ONE_UI_OPENS = 90
        private const val IDLE_CAPTION = "Drag the hinge, or play a recorded fold or unfold."

        /** The owner's Fold 8, December 10, 2026: ms after the lid switch, hinge degrees (docs/data). */
        val RECORDED_UNFOLDS: List<Pair<String, List<Pair<Long, Int>>>> = listOf(
            "A slow unfold: 4.4 s to fully open" to listOf(
                0L to 5, 1082L to 15, 1722L to 26, 1881L to 36, 2202L to 48, 2441L to 60, 2642L to 71, 2802L to 83,
                3082L to 93, 3282L to 103, 3522L to 115, 3721L to 125, 3842L to 140, 4082L to 150, 4281L to 161,
                4442L to 172,
            ),
            "A normal unfold: 4.1 s" to listOf(
                0L to 6, 338L to 16, 579L to 27, 817L to 38, 1097L to 48, 1418L to 59, 1737L to 70, 1978L to 80,
                2178L to 90, 2498L to 100, 2738L to 112, 3017L to 124, 3297L to 134, 3658L to 144, 3978L to 154,
                4098L to 166,
            ),
            "A brisk unfold: 2.8 s" to listOf(
                3L to 4, 167L to 14, 384L to 24, 687L to 35, 887L to 46, 1126L to 56, 1287L to 67, 1446L to 77,
                1607L to 88, 1807L to 100, 1967L to 114, 2367L to 126, 2607L to 139, 2687L to 152, 2767L to 164,
                2848L to 177,
            ),
            "A quick flick: 0.7 s" to listOf(
                2L to 7, 144L to 24, 224L to 43, 305L to 61, 344L to 76, 424L to 92, 545L to 115, 624L to 139,
                664L to 149, 744L to 169,
            ),
            "Opened to about 60°, paused, then opened fully" to listOf(
                0L to 5, 180L to 16, 330L to 27, 470L to 38, 610L to 49, 760L to 60,
                1_360L to 71, 1_500L to 82, 1_640L to 93, 1_780L to 104, 1_920L to 116, 2_060L to 128,
            ),
            "Opened to about 60°, then rested" to listOf(
                0L to 5, 180L to 16, 330L to 27, 470L to 38, 610L to 49, 760L to 60,
            ),
        )

        /** The owner's Fold 8, December 11, 2026 (docs/data/fold8-live-0.2.0-2026-12-11.log). */
        val RECORDED_FOLDS: List<Pair<String, List<Pair<Long, Int>>>> = listOf(
            "A slow fold: 2.3 s" to listOf(
                0L to 163, 80L to 148, 160L to 134, 239L to 122, 359L to 111, 519L to 99, 599L to 89, 719L to 77,
                839L to 66, 959L to 53, 1401L to 42, 1839L to 31, 2039L to 21, 2279L to 10, 2400L to 0,
            ),
            "A normal fold: 0.9 s" to listOf(
                0L to 158, 40L to 147, 79L to 134, 119L to 120, 159L to 100, 199L to 86, 240L to 70, 320L to 56,
                399L to 42, 480L to 24, 560L to 12, 879L to 2, 950L to 0,
            ),
            "A quick fold: 0.3 s" to listOf(
                0L to 148, 39L to 129, 79L to 112, 119L to 87, 159L to 67, 200L to 37, 239L to 21, 279L to 8, 340L to 0,
            ),
            "Folded to about 90°, then rested (like Flex mode)" to listOf(
                0L to 165, 130L to 152, 260L to 140, 390L to 128, 520L to 116, 650L to 104, 780L to 93,
            ),
        )
    }
}
