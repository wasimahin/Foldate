// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.widgets.own

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.foldate.motion.Amount
import app.foldate.motion.HsvPicker
import app.foldate.motion.Swatch
import app.foldate.motion.SwatchBlock
import app.foldate.motion.SwatchKind
import app.foldate.split.WallpaperWash
import app.foldate.ui.ChoiceBlock
import app.foldate.ui.NameDialog
import app.foldate.ui.OwnPill
import app.foldate.ui.Pill
import app.foldate.ui.RowDivider
import app.foldate.ui.SwitchRow
import app.foldate.widgets.WidgetStore

/** What [look] is called: one of the finished ones, one the user saved, or neither. */
internal fun lookName(look: OwnLook, saved: List<SavedLook>): String =
    OwnLook.PRESETS.firstOrNull { it.second == look }?.first ?: saved.firstOrNull { it.look == look }?.name ?: "Your own"

/** The finished looks and the saved ones in a row that scrolls, for the top of the picker. */
@Composable
internal fun LookRow(store: WidgetStore, modifier: Modifier = Modifier, onMore: () -> Unit) {
    val look by store.look.collectAsStateWithLifecycle()
    val saved by store.savedLooks.collectAsStateWithLifecycle()
    Row(modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Picks(look, saved, onPick = store::setLook)
        Pill("Customize", false, onClick = onMore)
    }
}

/** Trying another doesn't lose what the user had made: it stays here to go back to. */
@Composable
private fun Picks(look: OwnLook, saved: List<SavedLook>, onDelete: ((SavedLook) -> Unit)? = null, onPick: (OwnLook) -> Unit) {
    var yours by remember { mutableStateOf<OwnLook?>(null) }
    fun known(it: OwnLook) = OwnLook.PRESETS.any { p -> p.second == it } || saved.any { s -> s.look == it }
    val made = yours ?: look.takeIf { !known(it) }
    fun pick(next: OwnLook) {
        if (!known(look)) yours = look
        onPick(next)
    }
    if (made != null && !known(made)) Pill("Yours", look == made) { onPick(made) }
    saved.forEach { mine -> if (onDelete == null) Pill(mine.name, mine.look == look) { pick(mine.look) } else OwnPill(mine.name, mine.look == look, { onDelete(mine) }) { pick(mine.look) } }
    OwnLook.PRESETS.forEach { (name, preset) -> Pill(name, preset == look) { pick(preset) } }
}

/** Everything a look is made of. */
@Composable
internal fun LookControls(store: WidgetStore, look: OwnLook, onChange: (OwnLook) -> Unit) {
    val saved by store.savedLooks.collectAsStateWithLifecycle()
    var naming by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Picks(look, saved, onDelete = { gone -> store.setSavedLooks(saved - gone) }, onPick = onChange)
        }
        if (lookName(look, saved) == "Your own") FilledTonalButton(onClick = { naming = true }) { Text("Save this look") }
    }
    RowDivider()
    ChoiceBlock("Made of", Material.entries, look.material, { it.label }) { onChange(look.copy(material = it, through = null)) }
    if (look.material != Material.CLEAR) Amount("See-through", look.through ?: look.material.through, "Solid", "Clear") { onChange(look.copy(through = it)) }
    LookColor(look.color) { onChange(look.copy(color = it)) }
    RowDivider()
    ChoiceBlock("Lettering", Lettering.entries, look.lettering, { it.label }) { onChange(look.copy(lettering = it)) }
    ChoiceBlock("Thickness", Thickness.entries, look.thickness, { it.label }) { onChange(look.copy(thickness = it)) }
    Amount("Corners", look.corners, "Square", "Round") { onChange(look.copy(corners = it)) }
    RowDivider()
    SwitchRow("Small text", look.words, subtitle = "Off leaves only the picture or the number.") { onChange(look.copy(words = it)) }
    if (naming) {
        NameDialog("Save this look", onDismiss = { naming = false }) { name -> store.setSavedLooks(saved.filter { it.name != name } + SavedLook(name, look)) }
    }
}

@Composable
private fun LookColor(color: Int?, onPick: (Int?) -> Unit) {
    val context = LocalContext.current
    val wallpaper = remember { WallpaperWash.of(context).first }
    val ready = OwnLook.COLORS.map { it.second }
    var customOpen by rememberSaveable { mutableStateOf(color != null && color !in ready) }
    val custom = customOpen && color !in ready
    RowDivider()
    SwatchBlock("Color") {
        OwnLook.COLORS.forEach { (name, argb, _) ->
            Swatch(name, Color(argb), selected = color == argb) {
                customOpen = false
                onPick(argb)
            }
        }
        Swatch("Wallpaper", wallpaper, selected = !custom && color == null) {
            customOpen = false
            onPick(null)
        }
        Swatch("Custom", if (custom) Color(color ?: wallpaper.toArgb()) else null, selected = custom, kind = if (custom) SwatchKind.COLOR else SwatchKind.RAINBOW) {
            customOpen = true
            onPick(wallpaper.toArgb())
        }
    }
    if (custom) Box(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp)) { HsvPicker(color ?: wallpaper.toArgb()) { onPick(it) } }
}
