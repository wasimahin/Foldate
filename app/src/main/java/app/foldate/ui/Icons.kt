// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Foldate's icons, drawn for it: 24-unit line icons with round ends, so the app needs no icon library. Tint them
 * with Icon's tint as usual.
 */
object FoldIcons {
    /** Flow: a phone opening, its two halves at an angle around the hinge. */
    val Flow: ImageVector by lazy {
        line("Flow") {
            moveTo(12f, 5.5f); lineTo(12f, 20f)
            moveTo(12f, 5.5f); lineTo(5.2f, 3.6f); curveTo(4.5f, 3.4f, 4f, 3.8f, 4f, 4.5f)
            lineTo(4f, 17.6f); curveTo(4f, 18.1f, 4.3f, 18.5f, 4.8f, 18.6f); lineTo(12f, 20f)
            moveTo(12f, 5.5f); lineTo(18.6f, 4f); curveTo(19.3f, 3.85f, 20f, 4.3f, 20f, 5f)
            lineTo(20f, 17.9f); curveTo(20f, 18.4f, 19.7f, 18.8f, 19.2f, 18.9f); lineTo(12f, 20f)
        }
    }

    /** Cover: a phone's cover screen, with a clock on it. */
    val Cover: ImageVector by lazy {
        line("Cover") {
            roundRect(6f, 3f, 18f, 21f, 2.6f)
            circle(12f, 11f, 3.2f)
            moveTo(12f, 9.2f); lineTo(12f, 11f); lineTo(13.2f, 11.8f)
            moveTo(10f, 17.5f); lineTo(14f, 17.5f)
        }
    }

    /** Split: two apps side by side. */
    val Split: ImageVector by lazy {
        line("Split") {
            roundRect(3f, 5f, 10.5f, 19f, 2f)
            roundRect(13.5f, 5f, 21f, 19f, 2f)
        }
    }

    /** Lab: a flask. */
    val Lab: ImageVector by lazy {
        line("Lab") {
            moveTo(9.5f, 3.5f); lineTo(14.5f, 3.5f)
            moveTo(10.5f, 3.5f); lineTo(10.5f, 9f); lineTo(5.3f, 18f)
            curveTo(4.7f, 19.1f, 5.5f, 20.5f, 6.8f, 20.5f); lineTo(17.2f, 20.5f)
            curveTo(18.5f, 20.5f, 19.3f, 19.1f, 18.7f, 18f); lineTo(13.5f, 9f); lineTo(13.5f, 3.5f)
            moveTo(7.6f, 14.5f); lineTo(16.4f, 14.5f)
        }
    }

    /** About: an i in a circle. */
    val Info: ImageVector by lazy {
        line("Info") {
            circle(12f, 12f, 8.5f)
            moveTo(12f, 11f); lineTo(12f, 16.2f)
            moveTo(12f, 7.8f); lineTo(12f, 7.9f)
        }
    }

    val Play: ImageVector by lazy {
        solid("Play") {
            moveTo(8f, 5.6f); curveTo(8f, 4.8f, 8.9f, 4.3f, 9.6f, 4.8f); lineTo(18.6f, 11.2f)
            curveTo(19.2f, 11.6f, 19.2f, 12.4f, 18.6f, 12.8f); lineTo(9.6f, 19.2f)
            curveTo(8.9f, 19.7f, 8f, 19.2f, 8f, 18.4f); close()
        }
    }

    /** Glass: a drop of water with a highlight. */
    val Drop: ImageVector by lazy {
        line("Drop") {
            moveTo(12f, 3.5f); curveTo(12f, 3.5f, 5.5f, 10.2f, 5.5f, 14.5f)
            curveTo(5.5f, 18.1f, 8.4f, 21f, 12f, 21f); curveTo(15.6f, 21f, 18.5f, 18.1f, 18.5f, 14.5f)
            curveTo(18.5f, 10.2f, 12f, 3.5f, 12f, 3.5f); close()
            moveTo(9f, 15f); curveTo(9f, 16.6f, 10.1f, 17.8f, 11.5f, 18f)
        }
    }

