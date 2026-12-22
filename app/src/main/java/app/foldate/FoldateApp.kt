// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate

import android.app.Application
import app.foldate.motion.MotionHub
import app.foldate.power.Boost
import app.foldate.split.Launchables
import app.foldate.split.PairStore
import app.foldate.split.SideHistory
import app.foldate.split.SideHomeSettings
import app.foldate.ui.IconCache
import app.foldate.update.Updater

class FoldateApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.updater.keepWatch()
    }
}

/** Hand-wired dependencies. Swap for a DI framework only when this gets unwieldy. */
class AppContainer(app: Application) {
    val iconCache = IconCache(app)
    val boost = Boost(app)
    val motion = MotionHub(app, boost)
    val updater = Updater(app)
    val pairs = PairStore(app)
    val launchables = Launchables(app)
    val sideHistory = SideHistory(app)
    val sideHome = SideHomeSettings(app)
}
