// SPDX-License-Identifier: GPL-3.0-or-later
@file:OptIn(ExperimentalMaterial3Api::class)

package app.foldate.motion

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.foldate.ui.NameDialog
import app.foldate.ui.OwnPill
import app.foldate.ui.SettingRow
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Calendar
import java.util.TimeZone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The user's own designs, and saving the one on screen. */
@Composable
internal fun Designs(hub: MotionHub, settings: MotionSettings) {
    val look = settings.always
    var naming by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (settings.designs.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                settings.designs.forEach { mine ->
                    OwnPill(
                        mine.name, look.designedLike(mine.look) == look,
                        onDelete = { hub.settings.update { s -> s.copy(designs = s.designs.filter { it.name != mine.name }) } },
                    ) { hub.settings.update { it.copy(always = it.always.designedLike(mine.look)) } }
                }
            }
        }
        FilledTonalButton(onClick = { naming = true }) { Text("Save this design") }
    }
    if (naming) {
        NameDialog("Save this design", onDismiss = { naming = false }) { name ->
            hub.settings.update { s -> s.copy(designs = s.designs.filter { it.name != name } + SavedDesign(name, AlwaysLook().designedLike(s.always))) }
        }
    }
}

/** The time somewhere else. */
@Composable
internal fun SecondClock(zone: String?, onPick: (String?) -> Unit) {
    var choosing by rememberSaveable { mutableStateOf(false) }
    SettingRow(
        "A second clock",
        subtitle = zone?.let { Zones.city(it) } ?: "The time somewhere else, for family or a trip",
        onClick = { choosing = true },
    ) {
        if (zone == null) TextButton(onClick = { choosing = true }) { Text("Choose") } else TextButton(onClick = { onPick(null) }) { Text("Remove") }
    }
    if (choosing) {
        ZonePicker({ choosing = false }) {
            onPick(it)
            choosing = false
        }
    }
}

@Composable
private fun ZonePicker(onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val all by produceState<List<Zones.Place>?>(null) { value = withContext(Dispatchers.Default) { Zones.all() } }
    var query by rememberSaveable { mutableStateOf("") }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxHeight(0.85f).padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("A second clock", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
            OutlinedTextField(query, { query = it }, label = { Text("Search cities") }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp))
            val places = all
            if (places == null) {
                Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                return@Column
            }
            val shown = remember(places, query) {
                val q = query.trim()
                // "Asia" and "America" find a list to look through too.
                if (q.isEmpty()) places else places.filter { it.city.contains(q, true) || it.id.replace('_', ' ').contains(q, true) }
            }
            LazyColumn(Modifier.fillMaxWidth()) {
                items(shown, key = { it.id }) { place ->
                    ListItem(
                        headlineContent = { Text(place.city) },
                        supportingContent = { Text(offsetText(TimeZone.getTimeZone(place.id))) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable { onPick(place.id) },
                    )
                }
            }
        }
    }
}

/** How far ahead or behind [zone] is, from where the phone is. */
private fun offsetText(zone: TimeZone): String {
    val now = System.currentTimeMillis()
    val minutes = (zone.getOffset(now) - TimeZone.getDefault().getOffset(now)) / 60_000
    if (minutes == 0) return "The same time as here"
    val (h, m) = kotlin.math.abs(minutes).let { it / 60 to it % 60 }
    val span = listOfNotNull(if (h > 0) "$h h" else null, if (m > 0) "$m min" else null).joinToString(" ")
    return if (minutes > 0) "$span ahead" else "$span behind"
}

/** Days until a day the user chose, or since it if [past] days can be chosen too. */
@Composable
internal fun Countdown(day: Long?, name: String, past: Boolean = false, onDay: (Long?) -> Unit, onName: (String) -> Unit) {
    var choosing by rememberSaveable { mutableStateOf(false) }
    val today = remember { dayOf(Calendar.getInstance()) }
    SettingRow(
        "Countdown",
        subtitle = when {
            day == null -> if (past) "Days until a trip or a birthday, or since the day you quit or met" else "Days until a trip, a birthday or a launch"
            day < today && !past -> "That day has passed. Choose another."
            else -> LocalDate.ofEpochDay(day).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL))
        },
        onClick = { choosing = true },
    ) {
        if (day == null) TextButton(onClick = { choosing = true }) { Text("Choose") } else TextButton(onClick = { onDay(null) }) { Text("Remove") }
    }
    if (day != null) {
        // Its own copy, so the cursor doesn't jump while the setting is being stored.
        var text by remember { mutableStateOf(name) }
        OutlinedTextField(
            text,
            {
                text = it.take(24).replace("\n", "")
                onName(text)
            },
            label = { Text("What it's for") }, placeholder = { Text("Holiday") }, singleLine = true,
            supportingText = if (past) null else { { Text(countdownText(text, maxOf(day, today), today).orEmpty()) } },
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
        )
    }
    if (choosing) {
        val ahead = remember(today) {
            object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) = past || Math.floorDiv(utcTimeMillis, DAY_MS) >= today
                override fun isSelectableYear(year: Int) = past || year >= LocalDate.ofEpochDay(today).year
            }
        }
        val state = rememberDatePickerState(initialSelectedDateMillis = day?.takeIf { past || it >= today }?.let { it * DAY_MS }, selectableDates = ahead)
        DatePickerDialog(
            onDismissRequest = { choosing = false },
            confirmButton = {
                TextButton(
                    enabled = state.selectedDateMillis != null,
                    onClick = {
                        state.selectedDateMillis?.let { onDay(Math.floorDiv(it, DAY_MS)) }
                        choosing = false
                    },
                ) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { choosing = false }) { Text("Cancel") } },
        ) { DatePicker(state) }
    }
}

private const val DAY_MS = 86_400_000L
