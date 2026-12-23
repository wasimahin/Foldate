// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.motion

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import app.foldate.FoldateApp
import app.foldate.split.PairLauncher

/** Turns the live animation back on after the phone restarts or Foldate updates, if it was on, and after an update refreshes Foldate's icon shortcuts and says what's new. */
class StartAgain : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val container = (context.applicationContext as FoldateApp).container
        // An update may change what's on Foldate's icon (Side Home left it for its Quick Settings tile).
        if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            runCatching { PairLauncher.publishShortcuts(context, container.pairs.pairs.value) }
            runCatching { container.updater.onUpdated() }
        }
        val hub = container.motion
        if (!hub.settings.settings.value.live || !hub.canDrawOverlays()) return
        runCatching { MotionService.start(context) }.onFailure { Log.w("FoldateMotion", "couldn't start again: ${it.message}") }
    }
}
