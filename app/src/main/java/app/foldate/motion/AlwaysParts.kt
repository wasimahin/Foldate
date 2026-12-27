// SPDX-License-Identifier: GPL-3.0-or-later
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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.foldate.AppContainer
import app.foldate.ui.FoldIcons
import app.foldate.ui.Hint
import app.foldate.ui.PictureBox
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The real thing, small. With [demo], a music mode moves to a made-up song while nothing plays. */
@Composable
internal fun AlwaysPreview(look: AlwaysLook, box: PictureBox, container: AppContainer, modifier: Modifier, demo: Boolean = false) {
    val widgets by container.widgets.cover.collectAsStateWithLifecycle()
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
                factory = { AlwaysView(it, box, container.widgetFeed, container.sound, preview = true) },
                modifier = Modifier.fillMaxSize(),
                update = {
                    it.demo = demo
                    it.look = look
                    it.widgets = widgets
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

/** Choosing [names] for [box]. [clean] gives every name still in use, to delete the copies nothing uses; null leaves that to others. */
@Composable
internal fun Pictures(
    names: List<String>, box: PictureBox, clean: (() -> List<String>)?, onBusy: (Boolean) -> Unit = {}, onChange: ((List<String>) -> List<String>) -> Unit,
) {
    val scope = rememberCoroutineScope()
    // Copying takes a moment, and other things may be changed meanwhile: what comes of it goes to the newest settings.
    val change by rememberUpdatedState(onChange)
    var adding by remember { mutableStateOf(false) }
    var missed by remember { mutableIntStateOf(0) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(MAX_PICTURES)) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        adding = true
        onBusy(true)
        scope.launch {
            val added = box.add(uris)
            missed = uris.size - added.size
            change { (it + added).take(MAX_PICTURES) }
            adding = false
            onBusy(false)
        }
    }
    // Drop names whose file is gone (settings restored from a backup), and files nothing uses any more.
    LaunchedEffect(Unit) {
        val there = withContext(Dispatchers.IO) { box.present(names) }
        if (there != names) change { all -> all.filter { it in there || it !in names } }
        // Folding the phone with the photo picker open can bring new ones in while this runs: leave those be.
        if (!adding && clean != null) withContext(Dispatchers.IO) { box.keepOnly(clean() + there) }
    }
    Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (names.isNotEmpty()) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                names.forEach { name ->
                    Thumbnail(name, box) {
                        onChange { it - name }
                        box.remove(name)
                    }
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            FilledTonalButton(
                enabled = !adding && names.size < MAX_PICTURES,
                onClick = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            ) { Text(if (names.isEmpty()) "Choose pictures or GIFs" else "Add more") }
            if (adding) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
        }
        if (missed > 0) Hint(if (missed == 1) "One picture couldn't be opened, so it was left out." else "$missed pictures couldn't be opened, so they were left out.")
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
