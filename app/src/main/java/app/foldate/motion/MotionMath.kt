// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.motion

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin

/**
 * The last few hinge samples. The Fold 8's `lid_angle_fusion` writes a sample only when the hinge has moved
 * about 11° since the last one, so between samples the true angle is somewhere in the next step. [glide] moves
 * ahead within that step at the current speed, easing off as time passes without a new sample, so when the hand
 * stops the animation slows to a stop too instead of running on.
 */
class AngleTrack(private val stepDeg: Float = STEP_DEG) {
    private val times = LongArray(SIZE)
    private val angles = IntArray(SIZE)
    private var count = 0

    val isEmpty get() = count == 0
    val last get() = angles[(count - 1) % SIZE]
    val lastAt get() = times[(count - 1) % SIZE]
    var max = 0
        private set

    fun clear() {
        count = 0
        max = 0
    }

    fun add(atMs: Long, deg: Int) {
        if (count == 0 || deg > max) max = deg
        times[count % SIZE] = atMs
        angles[count % SIZE] = deg
        count++
    }

    /** Degrees per second over the recent samples (up to 3, at most [WINDOW_MS] apart). 0 if unknown. */
    fun velocity(): Float {
        if (count < 2) return 0f
        val newest = count - 1
        var oldest = newest
        for (k in 1..2) {
            val i = newest - k
            if (i < 0 || times[newest % SIZE] - times[i % SIZE] > WINDOW_MS) break
            oldest = i
        }
        if (oldest == newest) return 0f
        val dt = (times[newest % SIZE] - times[oldest % SIZE]).coerceAtLeast(1)
        return (angles[newest % SIZE] - angles[oldest % SIZE]) * 1000f / dt
    }

    /**
     * Best guess of the angle now: the last sample plus travel at the current speed, decaying with a time
     * constant of half the expected gap, so it approaches at most half a step and never runs on past a stop.
     */
    fun glide(nowMs: Long): Float {
        if (count == 0) return 0f
        val v = velocity()
        val dt = (nowMs - lastAt).coerceAtLeast(0) / 1000f
        val tau = expectedGapMs() / 1000f * 0.5f
        val lead = (v * tau * (1f - exp(-dt / tau))).coerceIn(-stepDeg * LEAD, stepDeg * LEAD)
        return (last + lead).coerceIn(0f, 180f)
    }

    /** When the next sample should arrive if the hinge keeps its speed. */
    fun expectedGapMs(): Float {
        val v = abs(velocity())
        return if (v < 1f) 400f else (stepDeg / v * 1000f).coerceIn(80f, 900f)
    }

    companion object {
        const val STEP_DEG = 11f
        private const val SIZE = 8
        private const val WINDOW_MS = 700
        private const val LEAD = 0.5f
    }
}

/** A critically damped spring, solved exactly so any frame time is stable. */
class Spring(var value: Float = 0f, var velocity: Float = 0f) {
    fun snap(to: Float) {
        value = to
        velocity = 0f
    }

    fun step(target: Float, omega: Float, dtSec: Float) {
        if (dtSec <= 0f) return
        val e = value - target
        val c = velocity + omega * e
        val decay = exp(-omega * dtSec)
        value = target + (e + c * dtSec) * decay
        velocity = (velocity - omega * c * dtSec) * decay
    }
}

/** Above this the screen is clear while folding: the first hinge sample after leaving 180° starts the cover. */
const val FOLD_CLEAR_DEG = 168f

/**
 * Folding: hinge angle to how much is still revealed. 1 where the fold began ([topDeg]), 0 (covered) 20° above the reveal range's start, so a fold from half open covers in
 * proportion too. Eased the other way round from [revealFor], so the cover starts promptly.
 */
fun foldRevealFor(angle: Float, range: RevealRange, topDeg: Float = FOLD_CLEAR_DEG): Float {
    val bottom = range.fromDeg + 20f
    val top = topDeg.coerceAtLeast(bottom + 30f)
    val x = ((angle - bottom) / (top - bottom)).coerceIn(0f, 1f)
    return x.pow(1.5f)
}

