// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.power;

import app.foldate.power.ILineSink;

/**
 * Foldate's Shizuku helper: runs with shell access in its own process. It only reads the fold log and runs
 * `cmd device_state` with an allowlist (print-states, print-state, state <id>, state reset).
 */
interface IShell {
    /** Shizuku calls this transaction to stop a user service. */
    void destroy() = 16777114;

    /** Runs `cmd device_state <args>` if allowed. Returns "<exit code>\n<output>". */
    String deviceState(String args) = 1;

    /** Streams `logcat -v epoch -e <regex> <tags>` lines written after this call. */
    void startLog(ILineSink sink, String regex, in String[] tags) = 2;

    void stopLog() = 3;

    /** Heartbeat. Without one for 2.5 s while a screen request is active, the helper resets the screen state. */
    void ping() = 4;
}
