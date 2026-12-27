// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.motion

import android.content.Context
import android.provider.Settings
import app.foldate.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Where live mode reads the hinge from. */
enum class LinkKind(val label: String) { PHONE("This phone"), BRIDGE("Mac bridge (test build)") }

/** What the live service is doing, for the Motion screen. */
data class LiveStatus(
    val running: Boolean = false,
    val link: LinkKind? = null,
    val connected: Boolean = false,
    val feed: String = "",
    val states: String = "",
    val earlyWake: String = "",
    /** The feed can switch screens, so Early wake can run. */
    val canSwitch: Boolean = false,
    /** The phone has a state that lights both screens. */
    val canLightBoth: Boolean = false,
    val overlayFlag: String = "",
    val error: String? = null,
)

/** Shared between the Motion screen and [MotionService]. Lives in the AppContainer. */
class MotionHub(private val context: Context) {
    val settings = MotionSettingsStore(context)
    val crease = Crease(context)

    private val _status = MutableStateFlow(LiveStatus())
    val status: StateFlow<LiveStatus> = _status.asStateFlow()

    /** Whether the live animation is on, by itself: it changes far less often than the rest. */
    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running.asStateFlow()

    private val _reports = MutableStateFlow<List<MotionReport>>(emptyList())
    val reports: StateFlow<List<MotionReport>> = _reports.asStateFlow()

    /** Atomic: the main, motion and feed threads all change the status. */
    fun setStatus(change: (LiveStatus) -> LiveStatus) {
        _status.update(change)
        _running.value = _status.value.running
    }

    fun setReports(list: List<MotionReport>) {
        if (list != _reports.value) _reports.value = list
    }

    fun canDrawOverlays(): Boolean = Settings.canDrawOverlays(context)

    /** The bridge test build reaches a Mac through `adb reverse`; release builds never do. */
    val linkKind: LinkKind get() = if (BuildConfig.BRIDGE) LinkKind.BRIDGE else LinkKind.PHONE
}
