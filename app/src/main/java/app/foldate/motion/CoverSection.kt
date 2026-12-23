// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.motion

import android.graphics.Bitmap
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.foldate.BuildConfig
import app.foldate.split.AccessSetup
import app.foldate.split.SplitAccess
import app.foldate.split.WallpaperWash
import app.foldate.ui.ChoiceBlock
import app.foldate.ui.FoldIcons
import app.foldate.ui.Hint
import app.foldate.ui.PageColumn
import app.foldate.ui.PageHeader
import app.foldate.ui.RowDivider
import app.foldate.ui.Section
import app.foldate.ui.SectionBody
import app.foldate.ui.SwitchRow
import kotlin.math.roundToInt

/** The Cover tab: what the outer screen does while the phone is open, and while it opens and folds. */
@Composable
fun CoverTab(hub: MotionHub, wide: Boolean) {
    val settings by hub.settings.settings.collectAsStateWithLifecycle()
    val status by hub.status.collectAsStateWithLifecycle()
    val header = @Composable { PageHeader("Cover", "What the cover screen shows while your phone is open") }
    // Debug builds show it everywhere, so it can be checked on the emulator, which can't light both.
    val unable = status.connected && !status.canLightBoth
    val note = @Composable {
        when {
            !settings.live -> Section { SectionBody { Hint("This needs Fold animation, which is off. Turn it on in Flow.") } }
            unable -> Section { SectionBody { Hint("This phone doesn't let apps light both screens, so there's nothing to set up here.") } }
        }
    }
    if (unable && !BuildConfig.DEBUG) {
        PageColumn {
            header()
            note()
        }
        return
    }
    var customizing by rememberSaveable { mutableStateOf(false) }
    if (customizing) {
        AlwaysEditor(hub, settings) { customizing = false }
        return
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (wide && maxWidth >= 700.dp) {
            Row(Modifier.fillMaxSize()) {
                PageColumn(Modifier.weight(0.5f), padding = PaddingValues(start = 24.dp, end = 10.dp, top = 8.dp, bottom = 32.dp)) {
                    header()
                    note()
                    AlwaysSection(hub, settings) { customizing = true }
                }
                PageColumn(Modifier.weight(0.5f), padding = PaddingValues(start = 10.dp, end = 24.dp, top = 20.dp, bottom = 32.dp)) {
                    CoverSection(hub, settings)
                }
            }
        } else {
            PageColumn {
                header()
                note()
                AlwaysSection(hub, settings) { customizing = true }
                CoverSection(hub, settings)
            }
        }
    }
}

/** Both screens lit: what the cover screen shows meanwhile, and when a fold moves the app to it. */
@Composable
private fun CoverSection(hub: MotionHub, settings: MotionSettings) {
    val look = settings.cover
    fun change(next: CoverLook) = hub.settings.update { it.copy(cover = next) }
    Section(title = "Opening and folding") {
        SwitchRow(
            "Light both screens",
            settings.bothScreens,
            subtitle = "Opening keeps both lit until the phone is fully open. Folding brings your app up on the cover screen before it's shut.",
            icon = FoldIcons.Hinge,
        ) { want -> hub.settings.update { it.copy(bothScreens = want) } }
        if (!settings.bothScreens) return@Section
        RowDivider()
        CoverTiles(look) { change(look.copy(style = it)) }
        Hint("${look.style.blurb}.", Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp))
        if (look.style == CoverStyle.APP) PictureConsent()
        if (look.style == CoverStyle.GLOW || look.style == CoverStyle.COLOR) {
            RowDivider()
            CoverColor(look.color) { change(look.copy(color = it)) }
        }
        if (look.style == CoverStyle.APP) {
            Amount("Blur", look.blur, "Sharp", "Very soft") { change(look.copy(blur = it)) }
        }
        if (look.style != CoverStyle.COLOR) {
            Amount("Movement", look.drift, "Still", "Lively") { change(look.copy(drift = it)) }
        }
        Amount("Light along the hinge", look.hinge, "None", "Bright") { change(look.copy(hinge = it)) }
        if (look.style != CoverStyle.DARK) {
            Amount("Dimming as it opens", look.dim, "Stays bright", "Nearly dark") { change(look.copy(dim = it)) }
        }
        if (!settings.foldOn) return@Section
        RowDivider()
        ChoiceBlock(
            "Move the app to the cover screen",
            Handover.entries,
            settings.handover,
            { it.label },
            subtitle = settings.handover.blurb,
        ) { v -> hub.settings.update { it.copy(handover = v) } }
    }
}

