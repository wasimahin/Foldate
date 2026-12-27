// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.split

import android.app.PendingIntent
import android.content.Intent
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import app.foldate.FoldateApp
import app.foldate.MainActivity

/**
 * The Side Home tile in Quick Settings, the one way to open Side Home. With an app open, one tap moves it to one
 * side and opens Side Home beside it. In a split, each half gets a Side Home of its own, and Back in either brings
 * its app back. On the home screen it opens Duo Home, Side Home in both halves. It needs Foldate's accessibility service to see what's on screen; until
 * that's on, it opens the setup in Foldate.
 */
class SideHomeTile : TileService() {
    private val settings get() = (application as FoldateApp).container.sideHome

    override fun onTileAdded() {
        super.onTileAdded()
        settings.setTile(true)
    }

    override fun onTileRemoved() {
        super.onTileRemoved()
        settings.setTile(false)
    }

    override fun onStartListening() {
        super.onStartListening()
        // Listening means it's in Quick Settings, whatever Foldate thought before.
        settings.setTile(true)
        val tile = qsTile ?: return
        val ready = SplitAccess.running() != null
        tile.state = Tile.STATE_INACTIVE
        tile.label = "Side Home"
        tile.subtitle = if (ready) "Beside this app" else "Set up"
        tile.updateTile()
    }

    override fun onClick() {
        super.onClick()
        if (isLocked) return unlockAndRun { onClick() }
        val access = SplitAccess.running()
        when {
            access == null -> collapseInto(MainActivity.sideHomeSetup(this))
            access.scene == null -> collapseInto(PairLauncher.intent(this, PairLauncher.DUO))
            else -> access.besideCurrent()
        }
    }

    private fun collapseInto(intent: Intent) {
        startActivityAndCollapse(
            PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
        )
    }
}
