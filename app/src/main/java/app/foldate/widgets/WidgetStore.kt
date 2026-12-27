// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.widgets

import android.content.Context
import androidx.core.content.edit
import app.foldate.widgets.own.OwnLook
import app.foldate.widgets.own.OwnSpec
import app.foldate.widgets.own.SavedLook
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The widgets the user added, for Side Home and for the always-on cover screen. Android numbers widgets per phone, so
 * this file is left out of backups: on a new phone they're added again.
 */
class WidgetStore(context: Context) {
    private val prefs = context.getSharedPreferences("widgets", Context.MODE_PRIVATE)

    private val _side = MutableStateFlow(PlacedWidget.decodeAll(prefs.getString(SIDE, null)))
    val side: StateFlow<List<PlacedWidget>> = _side.asStateFlow()

    private val _cover = MutableStateFlow(PlacedWidget.decodeAll(prefs.getString(COVER, null)))
    val cover: StateFlow<List<PlacedWidget>> = _cover.asStateFlow()

    // How Foldate's own widgets look. It's in a file of its own because it means the same on every phone, so it's backed up.
    private val looks = context.getSharedPreferences("widget_look", Context.MODE_PRIVATE)
    private val _look = MutableStateFlow(OwnLook.decode(looks.getString(LOOK, null)) ?: OwnLook())
    val look: StateFlow<OwnLook> = _look.asStateFlow()
    private val _saved = MutableStateFlow(SavedLook.decodeAll(looks.getString(SAVED, null)))
    val savedLooks: StateFlow<List<SavedLook>> = _saved.asStateFlow()

    fun setLook(next: OwnLook) {
        _look.value = next
        looks.edit { putString(LOOK, next.encode()) }
    }

    fun setSavedLooks(next: List<SavedLook>) {
        _saved.value = next
        looks.edit { putString(SAVED, SavedLook.encodeAll(next)) }
    }

    /** One of Foldate's own widgets, new: with a number no other has. */
    fun own(spec: OwnSpec, w: Int = spec.face.w, h: Int = spec.face.h, half: WidgetHalf = WidgetHalf.BOTH): PlacedWidget {
        val least = (_side.value + _cover.value).minOfOrNull { it.id } ?: 0
        return PlacedWidget(minOf(least, 0) - 1, OwnSpec.PROVIDER, w, h, half, spec)
    }

    fun find(id: Int): PlacedWidget? = (_side.value + _cover.value).firstOrNull { it.id == id }

    /** Changes one widget, wherever it is. */
    fun change(id: Int, how: (PlacedWidget) -> PlacedWidget) {
        if (_side.value.any { it.id == id }) setSide(_side.value.map { if (it.id == id) how(it) else it })
        if (_cover.value.any { it.id == id }) setCover(_cover.value.map { if (it.id == id) how(it) else it })
    }

    /** Every picture a photo widget shows. */
    fun pictures(): Set<String> = (_side.value + _cover.value).flatMap { it.own?.pictures.orEmpty() }.toSet()

    /** The one being added right now, if any: it isn't in a list yet, and mustn't be cleared away. */
    var pending: Int
        get() = prefs.getInt(PENDING, 0)
        set(v) = prefs.edit { if (v == 0) remove(PENDING) else putInt(PENDING, v) }

    fun setSide(next: List<PlacedWidget>) {
        _side.value = next
        prefs.edit { putString(SIDE, PlacedWidget.encodeAll(next)) }
    }

    fun setCover(next: List<PlacedWidget>) {
        _cover.value = next
        prefs.edit { putString(COVER, PlacedWidget.encodeAll(next)) }
    }

    /** The widget is gone (its app was uninstalled). */
    fun forget(id: Int) {
        if (_side.value.any { it.id == id }) setSide(_side.value.filter { it.id != id })
        if (_cover.value.any { it.id == id }) setCover(_cover.value.filter { it.id != id })
    }

    fun inUse(): Set<Int> = (_side.value + _cover.value).map { it.id }.toSet() + setOfNotNull(pending.takeIf { it != 0 })

    private companion object {
        const val SIDE = "side"
        const val COVER = "cover"
        const val PENDING = "pending"
        const val LOOK = "look"
        const val SAVED = "saved"
    }
}
