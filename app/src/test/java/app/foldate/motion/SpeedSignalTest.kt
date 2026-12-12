// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.motion

import org.junit.Assert.assertTrue
import org.junit.Test

/** The speed the glass lights up with must follow the movement without flickering. */
class SpeedSignalTest {
    @Test
    fun speedFollowsTheHandSmoothlyAndSettles() {
        val s = MotionSession(MotionSettings(earlyWake = false))
        s.states = mapOf("CLOSED" to 0, "TENT" to 1, "OPENED" to 3)
        s.start("CLOSED")
        val out = ArrayList<WakeAction>()
        var t = 1_000L
        s.onSignal(HingeSignal.Commit(1, "TENT"), t, out)
        s.onInner(true, t)
        val speeds = ArrayList<Float>()
        // A steady opening, one angle line per 8 ms frame, from 15° to 160°.
        for (i in 0..180) {
            t += 8
            s.onSignal(HingeSignal.Angle((15 + i * 0.8f).toInt()), t, out)
            val f = s.frame(t, out)
            if (f.visible) speeds += f.speed
        }
        assertTrue("visible while opening", speeds.size > 20)
        val moving = speeds.drop(5)
        // No frame drops to nothing and back while the hand keeps moving.
        var biggestDrop = 0f
        for (i in 1 until moving.size) biggestDrop = maxOf(biggestDrop, moving[i - 1] - moving[i])
        val peak = moving.max()
        assertTrue("moves at all ($peak)", peak > 0.2f)
        assertTrue("no flicker: biggest drop in one frame $biggestDrop of $peak", biggestDrop < peak * 0.35f)
    }
}
