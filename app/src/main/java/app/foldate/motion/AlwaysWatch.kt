// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.motion

import android.content.Context
import android.hardware.camera2.CameraManager
import android.os.BatteryManager
import android.os.Handler
import android.os.SystemClock
import android.util.Log
import java.util.Calendar

/**
 * When the always-on cover screen has to step aside: while any app uses a camera (camera apps light the cover screen
 * themselves, to show people their picture), off the charger if the user wants it only there, at night if they want it
 * off then, and once it has been on as long as they want.
 *
 * Android tells any app that a camera is in use, but not by which app or for what. No permission is needed.
 */
class AlwaysWatch(context: Context, private val handler: Handler, private val onChange: () -> Unit) {
    private val cameras = context.getSystemService(CameraManager::class.java)
    private val battery = context.getSystemService(BatteryManager::class.java)
    private val inUse = HashSet<String>()
    private var on = false

    private val callback = object : CameraManager.AvailabilityCallback() {
        override fun onCameraUnavailable(cameraId: String) {
            if (inUse.add(cameraId)) onChange()
        }

        override fun onCameraAvailable(cameraId: String) {
            if (inUse.remove(cameraId)) onChange()
        }
    }

    fun listen(want: Boolean) {
        if (want == on) return
        on = want
        runCatching {
            if (want) cameras.registerAvailabilityCallback(callback, handler) else cameras.unregisterAvailabilityCallback(callback)
        }.onFailure { Log.w("FoldateMotion", "camera watch: ${it.message}") }
        inUse.clear()
    }

    private val timer = StayTimer()
    private val again = Runnable { onChange() }

    /** The phone was shut or its screen went off: the next time it's open, its time starts anew. */
    fun fresh() = timer.fresh()

    /** [showing]: it's on right now. Asks to be asked again when the clock alone would change the answer. */
    fun allows(look: AlwaysLook, showing: Boolean): Boolean {
        val now = SystemClock.elapsedRealtime()
        val at = Calendar.getInstance()
        if (showing) timer.on(now)
        handler.removeCallbacks(again)
        if (!on) return false
        val night = look.night == AtNight.OFF
        listOfNotNull(timer.left(look.stay, now), if (night) untilNightChanges(at) else null).minOrNull()?.let {
            handler.postDelayed(again, it + 200)
        }
        return inUse.isEmpty() && (!look.chargingOnly || battery.isCharging) && !(night && isNight(at)) && !timer.over(look.stay, now)
    }

    fun close() {
        listen(false)
        handler.removeCallbacks(again)
    }
}
