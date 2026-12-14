// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.power

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import app.foldate.ui.Hint
import app.foldate.ui.Steps
import androidx.compose.ui.unit.dp

/**
 * The next step towards Shizuku, wherever a feature needs it: install it, start it, update it or allow Foldate.
 * [why] says what Shizuku would add here, shown before it's installed. Shows nothing once Shizuku is ready.
 */
@Composable
fun ShizukuSetup(boost: Boost, state: BoostState, why: String) {
    when (state) {
        BoostState.READY -> Unit
        BoostState.NOT_INSTALLED -> {
            Hint(why)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { boost.installShizuku() }) { Text("Install Shizuku") }
                TextButton(onClick = { boost.openGuide() }) { Text("How it works") }
            }
        }
        BoostState.NOT_RUNNING -> {
            Steps(
                "Turn on Developer options: Settings > About phone > Software information, tap Build number 7 times.",
                "Open Shizuku and choose Start via Wireless debugging. The first time, tap Pairing and follow its " +
                    "steps (Wi-Fi needed).",
                "Tap Start, then come back here.",
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { boost.openShizuku() }) { Text("Open Shizuku") }
                TextButton(onClick = { boost.openDeveloperOptions() }) { Text("Developer options") }
            }
        }
        BoostState.TOO_OLD -> {
            Hint("This Shizuku is too old. Update it, then start it again.")
            Button(onClick = { boost.installShizuku() }) { Text("Update Shizuku") }
        }
        BoostState.NEEDS_PERMISSION -> {
            Hint("Shizuku is running. Allow Foldate to use it.")
            Button(onClick = { boost.askPermission() }) { Text("Allow Foldate") }
        }
    }
}
