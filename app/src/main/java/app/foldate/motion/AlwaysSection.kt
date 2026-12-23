// SPDX-License-Identifier: GPL-3.0-or-later
@file:OptIn(ExperimentalLayoutApi::class)

package app.foldate.motion

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.drawable.toBitmap
import app.foldate.ui.FoldIcons
import app.foldate.ui.Hint
import app.foldate.ui.LinkRow
import app.foldate.ui.Pill
import app.foldate.ui.PictureBox
import app.foldate.ui.RowDivider
import app.foldate.ui.Section
import app.foldate.ui.SwitchRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The always-on cover screen: what the back of the phone shows for as long as it's open. */
@Composable
internal fun AlwaysSection(hub: MotionHub, settings: MotionSettings, onCustomize: () -> Unit) {
    val look = settings.always
    val context = LocalContext.current
    val box = remember { PictureBox(context, CoverScreen.ALWAYS_PICTURES) }
    fun change(next: AlwaysLook) = hub.settings.update { it.copy(always = next) }

    Section(
        title = "While it's open",
        footer = if (!look.on) null else "Everyone around you can see it. It uses some battery: least with a black background and low " +
            "brightness, most with an animated one. It goes off with the inner screen, and steps aside for the camera, " +
            "battery saver and a hot phone.",
    ) {
        SwitchRow(
            "Always-on cover screen",
            look.on,
            subtitle = "While the phone is open, the screen on its back shows a clock, an animation, pictures or a message.",
            icon = FoldIcons.Cover,
        ) { change(look.copy(on = it)) }
        if (!look.on) return@Section
        AlwaysPreview(look, box, Modifier.fillMaxWidth().padding(vertical = 14.dp).height(280.dp))
        Presets(look, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp)) { change(it) }
        RowDivider()
        LinkRow("Customize", subtitle = "Background, clock, text, brightness and more", onClick = onCustomize)
    }
}

/** Designs to start from. */
@Composable
internal fun Presets(look: AlwaysLook, modifier: Modifier = Modifier, onPick: (AlwaysLook) -> Unit) {
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Trying one doesn't lose what the user had made: it stays here to go back to.
        var yours by remember { mutableStateOf<AlwaysLook?>(null) }
        yours?.let { made -> Pill("Yours", look.designedLike(made) == look) { onPick(look.designedLike(made)) } }
        val ready = AlwaysLook.PRESETS.map { (name, preset) -> name to look.designedLike(preset) }
        ready.forEach { (name, next) ->
            Pill(name, next == look) {
                if (ready.none { it.second == look }) yours = look
                onPick(next)
            }
        }
    }
}

/** The real thing, small. */
@Composable
internal fun AlwaysPreview(look: AlwaysLook, box: PictureBox, modifier: Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .fillMaxHeight()
                .aspectRatio(COVER_ASPECT, matchHeightConstraintsFirst = true)
                .border(3.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(24.dp))
                .padding(5.dp)
                .clip(RoundedCornerShape(19.dp))
                .background(Color.Black),
        ) {
            AndroidView(
                factory = { AlwaysView(it, box) },
                modifier = Modifier.fillMaxSize(),
                update = {
                    it.look = look
                    it.run(true)
                },
                onRelease = { it.run(false) },
            )
        }
    }
}

@Composable
internal fun Message(saved: String, onChange: (String) -> Unit) {
    // Its own copy, so the cursor doesn't jump while the setting is being stored.
    var text by remember { mutableStateOf(saved) }
    OutlinedTextField(
        value = text,
        onValueChange = {
            text = it.take(MAX_MESSAGE)
            onChange(text)
        },
        label = { Text("Message") },
        placeholder = { Text("Your name, or “Back in 5 minutes”") },
        maxLines = 3,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
    )
}

@Composable
internal fun Pictures(look: AlwaysLook, now: () -> AlwaysLook, box: PictureBox, onChange: ((AlwaysLook) -> AlwaysLook) -> Unit) {
    val scope = rememberCoroutineScope()
    var adding by remember { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(MAX_PICTURES)) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        adding = true
        scope.launch {
            val names = box.add(uris)
            onChange { it.copy(pictures = (it.pictures + names).take(MAX_PICTURES)) }
            adding = false
        }
    }
    // Drop names whose file is gone (settings restored from a backup), and files nothing uses any more.
    LaunchedEffect(Unit) {
        val there = withContext(Dispatchers.IO) { box.present(look.pictures) }
        if (there != look.pictures) onChange { it.copy(pictures = there) }
        // Folding the phone with the photo picker open can bring new ones in while this runs: leave those be.
        if (!adding) withContext(Dispatchers.IO) { box.keepOnly(now().pictures + there) }
    }
    Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (look.pictures.isNotEmpty()) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                look.pictures.forEach { name ->
                    Thumbnail(name, box) {
                        onChange { it.copy(pictures = it.pictures - name) }
                        box.remove(name)
                    }
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            FilledTonalButton(
                enabled = !adding && look.pictures.size < MAX_PICTURES,
                onClick = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            ) { Text(if (look.pictures.isEmpty()) "Choose pictures or GIFs" else "Add more") }
            if (adding) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
        }
        Hint("Foldate keeps its own copies, on this phone only. Removing one here deletes the copy, not your picture.")
    }
}

@Composable
private fun Thumbnail(name: String, box: PictureBox, onRemove: () -> Unit) {
    val image by produceState<ImageBitmap?>(null, name) {
        value = withContext(Dispatchers.IO) { box.load(name, 160, 250)?.toBitmap()?.asImageBitmap() }
    }
    Box(
        Modifier
            .size(width = 64.dp, height = 100.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        image?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .padding(4.dp)
                .size(26.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.55f))
                .clickable(onClickLabel = "Remove", onClick = onRemove),
            contentAlignment = Alignment.Center,
        ) { Icon(FoldIcons.Close, "Remove picture", tint = Color.White, modifier = Modifier.size(14.dp)) }
    }
}

private const val MAX_PICTURES = 30
private const val MAX_MESSAGE = 120
