// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.split

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Rect
import android.view.View
import android.view.WindowManager
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import kotlin.math.hypot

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

        private fun Color.darken(by: Float) = lerp(this, Color.Black, by)
    }
}

/**
 * The wash behind Side Home. It's laid out across the whole display, not just this window, so two Side Homes side
 * by side (or Side Home in either half) share one continuous backdrop, like a wallpaper would.
 */
@Composable
fun Backdrop(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val view = LocalView.current
    val wash = remember { WallpaperWash.of(context) }
    val display = remember {
        runCatching { context.getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds }.getOrNull()
            ?: Rect(0, 0, 1, 1)
    }
    var origin by remember { mutableStateOf(Offset.Zero) }
    Box(
        modifier
            .fillMaxSize()
            .onGloballyPositioned { origin = view.screenOrigin() }
            .drawBehind {
                // Positions in display pixels, shifted into this window.
                val w = display.width().toFloat()
                val h = display.height().toFloat()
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