    val Download: ImageVector by lazy {
        line("Download") {
            moveTo(12f, 4f); lineTo(12f, 15f)
            moveTo(7.5f, 10.8f); lineTo(12f, 15.3f); lineTo(16.5f, 10.8f)
            moveTo(4.5f, 16.5f); lineTo(4.5f, 18.5f); curveTo(4.5f, 19.3f, 5.2f, 20f, 6f, 20f)
            lineTo(18f, 20f); curveTo(18.8f, 20f, 19.5f, 19.3f, 19.5f, 18.5f); lineTo(19.5f, 16.5f)
        }
    }

    val Refresh: ImageVector by lazy {
        line("Refresh") {
            moveTo(19.5f, 12f); curveTo(19.5f, 16.1f, 16.1f, 19.5f, 12f, 19.5f)
            curveTo(7.9f, 19.5f, 4.5f, 16.1f, 4.5f, 12f); curveTo(4.5f, 7.9f, 7.9f, 4.5f, 12f, 4.5f)
            curveTo(14.4f, 4.5f, 16.5f, 5.6f, 17.9f, 7.4f)
            moveTo(18.3f, 3.5f); lineTo(18.3f, 7.8f); lineTo(14f, 7.8f)
        }
    }

    val ChevronRight: ImageVector by lazy {
        line("ChevronRight") { moveTo(9.5f, 6f); lineTo(15.5f, 12f); lineTo(9.5f, 18f) }
    }

    val Back: ImageVector by lazy {
        line("Back") {
            moveTo(19f, 12f); lineTo(5.5f, 12f)
            moveTo(11f, 6f); lineTo(5f, 12f); lineTo(11f, 18f)
        }
    }

    val Check: ImageVector by lazy {
        line("Check", width = 2.4f) { moveTo(5f, 12.5f); lineTo(10f, 17.5f); lineTo(19f, 7f) }
    }

    val Plus: ImageVector by lazy {
        line("Plus") {
            moveTo(12f, 5f); lineTo(12f, 19f)
            moveTo(5f, 12f); lineTo(19f, 12f)
        }
    }

    val Edit: ImageVector by lazy {
        line("Edit") {
            moveTo(4.5f, 19.5f); lineTo(5.2f, 15.8f); lineTo(15.6f, 5.4f)
            curveTo(16.4f, 4.6f, 17.6f, 4.6f, 18.4f, 5.4f); lineTo(18.6f, 5.6f)
            curveTo(19.4f, 6.4f, 19.4f, 7.6f, 18.6f, 8.4f); lineTo(8.2f, 18.8f); close()
            moveTo(13.8f, 7.2f); lineTo(16.8f, 10.2f)
        }
    }

    val Open: ImageVector by lazy {
        line("Open") {
            moveTo(13.5f, 4.5f); lineTo(19.5f, 4.5f); lineTo(19.5f, 10.5f)
            moveTo(19.2f, 4.8f); lineTo(11f, 13f)
            moveTo(17f, 14f); lineTo(17f, 18f); curveTo(17f, 18.8f, 16.3f, 19.5f, 15.5f, 19.5f)
            lineTo(6f, 19.5f); curveTo(5.2f, 19.5f, 4.5f, 18.8f, 4.5f, 18f); lineTo(4.5f, 8.5f)
            curveTo(4.5f, 7.7f, 5.2f, 7f, 6f, 7f); lineTo(10f, 7f)
        }
    }

    val Timer: ImageVector by lazy {
        line("Timer") {
            circle(12f, 13.5f, 7f)
            moveTo(12f, 13.5f); lineTo(12f, 9.5f)
            moveTo(9.5f, 3.5f); lineTo(14.5f, 3.5f)
        }
    }

