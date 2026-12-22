// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.motion

import android.app.Activity
import android.content.Context
import android.view.Surface
import android.view.WindowManager
import androidx.core.content.edit
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest

/**
 * The inner screen as the phone is normally held open: its size in pixels, and which way the crease runs across it.
 * Until the phone has told us, it's taken for a Fold 8: wide, with the crease top to bottom.
 */
data class InnerScreen(val width: Int = 2448, val height: Int = 1848, val upright: Boolean = true) {
    /** Whether the crease runs top to bottom on the screen turned to [rotation] (a [Surface] rotation). */
    fun creaseUpright(rotation: Int): Boolean = if (quarterTurn(rotation)) !upright else upright

    companion object {
        fun quarterTurn(rotation: Int) = rotation == Surface.ROTATION_90 || rotation == Surface.ROTATION_270
    }
}

/**
 * Finds out which way the crease runs. A screen's shape doesn't tell: the Fold 8's inner screen is wider than it's
 * tall and the Fold 7's and Fold 8 Ultra's are taller than wide, yet the crease runs top to bottom on all of them.
 * What does tell is how far the screen is turned from the way it's normally held, together with the direction Android
 * reports for the fold itself while Foldate is open on the inner screen. That's remembered, since the animation has to
 * know before any window has seen the fold. Up to 0.5.0-beta.4 the shape was used, which turned the animations a
 * quarter on the taller phones.
 */
class Crease(context: Context) {
    private val prefs = context.getSharedPreferences("crease", Context.MODE_PRIVATE)
    private val _screen = MutableStateFlow(load())
    val screen: StateFlow<InnerScreen> = _screen.asStateFlow()

    private fun load(): InnerScreen {
        val d = InnerScreen()
        val w = prefs.getInt("w", 0)
        val h = prefs.getInt("h", 0)
        return if (w > 0 && h > 0) InnerScreen(w, h, prefs.getBoolean("upright", d.upright)) else d
    }

    /** Watches from [activity] for as long as it's collected. */
    suspend fun watch(activity: Activity) {
        WindowInfoTracker.getOrCreate(activity).windowLayoutInfo(activity).collectLatest { info ->
            val fold = info.displayFeatures.filterIsInstance<FoldingFeature>().firstOrNull() ?: return@collectLatest
            // While the screen turns, the fold and the rotation change one after the other: wait for both.
            delay(SETTLE_MS)
            val rotation = activity.display.rotation
            val all = activity.getSystemService(WindowManager::class.java).maximumWindowMetrics
            if (minOf(all.bounds.width(), all.bounds.height()) / all.density < VeilOverlay.INNER_MIN_DP) return@collectLatest
            saw(rotation, all.bounds.width(), all.bounds.height(), fold.orientation == FoldingFeature.Orientation.VERTICAL)
        }
    }

    private fun saw(rotation: Int, w: Int, h: Int, upright: Boolean) {
        val turned = InnerScreen.quarterTurn(rotation)
        val now = if (turned) InnerScreen(h, w, !upright) else InnerScreen(w, h, upright)
        if (now == _screen.value) return
        _screen.value = now
        prefs.edit { putInt("w", now.width).putInt("h", now.height).putBoolean("upright", now.upright) }
    }

    private companion object {
        const val SETTLE_MS = 500L
    }
}
