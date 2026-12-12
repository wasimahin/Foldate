// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.motion

import android.content.Context
import android.os.SystemClock

/**
 * Switches screens without Shizuku, through [DeviceStateShell]. (The regular `requestState` API is refused on the
 * Fold 8 unless the app holds CONTROL_DEVICE_STATE; Fold Switcher's "user mode" and Re-Flex rely on this same
 * command path.) Only [DeviceStateCommand]'s allowlist is ever sent, and [RequestLedger] makes sure Foldate only
 * ever undoes its own request.
 */
class StateSwitch(context: Context) {
    private val ledger = RequestLedger(context)

    /** How commands get through, once [probe] has run: "binder", "cmd tool", or null if neither works. */
    @Volatile var route: String? = null
        private set

    /** Whether a request of ours may be in force. */
    val ownRequest: Boolean get() = ledger.marked

    /** Finds a route that works by reading the current state. Returns how long it took, or -1. */
    fun probe(): Long {
        val t0 = SystemClock.elapsedRealtime()
        route = DeviceStateShell.probe()
        return if (route != null) SystemClock.elapsedRealtime() - t0 else -1
    }

    /**
     * Runs one allowlisted command. Returns the exit code (0 = done, [DeviceStateShell.UNKNOWN] = probably done
     * but unconfirmed) and the command's output.
     */
    fun run(command: DeviceStateCommand): Pair<Int, String> {
        val r = route ?: return 1 to "Switching screens isn't available on this phone"
        val isRequest = command is DeviceStateCommand.Request
        if (isRequest) ledger.mark()
        val result = DeviceStateShell.send(r, command.args.split(' ').toTypedArray())
        val failed = result.first > 0
        if (command is DeviceStateCommand.Reset && result.first == 0) ledger.clear()
        // An unconfirmed request may be in force, so it stays noted.
        if (isRequest && failed) ledger.clear()
        return result
    }

    /** The phone dropped our request itself (it does when it closes). */
    fun forget() = ledger.clear()

    /** Lets go of a request a crash may have left behind. Leaves other apps' requests alone. */
    fun cleanUp() {
        if (ownRequest && route != null) run(DeviceStateCommand.Reset)
    }
}