    val Shield: ImageVector by lazy {
        line("Shield") {
            moveTo(12f, 3.5f); lineTo(19f, 6.2f); lineTo(19f, 11.5f)
            curveTo(19f, 15.8f, 16f, 19.2f, 12f, 20.5f); curveTo(8f, 19.2f, 5f, 15.8f, 5f, 11.5f)
            lineTo(5f, 6.2f); close()
        }
    }

    val Doc: ImageVector by lazy {
        line("Doc") {
            moveTo(14f, 3.5f); lineTo(7f, 3.5f); curveTo(6.2f, 3.5f, 5.5f, 4.2f, 5.5f, 5f)
            lineTo(5.5f, 19f); curveTo(5.5f, 19.8f, 6.2f, 20.5f, 7f, 20.5f); lineTo(17f, 20.5f)
            curveTo(17.8f, 20.5f, 18.5f, 19.8f, 18.5f, 19f); lineTo(18.5f, 8f); close()
            moveTo(9f, 12.5f); lineTo(15f, 12.5f)
            moveTo(9f, 16f); lineTo(13f, 16f)
        }
    }

    val Bug: ImageVector by lazy {
        line("Bug") {
            roundRect(7.5f, 8f, 16.5f, 20f, 4.5f)
            moveTo(12f, 12f); lineTo(12f, 20f)
            moveTo(9f, 8f); curveTo(9f, 6.3f, 10.3f, 5f, 12f, 5f); curveTo(13.7f, 5f, 15f, 6.3f, 15f, 8f)
            moveTo(7.5f, 13f); lineTo(4.5f, 13f)
            moveTo(16.5f, 13f); lineTo(19.5f, 13f)
            moveTo(7.8f, 17f); lineTo(5f, 18.5f)
            moveTo(16.2f, 17f); lineTo(19f, 18.5f)
        }
    }

    val Code: ImageVector by lazy {
        line("Code") {
            moveTo(8.5f, 7f); lineTo(3.5f, 12f); lineTo(8.5f, 17f)
            moveTo(15.5f, 7f); lineTo(20.5f, 12f); lineTo(15.5f, 17f)
            moveTo(13.5f, 5f); lineTo(10.5f, 19f)
        }
    }

    val Hinge: ImageVector by lazy {
        line("Hinge") {
            moveTo(3.5f, 18f); lineTo(20.5f, 18f)
            moveTo(12f, 18f); lineTo(17.5f, 7.5f)
            moveTo(15.2f, 18f); curveTo(15.2f, 16.6f, 14.8f, 15.3f, 14.2f, 14.3f)
        }
    }

    val Battery: ImageVector by lazy {
        line("Battery") {
            roundRect(3.5f, 7.5f, 18.5f, 16.5f, 2.2f)
            moveTo(21f, 10.5f); lineTo(21f, 13.5f)
            moveTo(7f, 10.8f); lineTo(7f, 13.2f)
            moveTo(10f, 10.8f); lineTo(10f, 13.2f)
        }
    }

    val Rotate: ImageVector by lazy {
        line("Rotate") {
            roundRect(8f, 3.5f, 16f, 20.5f, 2f)
            moveTo(4f, 9f); curveTo(3.2f, 10.2f, 3.2f, 13.8f, 4f, 15f)
            moveTo(20f, 9f); curveTo(20.8f, 10.2f, 20.8f, 13.8f, 20f, 15f)
        }
    }

    val Search: ImageVector by lazy {
        line("Search") {
            circle(10.5f, 10.5f, 6f)
            moveTo(15f, 15f); lineTo(20f, 20f)
        }
    }

    /** Swap: two arrows passing each other. */
    val Swap: ImageVector by lazy {
        line("Swap") {
            moveTo(4f, 8.5f); lineTo(19f, 8.5f); moveTo(15.5f, 5f); lineTo(19f, 8.5f); lineTo(15.5f, 12f)
            moveTo(20f, 15.5f); lineTo(5f, 15.5f); moveTo(8.5f, 12f); lineTo(5f, 15.5f); lineTo(8.5f, 19f)
        }
    }

