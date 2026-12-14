// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.split

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Side Home's settings. [tile] says the Side Home tile is in Quick Settings; [bars] puts a bar under each half of a
 * split, to swipe up for Side Home in that half. Foldate's accessibility service follows what's on screen only while
 * one of them is on ([watching]).
 */
data class SideHomeState(val tile: Boolean = false, val bars: Boolean = true) {
    val watching get() = tile || bars
}

class SideHomeSettings(context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences("side_home", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(SideHomeState(tile = prefs.getBoolean(TILE, false), bars = prefs.getBoolean(BARS, true)))
    val state: StateFlow<SideHomeState> = _state.asStateFlow()

    init {
        // Settings of the swipe handles, which are gone.
        if (prefs.contains(OLD_SWIPE) || prefs.contains(OLD_FULL_SCREEN)) prefs.edit { remove(OLD_SWIPE); remove(OLD_FULL_SCREEN) }
    }

    fun setTile(added: Boolean) {
        if (_state.value.tile == added) return
        prefs.edit { putBoolean(TILE, added) }
        _state.value = _state.value.copy(tile = added)
    }

    fun setBars(on: Boolean) {
        if (_state.value.bars == on) return
        prefs.edit { putBoolean(BARS, on) }
        _state.value = _state.value.copy(bars = on)
    }

    /** How the accessibility service puts Side Home into a half of a split (debug builds can switch it to compare). */
    var placement: SplitAccess.Placement
        get() = prefs.getString(PLACEMENT, null)?.let { runCatching { SplitAccess.Placement.valueOf(it) }.getOrNull() }
            ?: SplitAccess.Placement.HOP
        set(v) = prefs.edit { putString(PLACEMENT, v.name) }

    private companion object {
        const val TILE = "tile"
        const val BARS = "bars"
        const val PLACEMENT = "placement"
        const val OLD_SWIPE = "swipe"
        const val OLD_FULL_SCREEN = "full_screen"
    }
}