/** What "Your app" does and needs, said where it's chosen. */
@Composable
private fun PictureConsent() {
    val context = LocalContext.current
    var on by remember { mutableStateOf(SplitAccess.enabled(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { on = SplitAccess.enabled(context) }
    Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Hint(
            "With this look, Foldate takes one picture of your screen each time you open the phone, and each time you fold " +
                "it if the app moves only once it's shut. It's shown on the cover screen, kept only in memory and dropped when the phone is fully open or shut. It's never " +
                "saved or sent. Apps that block screenshots, such as banking apps, show the glow instead.",
        )
        if (!on) {
            Text("It needs Foldate split screen, which is off. Until it's on, you'll see the glow.", style = MaterialTheme.typography.bodyMedium)
            AccessSetup()
        }
    }
}

@Composable
internal fun Amount(title: String, value: Float, low: String, high: String, divider: Boolean = true, onChange: (Float) -> Unit) {
    if (divider) RowDivider()
    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Text("${(value * 100).roundToInt()}%", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
        Slider(value = value, onValueChange = onChange)
        Row {
            Hint(low, Modifier.weight(1f))
            Hint(high)
        }
    }
}

/** A color, or null for what's usual: [usual] names it and [usualColor] shows it (the wallpaper's, unless given). */
@Composable
internal fun CoverColor(color: Int?, title: String = "Color", usual: String = "Wallpaper", usualColor: Color? = null, onPick: (Int?) -> Unit) {
    val context = LocalContext.current
    val wallpaper = usualColor ?: remember { WallpaperWash.of(context).first }
    val presets = EdgeColor.PRESETS.map { it.second }
    var customOpen by rememberSaveable { mutableStateOf(color != null && color !in presets) }
    SwatchBlock(title) {
        Swatch(usual, wallpaper, selected = !customOpen && color == null) {
            customOpen = false
            onPick(null)
        }
        EdgeColor.PRESETS.filter { (_, argb) -> Color(argb) != usualColor }.forEach { (name, argb) ->
            Swatch(name, Color(argb), selected = !customOpen && color == argb) {
                customOpen = false
                onPick(argb)
            }
        }
        Swatch(
            "Custom",
            if (customOpen) Color(color ?: wallpaper.toArgb()) else null,
            selected = customOpen,
            kind = if (customOpen) SwatchKind.COLOR else SwatchKind.RAINBOW,
        ) {
            customOpen = true
            if (color == null) onPick(wallpaper.toArgb())
        }
    }
    if (customOpen) {
        Box(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp)) {
            HsvPicker(color ?: wallpaper.toArgb()) { onPick(it) }
        }
    }
}

/** Every look as a small live cover screen, opening and shutting. */
@Composable
private fun CoverTiles(look: CoverLook, onPick: (CoverStyle) -> Unit) {
    val hinge = rememberInfiniteTransition(label = "cover").animateFloat(
        0f, 1f,
        infiniteRepeatable(tween(2_200, 500, FastOutSlowInEasing), RepeatMode.Reverse, StartOffset(300)),
        label = "open",
    )
    Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        CoverStyle.entries.forEach { style ->
            CoverTile(look.copy(style = style), look.style == style, hinge, Modifier.weight(1f)) { onPick(style) }
        }
    }
}

@Composable
private fun CoverTile(look: CoverLook, selected: Boolean, hinge: State<Float>, modifier: Modifier, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val ring by animateColorAsState(if (selected) c.primary else Color.Transparent, tween(180), label = "tile")
    val context = LocalContext.current
    val painter = remember { CoverPainter(WallpaperWash.of(context)) }
    val picture = remember { mockApp() }
    Column(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .selectable(selected, role = Role.RadioButton, onClick = onClick)
            .padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(COVER_ASPECT)
                .border(2.dp, ring, RoundedCornerShape(14.dp))
                .padding(4.dp)
                .clip(RoundedCornerShape(10.dp)),
        ) {
            if (look.style == CoverStyle.APP) {
                Canvas(
                    Modifier.fillMaxSize().graphicsLayer {
                        val px = CoverPainter.blurPx(look, hinge.value, false, size.width, size.height)
                        renderEffect = if (px < 0.5f) null else BlurEffect(px, px, TileMode.Clamp)
                    },
                ) {
                    drawIntoCanvas { painter.drawPicture(it.nativeCanvas, size.width, size.height, look, hinge.value, picture, 1f) }
                }
            }
            Canvas(Modifier.fillMaxSize()) {
                val open = hinge.value
                drawIntoCanvas {
                    if (look.style != CoverStyle.APP) painter.drawBack(it.nativeCanvas, size.width, size.height, look, open)
                    painter.drawFront(it.nativeCanvas, size.width, size.height, look, open, coverLightFor(open, look))
                }
            }
        }
        Text(
            look.style.label,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) c.primary else c.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** A made-up app for the tile: a heading and a few cards on a bright wallpaper. */
private fun mockApp(): Bitmap {
    val w = 240f
    val h = w / COVER_ASPECT
    val bitmap = Bitmap.createBitmap(w.toInt(), h.toInt(), Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    paint.shader = LinearGradient(
        0f, 0f, w, h, intArrayOf(0xFF5B6CFF.toInt(), 0xFF22B3C8.toInt(), 0xFFFFB26B.toInt()), null, Shader.TileMode.CLAMP,
    )
    canvas.drawRect(0f, 0f, w, h, paint)
    paint.shader = null
    fun card(l: Float, t: Float, r: Float, b: Float, color: Long) {
        paint.color = color.toInt()
        canvas.drawRoundRect(l, t, r, b, 14f, 14f, paint)
    }
    card(20f, 30f, 130f, 46f, 0xE6FFFFFF)
    card(20f, 70f, 220f, 180f, 0x99FFFFFF)
    card(20f, 196f, 113f, 280f, 0x8C1B1E3A)
    card(127f, 196f, 220f, 280f, 0x73FFFFFF)
    card(20f, 296f, 220f, 350f, 0x99FFFFFF)
    return bitmap
}

/** The Fold 8's cover screen, 1248 × 1972. */
internal const val COVER_ASPECT = 1248f / 1972f
