// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.motion

import android.app.PendingIntent
import android.content.Intent
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.util.Log
import app.foldate.FoldateApp
import app.foldate.MainActivity

/** A Quick Settings tile that turns the fold animation on and off. */
class AnimationTile : TileService() {
    private val hub get() = (application as FoldateApp).container.motion

    override fun onStartListening() {
        super.onStartListening()
        refresh()
    }

    override fun onClick() {
        super.onClick()
        if (!hub.canDrawOverlays()) {
            // The one permission it needs is granted in Foldate.
            openApp()
            return
        }
        val want = !hub.settings.settings.value.live
        hub.settings.update { it.copy(live = want) }
        if (want) {
            val started = runCatching { MotionService.start(this) }
                .onFailure { Log.w("FoldateMotion", "tile couldn't start the animation: ${it.message}") }
                .isSuccess
            // Android may not let a tile start it in the background; opening Foldate does.
            if (!started) openApp()
        } else {
            MotionService.stop(this)
        }
        refresh()
    }

    private fun refresh() {
        val tile = qsTile ?: return
        val allowed = hub.canDrawOverlays()
        val on = allowed && hub.settings.settings.value.live
        val updater = (application as FoldateApp).container.updater
        val update = updater.toMention(updater.state.value) != null
        tile.state = if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = "Fold animation"
        tile.subtitle = when {
            !allowed -> "Set up in Foldate"
            // Some people never open Foldate, only this panel. Holding the tile opens Foldate, and the update with it.
            update -> if (on) "On · update ready" else "Off · update ready"
            on -> "On"
            else -> "Off"
        }
        tile.updateTile()
    }

    private fun openApp() {
        val intent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
    }
}