    /** Full screen: corners pushed outwards. */
    val Expand: ImageVector by lazy {
        line("Expand") {
            moveTo(4f, 9f); lineTo(4f, 4f); lineTo(9f, 4f)
            moveTo(15f, 4f); lineTo(20f, 4f); lineTo(20f, 9f)
            moveTo(20f, 15f); lineTo(20f, 20f); lineTo(15f, 20f)
            moveTo(9f, 20f); lineTo(4f, 20f); lineTo(4f, 15f)
        }
    }

    /** Side Home: a split with a home grid in one half. */
    val SideHome: ImageVector by lazy {
        line("SideHome") {
            roundRect(3f, 5f, 10.5f, 19f, 2f)
            roundRect(13.5f, 5f, 21f, 19f, 2f)
            circle(15.9f, 9.4f, 0.9f); circle(18.6f, 9.4f, 0.9f)
            circle(15.9f, 12.6f, 0.9f); circle(18.6f, 12.6f, 0.9f)
            moveTo(15.2f, 16.3f); lineTo(19.3f, 16.3f)
        }
    }

    /** Ways to open Side Home: a swipe up from the bar under a half. */
    val SwipeUp: ImageVector by lazy {
        line("SwipeUp") {
            moveTo(12f, 15.5f); lineTo(12f, 4f); moveTo(7.5f, 8.5f); lineTo(12f, 4f); lineTo(16.5f, 8.5f)
            moveTo(6.5f, 20f); lineTo(17.5f, 20f)
        }
    }

    /** Apps: a grid of them. */
    val Apps: ImageVector by lazy {
        line("Apps") {
            roundRect(4f, 4f, 10f, 10f, 1.8f); roundRect(14f, 4f, 20f, 10f, 1.8f)
            roundRect(4f, 14f, 10f, 20f, 1.8f); roundRect(14f, 14f, 20f, 20f, 1.8f)
        }
    }

    /** Speed: a bolt. */
    val Bolt: ImageVector by lazy {
        line("Bolt") {
            moveTo(13f, 3.5f); lineTo(5.5f, 13.5f); lineTo(11.5f, 13.5f); lineTo(11f, 20.5f); lineTo(18.5f, 10.5f); lineTo(12.5f, 10.5f); close()
        }
    }

    /** Designs: a star of light. */
    val Spark: ImageVector by lazy {
        line("Spark") {
            moveTo(11f, 4.5f); curveTo(11.6f, 9.2f, 13.3f, 10.9f, 18f, 11.5f); curveTo(13.3f, 12.1f, 11.6f, 13.8f, 11f, 18.5f)
            curveTo(10.4f, 13.8f, 8.7f, 12.1f, 4f, 11.5f); curveTo(8.7f, 10.9f, 10.4f, 9.2f, 11f, 4.5f); close()
            moveTo(18.5f, 16.5f); lineTo(18.5f, 20.5f); moveTo(16.5f, 18.5f); lineTo(20.5f, 18.5f)
        }
    }

    /** Background: a picture with hills and a sun. */
    val Picture: ImageVector by lazy {
        line("Picture") {
            roundRect(3.5f, 5f, 20.5f, 19f, 2.6f)
            circle(8.6f, 9.8f, 1.5f)
            moveTo(4f, 17.2f); lineTo(9.2f, 13.4f); lineTo(12f, 15.4f); lineTo(16f, 11.6f); lineTo(20.2f, 15.4f)
        }
    }

    val Clock: ImageVector by lazy {
        line("Clock") {
            circle(12f, 12f, 8.5f)
            moveTo(12f, 7.2f); lineTo(12f, 12f); lineTo(15.4f, 14f)
        }
    }

    val Letters: ImageVector by lazy {
        line("Letters") {
            moveTo(3.8f, 18f); lineTo(8.6f, 6f); lineTo(13.4f, 18f)
            moveTo(5.5f, 14f); lineTo(11.7f, 14f)
            circle(17.4f, 15.2f, 2.8f)
            moveTo(20.2f, 12.2f); lineTo(20.2f, 18f)
        }
    }

