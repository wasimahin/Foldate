// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.split

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Rect
import android.view.View
import android.view.WindowManager
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.core.graphics.drawable.toBitmap
import app.foldate.ui.PictureBox
import java.lang.ref.SoftReference
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The colours of your wallpaper, as Android shares them with every app (no permission needed): Side Home paints
 * them as a soft, deeply blurred wash, as if the wallpaper were behind frosted glass.
 *
 * Side Home can't simply show the wallpaper itself. In a split, Android keeps the wallpaper beneath both halves, so
 * a see-through screen in one half shows whatever app was there before it, not the wallpaper.
 */
data class WallpaperWash(val base: Color, val first: Color, val second: Color, val third: Color) {
    companion object {
        fun of(context: Context): WallpaperWash {
            val colors = runCatching {
                context.getSystemService(WallpaperManager::class.java)?.getWallpaperColors(WallpaperManager.FLAG_SYSTEM)
            }.getOrNull()
            // Android's own palette is built from the wallpaper too; it fills in what the wallpaper's colours don't say.
            fun sys(id: Int) = Color(context.getColor(id))
            val primary = colors?.primaryColor?.toArgb()?.let(::Color) ?: sys(android.R.color.system_accent1_400)
            val secondary = colors?.secondaryColor?.toArgb()?.let(::Color) ?: sys(android.R.color.system_accent2_500)
            val tertiary = colors?.tertiaryColor?.toArgb()?.let(::Color) ?: sys(android.R.color.system_accent3_500)
            val night = sys(android.R.color.system_neutral1_900)
            return WallpaperWash(
                // Deep, so white labels always read; the wallpaper's colours glow through it.
                base = lerp(night, primary, 0.22f).darken(0.55f),
                first = primary.darken(0.12f),
                second = secondary.darken(0.2f),
                third = tertiary.darken(0.25f),
            )
        }

        /** The same light, made from one color the user chose. */
        fun from(argb: Int): WallpaperWash {
            val c = Color(argb)
            return WallpaperWash(
                base = lerp(Color.Black, c, 0.16f),
                first = c.darken(0.18f),
                second = c.darken(0.42f),
                third = lerp(c, Color.White, 0.12f).darken(0.3f),
            )
        }

        private fun Color.darken(by: Float) = lerp(this, Color.Black, by)
    }
}

/**
 * What's behind Side Home: a wash of colors, or the user's picture over it. [preview] is the small one in Foldate's
 * settings, which stands for the left half.
 */
@Composable
fun Backdrop(layout: SideLayout, preview: Boolean = false) {
    Wash(layout.color.takeIf { layout.back == SideBack.COLORS }, preview)
    if (layout.back == SideBack.PICTURE && layout.picture != null) Picture(layout, layout.picture, preview)
}

/** The user's picture. The wash shows until it has been read, and stays if it can't be. */
@Composable
private fun Picture(layout: SideLayout, name: String, preview: Boolean) {
    val context = LocalContext.current
    val view = LocalView.current
    val display = remember {
        runCatching { context.getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds }.getOrNull()
    }
    val image by produceState(SidePictures.ready(name), name) {
        if (value == null) value = SidePictures.load(context, name, max(display?.width() ?: 0, display?.height() ?: 0).coerceIn(800, 2_600))
    }
    val shown by animateFloatAsState(if (image != null) 1f else 0f, tween(if (image != null) 160 else 0), label = "picture")
    var origin by remember { mutableStateOf(Offset.Zero) }
    val bitmap = image ?: return
    Box(
        Modifier
            .fillMaxSize()
            .onGloballyPositioned { origin = view.screenOrigin() }
            .graphicsLayer {
                alpha = shown
                clip = true
                val px = layout.blur * BLUR_MAX * size.minDimension
                renderEffect = if (px < 0.5f) null else BlurEffect(px, px, TileMode.Clamp)
            }
            .drawBehind {
                // The whole screen, or just this half.
                val area = when {
                    !layout.spread -> size
                    preview || display == null -> Size(size.width * 2, size.height)
                    else -> Size(display.width().toFloat(), display.height().toFloat())
                }
                val from = if (layout.spread && !preview) origin else Offset.Zero
                val s = max(area.width / bitmap.width, area.height / bitmap.height)
                val w = bitmap.width * s
                val h = bitmap.height * s
                drawImage(
                    bitmap,
                    dstOffset = IntOffset(((area.width - w) / 2 - from.x).roundToInt(), ((area.height - h) / 2 - from.y).roundToInt()),
                    dstSize = IntSize(w.roundToInt(), h.roundToInt()),
                    filterQuality = FilterQuality.Medium,
                )
            },
    )
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = shown }.background(Color.Black.copy(alpha = layout.dim * DIM_MAX)))
}

/** The last picture stays in memory while there's room, so Side Home opens with it already there. */
private object SidePictures {
    private var last: SoftReference<Pair<String, ImageBitmap>>? = null

    @Synchronized
    fun ready(name: String): ImageBitmap? = last?.get()?.takeIf { it.first == name }?.second

    @Synchronized
    private fun keep(name: String, image: ImageBitmap) {
        last = SoftReference(name to image)
    }

    suspend fun load(context: Context, name: String, side: Int): ImageBitmap? = withContext(Dispatchers.IO) {
        runCatching { PictureBox(context, SideHomeSettings.PICTURES).load(name, side, side, fill = false)?.toBitmap()?.asImageBitmap() }
            .getOrNull()?.also { keep(name, it) }
    }
}

/** At most: this share of the shorter side. */
private const val BLUR_MAX = 0.07f
private const val DIM_MAX = 0.85f

/**
 * The wash behind Side Home. It's laid out across the whole display, not just this window, so two Side Homes side
 * by side (or Side Home in either half) share one continuous backdrop, like a wallpaper would.
 */
@Composable
private fun Wash(color: Int?, preview: Boolean) {
    val context = LocalContext.current
    val view = LocalView.current
    val wash = remember(color) { if (color == null) WallpaperWash.of(context) else WallpaperWash.from(color) }
    val display = remember {
        runCatching { context.getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds }.getOrNull()
            ?: Rect(0, 0, 1, 1)
    }
    var origin by remember { mutableStateOf(Offset.Zero) }
    Box(
        Modifier
            .fillMaxSize()
            .onGloballyPositioned { if (!preview) origin = view.screenOrigin() }
            .drawBehind {
                // Positions in display pixels, shifted into this window.
                val w = if (preview) size.width * 2 else display.width().toFloat()
                val h = if (preview) size.height else display.height().toFloat()
                val reach = hypot(w, h)
                fun at(fx: Float, fy: Float) = Offset(fx * w - origin.x, fy * h - origin.y)
                drawRect(wash.base)
                drawRect(Brush.radialGradient(listOf(wash.first.copy(alpha = 0.78f), Color.Transparent), at(0.18f, 0.22f), reach * 0.52f))
                drawRect(Brush.radialGradient(listOf(wash.second.copy(alpha = 0.7f), Color.Transparent), at(0.86f, 0.78f), reach * 0.5f))
                drawRect(Brush.radialGradient(listOf(wash.third.copy(alpha = 0.5f), Color.Transparent), at(0.62f, 0.08f), reach * 0.36f))
                drawRect(Brush.radialGradient(listOf(wash.first.copy(alpha = 0.32f), Color.Transparent), at(0.38f, 0.96f), reach * 0.34f))
            },
    )
}

private fun View.screenOrigin(): Offset {
    val at = IntArray(2)
    getLocationOnScreen(at)
    return Offset(at[0].toFloat(), at[1].toFloat())
}
