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

    /** How Side Home looks and what's in it. */
    private val _layout = MutableStateFlow(SideLayout.decode(prefs.getString(LAYOUT, null)) ?: SideLayout())
    val layout: StateFlow<SideLayout> = _layout.asStateFlow()

    /** Layouts the user saved under a name, oldest first. */
    private val _saved = MutableStateFlow(prefs.getString(SAVED, null).orEmpty().lines().mapNotNull { SideLayout.decode(it) })
    val saved: StateFlow<List<SideLayout>> = _saved.asStateFlow()

    fun setLayout(next: SideLayout) {
        if (next == _layout.value) return
        _layout.value = next
        prefs.edit { putString(LAYOUT, next.encode()) }
    }

    /** Saves the current layout as [name], replacing one of that name. */
    fun saveAs(name: String) {
        val named = _layout.value.copy(name = name.trim())
        if (named.name.isEmpty()) return
        setLayout(named)
        setSaved(_saved.value.filter { it.name != named.name } + named)
    }

    fun forget(name: String) = setSaved(_saved.value.filter { it.name != name })

    private fun setSaved(next: List<SideLayout>) {
        _saved.value = next
        prefs.edit { putString(SAVED, next.joinToString("\n") { it.encode() }) }
    }

    /** Every picture the current or a saved layout uses. */
    fun picturesInUse(): Set<String> = (_saved.value + _layout.value).mapNotNull { it.picture }.toSet()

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

    companion object {
        /** Where Side Home's pictures are kept ([app.foldate.ui.PictureBox]). */
        const val PICTURES = "side"
        private const val LAYOUT = "layout"
        private const val SAVED = "layouts"
        private const val TILE = "tile"
        private const val BARS = "bars"
        private const val PLACEMENT = "placement"
        private const val OLD_SWIPE = "swipe"
        private const val OLD_FULL_SCREEN = "full_screen"
    }
}
