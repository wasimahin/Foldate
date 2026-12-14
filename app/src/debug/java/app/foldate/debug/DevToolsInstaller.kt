// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.debug

import android.annotation.SuppressLint
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.remember
import app.foldate.DevTools
import app.foldate.device.DeviceDetector
import app.foldate.flow.FlowScreen
import app.foldate.flow.HingeProbe
import app.foldate.lab.LabRecorder
import app.foldate.lab.LabScreen
import app.foldate.ui.FoldIcons
import app.foldate.ui.PageHeader

/** Debug builds only: adds the testing pages to Foldate as it starts. A provider, as those start before the app. */
class DevToolsInstaller : ContentProvider() {
    override fun onCreate(): Boolean {
        val app = context!!.applicationContext
        lab = LabRecorder(app)
        probe = HingeProbe(app)
        DevTools.pages += DevTools.Page("Lab", FoldIcons.Lab) { LabScreen(lab!!) }
        DevTools.pages += DevTools.Page("Probe", FoldIcons.Timer) {
            val activity = LocalActivity.current ?: return@Page
            val profile = remember { DeviceDetector(activity).detect(activity) }
            FlowScreen(profile, probe!!) { PageHeader("Hinge probe", "What the phone reports while you fold") }
        }
        return true
    }

    override fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, sort: String?) = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, args: Array<String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?) = 0

    companion object {
        /** The sensor recorder, shared with its foreground service. It holds the application context only. */
        @SuppressLint("StaticFieldLeak")
        var lab: LabRecorder? = null
            private set
        @SuppressLint("StaticFieldLeak")
        var probe: HingeProbe? = null
            private set

        fun lab(context: Context): LabRecorder = lab ?: LabRecorder(context.applicationContext).also { lab = it }
    }
}