/** The fold top that makes [foldRevealFor] give [shown] at [angle]: a fold that turns back starts where it is. */
fun foldTopFor(angle: Float, shown: Float, range: RevealRange): Float {
    val bottom = range.fromDeg + 20f
    val x = shown.coerceIn(0f, 1f).pow(1f / 1.5f)
    if (x <= 0.01f || angle <= bottom) return FOLD_CLEAR_DEG
    return (bottom + (angle - bottom) / x).coerceIn(bottom + 30f, 720f)
}

/** Hinge angle to reveal progress, 0 to 1. Eased so the reveal starts promptly and settles gently. */
fun revealFor(angle: Float, range: RevealRange): Float = revealBetween(angle, range.fromDeg, range.toDeg)

/** Hinge angle to reveal progress over [from]..[to], eased like [revealFor]. */
fun revealBetween(angle: Float, from: Float, to: Float): Float {
    val x = ((angle - from) / (to - from).coerceAtLeast(1f)).coerceIn(0f, 1f)
    return 1f - (1f - x).pow(1.5f)
}

/**
 * The hinge range an unfold reveals over, fixed when the inner screen is ready. Normally the chosen [range]. When
 * the screen came on after the range ended (no Early wake: One UI switches at about 92°), the reveal starts
 * where the hinge is and runs on towards fully open, so there's still a stretch of the hand's movement to follow.
 */
fun revealSpan(readyDeg: Float, range: RevealRange): ClosedFloatingPointRange<Float> {
    if (readyDeg < range.toDeg) return range.fromDeg..range.toDeg
    val to = maxOf(range.toDeg, minOf(readyDeg + LATE_SPAN_DEG, LATE_END_DEG), readyDeg + MIN_SPAN_DEG)
    return readyDeg..to
}

/** Both screens lit: how far the cover screen's picture has gone towards the inner screen, 0 shut to 1 open. */
fun coverOpenFor(angle: Float): Float {
    val x = ((angle - COVER_FULL_DEG) / (COVER_DIM_DEG - COVER_FULL_DEG)).coerceIn(0f, 1f)
    return x * x * (3f - 2f * x)
}

/**
 * Both screens lit: how bright the cover screen is. Full while the phone is nearly shut. Unless [look] is a dark one
 * it's never quite black, so it visibly stays lit until the phone is completely open.
 */
fun coverLightFor(open: Float, look: CoverLook): Float =
    1f - open * if (look.style == CoverStyle.DARK) 1f else look.dim * COVER_MAX_DIM

private const val COVER_FULL_DEG = 15f
private const val COVER_DIM_DEG = 150f

/** The dimmest an open phone's cover screen gets with the slider all the way up: still just lit. */
const val COVER_MAX_DIM = 0.92f

/** The floor under a late reveal when the angle is estimated: eased out over [LATE_REVEAL_MS], whatever the estimate does. */
fun timedReveal(sinceMs: Long): Float {
    val x = (sinceMs / LATE_REVEAL_MS.toFloat()).coerceIn(0f, 1f)
    return 1f - (1f - x).pow(2f)
}

private const val LATE_SPAN_DEG = 50f
private const val LATE_END_DEG = 160f
private const val MIN_SPAN_DEG = 20f
const val LATE_REVEAL_MS = 450L

/**
 * Where the always-on cover screen's text sits in [minute]: on a circle of 5% of [unit], or half that, in steps that
 * don't repeat for 24 minutes, so no pixel stays lit for long.
 */
internal fun textNudge(minute: Long, unit: Float): Pair<Float, Float> {
    val step = (minute * 7 % 24).toInt()
    val angle = step * PI / 12
    val reach = unit * if (step % 2 == 0) 0.05f else 0.025f
    return reach * cos(angle).toFloat() to reach * sin(angle).toFloat()
}
