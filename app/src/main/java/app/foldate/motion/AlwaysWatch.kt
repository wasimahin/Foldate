// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.motion

import android.content.Context
import android.hardware.camera2.CameraManager
import android.os.BatteryManager
import android.os.Handler
import android.util.Log

/**
 * When the always-on cover screen has to step aside: while any app uses a camera (camera apps light the cover screen
 * themselves, to show people their picture), and off the charger if the user wants it only there.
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

    fun allows(look: AlwaysLook): Boolean = inUse.isEmpty() && (!look.chargingOnly || battery.isCharging)
}