    /** Widgets: a board of them, in three sizes. */
    val Widgets: ImageVector by lazy {
        line("Widgets") {
            roundRect(4f, 4f, 20f, 10.5f, 2f)
            roundRect(4f, 13.5f, 10.5f, 20f, 2f)
            roundRect(13.5f, 13.5f, 20f, 20f, 2f)
        }
    }

    /** Layout: a line of text in the middle, with arrows up and down from it. */
    val Layout: ImageVector by lazy {
        line("Layout") {
            moveTo(5f, 12f); lineTo(19f, 12f)
            moveTo(12f, 9f); lineTo(12f, 3.8f); moveTo(9.6f, 6.2f); lineTo(12f, 3.8f); lineTo(14.4f, 6.2f)
            moveTo(12f, 15f); lineTo(12f, 20.2f); moveTo(9.6f, 17.8f); lineTo(12f, 20.2f); lineTo(14.4f, 17.8f)
        }
    }

    /** Music modes: a sound, as bars. */
    val Music: ImageVector by lazy {
        line("Music", width = 2f) {
            moveTo(4.5f, 10f); lineTo(4.5f, 14f)
            moveTo(8.25f, 7f); lineTo(8.25f, 17f)
            moveTo(12f, 4f); lineTo(12f, 20f)
            moveTo(15.75f, 8f); lineTo(15.75f, 16f)
            moveTo(19.5f, 10.5f); lineTo(19.5f, 13.5f)
        }
    }

    /** Brightness: a sun. */
    val Sun: ImageVector by lazy {
        line("Sun") {
            circle(12f, 12f, 3.8f)
            moveTo(12f, 3f); lineTo(12f, 5f); moveTo(12f, 19f); lineTo(12f, 21f)
            moveTo(3f, 12f); lineTo(5f, 12f); moveTo(19f, 12f); lineTo(21f, 12f)
            moveTo(5.6f, 5.6f); lineTo(7f, 7f); moveTo(17f, 17f); lineTo(18.4f, 18.4f)
            moveTo(18.4f, 5.6f); lineTo(17f, 7f); moveTo(7f, 17f); lineTo(5.6f, 18.4f)
        }
    }

    /** Close: an X. */
    val Close: ImageVector by lazy {
        line("Close") { moveTo(6f, 6f); lineTo(18f, 18f); moveTo(18f, 6f); lineTo(6f, 18f) }
    }

    private fun line(name: String, width: Float = 1.8f, block: PathBuilder.() -> Unit): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).path(
            stroke = SolidColor(Color.Black),
            strokeLineWidth = width,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
            pathBuilder = block,
        ).build()

    private fun solid(name: String, block: PathBuilder.() -> Unit): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).path(fill = SolidColor(Color.Black), pathBuilder = block).build()

    private fun PathBuilder.circle(cx: Float, cy: Float, r: Float) {
        moveTo(cx - r, cy)
        arcTo(r, r, 0f, isMoreThanHalf = true, isPositiveArc = true, x1 = cx + r, y1 = cy)
        arcTo(r, r, 0f, isMoreThanHalf = true, isPositiveArc = true, x1 = cx - r, y1 = cy)
        close()
    }

    private fun PathBuilder.roundRect(l: Float, t: Float, r: Float, b: Float, rad: Float) {
        moveTo(l + rad, t); lineTo(r - rad, t); curveTo(r - rad * 0.45f, t, r, t + rad * 0.45f, r, t + rad)
        lineTo(r, b - rad); curveTo(r, b - rad * 0.45f, r - rad * 0.45f, b, r - rad, b)
        lineTo(l + rad, b); curveTo(l + rad * 0.45f, b, l, b - rad * 0.45f, l, b - rad)
        lineTo(l, t + rad); curveTo(l, t + rad * 0.45f, l + rad * 0.45f, t, l + rad, t); close()
    }
}
