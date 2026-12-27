// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.widgets.own

import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.foldate.split.Backdrop
import app.foldate.split.SideLayout
import app.foldate.widgets.PlacedWidget

/** One of Foldate's own widgets as it will look, with sample numbers where there are none yet. It doesn't react to touch. */
@Composable
internal fun OwnPreview(source: OwnSource, placed: PlacedWidget, modifier: Modifier = Modifier) {
    AndroidView(
        factory = { context ->
            OwnView(context, source, placed).apply {
                sample = true
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            }
        },
        modifier = modifier.clearAndSetSemantics {},
        update = { it.placed = placed },
    )
}

/** What a widget stands on where it's going: the wallpaper's colors in Side Home, black on the cover screen. */
@Composable
internal fun WidgetGround(cover: Boolean, modifier: Modifier = Modifier, corner: Dp = 24.dp, content: @Composable BoxScope.() -> Unit) {
    Box(modifier.clip(RoundedCornerShape(corner))) {
        if (cover) Box(Modifier.matchParentSize().background(Color.Black)) else Box(Modifier.matchParentSize()) { Backdrop(SideLayout(), preview = true) }
        content()
    }
}

/** A widget's design as a small picture, in place of an icon. */
@Composable
internal fun OwnIcon(source: OwnSource, spec: OwnSpec, cover: Boolean, size: Dp = 40.dp) {
    // One cell where it can be: it's drawn simplest there.
    val cells = spec.kind.leastW
    val shared by source.look.collectAsStateWithLifecycle()
    WidgetGround(cover, Modifier.size(size), corner = size * 0.3f) {
        val plain = (spec.look ?: shared).copy(words = false, material = Material.CLEAR)
        OwnPreview(source, PlacedWidget(0, OwnSpec.PROVIDER, cells, cells, own = spec.copy(look = plain)), Modifier.fillMaxSize())
    }
}
