// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate

import android.app.Application
import app.foldate.motion.MotionHub
import app.foldate.report.CrashNote
import app.foldate.sound.SoundSource
import app.foldate.split.Launchables
import app.foldate.split.PairStore
import app.foldate.split.SideHistory
import app.foldate.split.SideHomeSettings
import app.foldate.ui.IconCache
import app.foldate.update.Updater
import app.foldate.widgets.WidgetFeed
import app.foldate.widgets.WidgetStore
import app.foldate.widgets.own.FoldLog
import app.foldate.widgets.own.OwnSource

class FoldateApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        CrashNote.watch(this)
        container = AppContainer(this)
        container.updater.tidy()
        container.updater.keepWatch()
    }
}

/** Hand-wired dependencies. Swap for a DI framework only when this gets unwieldy. */
class AppContainer(app: Application) {
    val iconCache = IconCache(app)
    val motion = MotionHub(app)
    val updater = Updater(app)
    val pairs = PairStore(app)
    val launchables = Launchables(app, onChanged = iconCache::forget)
    val sideHistory = SideHistory(app)
    val sideHome = SideHomeSettings(app)
    val widgets = WidgetStore(app)
    val folds = FoldLog(app)
    val sound = SoundSource(app)
    val widgetFeed = WidgetFeed(app, widgets, OwnSource(app, widgets.look, folds, pairs, motion.running))
}
