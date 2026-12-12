// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.motion

/** One line of the phone's fold log, as the Power hinge feed delivers it. */
sealed interface HingeSignal {
    /** `lid_angle_fusion`: the hinge angle, whole degrees, written each time the hinge moves about 11°. */
    data class Angle(val degrees: Int) : HingeSignal

    /** The system committed a device state: this is what the screens actually do. */
    data class Commit(val id: Int, val name: String) : HingeSignal

    /** Samsung's fold policy changed its own (base) state. -1 means undecided. [via] is the trigger. */
    data class Policy(val newState: Int, val via: String) : HingeSignal
}

/** Parses the three log line types Foldate listens for. Formats checked on the owner's Fold 8 (One UI, API 37). */
object HingeLog {
    /** Passed to `logcat -e` so only these lines leave the phone's log daemon. */
    const val LOGCAT_REGEX = "Committing state|notifyDeviceStateChangedIfNeeded|lid_angle_fusion ts="
    val LOGCAT_TAGS = listOf("DeviceStateManagerService:D", "DeviceStatePolicy:D", "sensors-hal:I", "*:S")

    private val ANGLE = Regex("""lid_angle_fusion ts=\d+ ns value \[\s*\d+/\s*(-?\d+)/""")
    private val COMMIT = Regex("""Committing state: DeviceState\{identifier=(\d+), name='([A-Z_]+)'""")
    private val POLICY = Regex(
        """notifyDeviceStateChangedIfNeeded: newState=(-?\d+), lastState=-?\d+, caller=\S*?\.(\w+):\d+ \S*?\.(\w+):\d+ \S*?\.(\w+):""",
    )
    private val STATE = Regex("""identifier=(\d+), name='([A-Z_]+)'""")

    fun parse(line: String): HingeSignal? {
        ANGLE.find(line)?.let { return HingeSignal.Angle(it.groupValues[1].toInt()) }
        COMMIT.find(line)?.let { return HingeSignal.Commit(it.groupValues[1].toInt(), it.groupValues[2]) }
        POLICY.find(line)?.let { return HingeSignal.Policy(it.groupValues[1].toInt(), it.groupValues[4]) }
        return null
    }

    /** `cmd device_state print-states` → name to id, e.g. OPENED to 3 on the Fold 8 and 2 on the emulator. */
    fun parseStates(text: String): Map<String, Int> =
        STATE.findAll(text).associate { it.groupValues[2] to it.groupValues[1].toInt() }

    /** `cmd device_state print-state` prints either the id or the full DeviceState. */
    fun parseCurrentState(text: String, states: Map<String, Int>): String? {
        STATE.find(text)?.let { return it.groupValues[2] }
        val id = text.trim().toIntOrNull() ?: return null
        return states.entries.firstOrNull { it.value == id }?.key
    }
}
