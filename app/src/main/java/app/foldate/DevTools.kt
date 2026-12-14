// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * Extra pages for testing Foldate on a phone (sensor recordings, the hinge probe). Debug builds add them as they
 * start (see src/debug); published builds have none, so these tools never reach a release.
 */
object DevTools {
    class Page(val title: String, val icon: ImageVector, val content: @Composable () -> Unit)

    val pages = mutableListOf<Page>()
}
