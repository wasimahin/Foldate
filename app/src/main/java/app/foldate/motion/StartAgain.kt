// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.motion

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import app.foldate.FoldateApp

/** Turns the live animation back on after the phone restarts or Foldate updates, if it was on. */
class StartAgain : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val hub = (context.applicationContext as FoldateApp).container.motion
        if (!hub.settings.settings.value.live || !hub.canDrawOverlays()) return
        runCatching { MotionService.start(context) }.onFailure { Log.w("FoldateMotion", "couldn't start again: ${it.message}") }
    }
}
