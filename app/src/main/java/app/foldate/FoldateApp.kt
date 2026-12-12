// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate

import android.app.Application
import app.foldate.device.DeviceDetector
import app.foldate.fit.AppScanner
import app.foldate.fit.IconCache
import app.foldate.flow.HingeProbe
import app.foldate.lab.LabRecorder
import app.foldate.motion.MotionHub
import app.foldate.power.Boost
import app.foldate.split.PairStore
import app.foldate.update.Updater

class FoldateApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}

/** Hand-wired dependencies. Swap for a DI framework only when this gets unwieldy. */
class AppContainer(app: Application) {
    val deviceDetector = DeviceDetector(app)
    val appScanner = AppScanner(app)
    val iconCache = IconCache(app)
    val hingeProbe = HingeProbe(app)
    val boost = Boost(app)
    val motion = MotionHub(app, boost)
    val lab = LabRecorder(app)
    val updater = Updater(app)
    val pairs = PairStore(app)
}
