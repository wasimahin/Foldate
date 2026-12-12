// SPDX-License-Identifier: GPL-3.0-or-later
@file:OptIn(ExperimentalMaterial3Api::class)

package app.foldate

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.foldate.fit.FitScreen
import app.foldate.fit.FitViewModel
import app.foldate.lab.LabScreen
import app.foldate.motion.CustomAnimation
import app.foldate.motion.EdgeColor
import app.foldate.motion.FlowTab
import app.foldate.motion.Frost
import app.foldate.motion.PreviewFreeze
import app.foldate.motion.SweepFrom
import app.foldate.motion.VeilColor
import app.foldate.motion.VeilFrame
import app.foldate.motion.VeilLook
import app.foldate.motion.VeilOverlay
import app.foldate.motion.VeilPhase
import app.foldate.motion.VeilStyle
import app.foldate.motion.palette
import app.foldate.split.SplitScreen
import app.foldate.ui.FoldIcons
import app.foldate.ui.theme.FoldateTheme
import app.foldate.ui.theme.brandBrush
import app.foldate.update.AboutScreen
import app.foldate.update.UpdatePrompt
import app.foldate.update.UpdateState
import app.foldate.update.Updater
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val container = (application as FoldateApp).container
        freezePreview(intent)
        showUpdate(intent)
        setContent {
            FoldateTheme { FoldateRoot(this, container) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        freezePreview(intent)
        showUpdate(intent)
    }

    /** Opened from the update notification: bring up the update. */
    private fun showUpdate(intent: Intent?) {
        if (intent?.action != Updater.ACTION_SHOW) return
        val updater = (application as FoldateApp).container.updater
        lifecycleScope.launch { updater.showFromNotification() }
    }

    private companion object {
        // Debug builds only. Built on the application context, so it holds no activity.
        @SuppressLint("StaticFieldLeak")
        var debugOverlay: VeilOverlay? = null
    }

    /** Debug builds only: `am start ... --ef freeze 0.35 [--ef speed 3]` holds the preview at one moment. */
    private fun freezePreview(intent: Intent?) {
        if (!BuildConfig.DEBUG || intent == null || !intent.hasExtra("freeze")) return
        val at = intent.getFloatExtra("freeze", -1f)
        PreviewFreeze.at = if (at >= 0f) at to intent.getFloatExtra("speed", 0f) else null
        // `--ez overlay true` shows the real overlay window, held there, to check the system's synced blur.
        if (intent.hasExtra("overlay")) {
            debugOverlay?.detach()
            debugOverlay = null
            if (intent.getBooleanExtra("overlay", false)) {
                val ov = VeilOverlay(applicationContext, {}, {})
                ov.attach()
                debugOverlay = ov
                window.decorView.postDelayed({
                    val look = PreviewFreeze.look ?: VeilLook(glass = true)
                    ov.show(
                        VeilFrame(true, true, at.coerceAtLeast(0f), VeilPhase.FOLLOWING, look, speed = intent.getFloatExtra("speed", 0f)),
                        look.palette(this),
                    )
                }, 400)
            }
        }
        PreviewFreeze.look = intent.getStringExtra("style")?.let { style ->
            VeilLook(
                style = runCatching { VeilStyle.valueOf(style) }.getOrDefault(VeilStyle.DOORS),
                glass = intent.getBooleanExtra("glass", false),
                frost = intent.getFloatExtra("frost", Frost.DEFAULT),
                color = runCatching { VeilColor.valueOf(intent.getStringExtra("color")!!) }.getOrDefault(VeilColor.BLACK),
                edge = EdgeColor.decode(intent.getStringExtra("edge")) ?: EdgeColor.Clear,
                from = runCatching { SweepFrom.valueOf(intent.getStringExtra("from")!!) }.getOrDefault(SweepFrom.LEFT),
                custom = intent.getStringExtra("custom")?.let { CustomAnimation.decode(it) },
            )
        }
    }
}

/** The app's places. On the cover screen they're a bar along the bottom; on the inner screen, a rail down the side. */
private enum class Dest(val title: String, val icon: ImageVector) {
    FLOW("Flow", FoldIcons.Flow),
    FIT("Fit", FoldIcons.Fit),
    SPLIT("Split", FoldIcons.Split),
    LAB("Lab", FoldIcons.Lab),
    ABOUT("About", FoldIcons.Info),
}

@Composable
private fun FoldateRoot(activity: Activity, container: AppContainer) {
    // Re-detect when the window changes size (fold, unfold, rotate, split). The activity handles these itself.
    val windowSize = LocalWindowInfo.current.containerSize
    val profile = remember(windowSize) { container.deviceDetector.detect(activity) }
    var dest by rememberSaveable { mutableStateOf(Dest.FLOW) }
    UpdatePrompt(container.updater)
    val update by container.updater.state.collectAsStateWithLifecycle()
    val badge = update is UpdateState.Available
    val fitVm: FitViewModel = viewModel { FitViewModel(container.appScanner) }
    val wide = with(LocalDensity.current) { windowSize.width.toDp() } >= 600.dp
    BackHandler(enabled = dest != Dest.FLOW) { dest = Dest.FLOW }

    val page: @Composable () -> Unit = {
        Crossfade(dest, animationSpec = tween(200), label = "page") { d ->
            when (d) {
                Dest.FLOW -> FlowTab(profile, container.hingeProbe, container.motion, wide)
                Dest.FIT -> FitScreen(profile, fitVm, container.iconCache)
                Dest.SPLIT -> SplitScreen(container.pairs, container.appScanner, container.iconCache)
                Dest.LAB -> LabScreen(container.lab)
                Dest.ABOUT -> AboutScreen(container.updater)
            }
        }
    }
    val c = MaterialTheme.colorScheme
    if (wide) {
        // A Surface, not just a background, so text takes the theme's color as it does under the bottom bar's Scaffold.
        Surface(Modifier.fillMaxSize(), color = c.background, contentColor = c.onBackground) {
            Row(Modifier.fillMaxSize()) {
                NavigationRail(
                    containerColor = c.background,
                    header = { AppMark(Modifier.padding(top = 12.dp, bottom = 20.dp)) },
                    modifier = Modifier.padding(horizontal = 6.dp),
                ) {
                    Dest.entries.forEach { d ->
                        if (d == Dest.ABOUT) Spacer(Modifier.weight(1f))
                        NavigationRailItem(
                            selected = dest == d,
                            onClick = { dest = d },
                            icon = { DestIcon(d, badge && d == Dest.ABOUT) },
                            label = { Text(d.title) },
                            colors = NavigationRailItemDefaults.colors(
                                indicatorColor = c.primary.copy(alpha = 0.14f),
                                selectedIconColor = c.primary,
                                selectedTextColor = c.primary,
                            ),
                            modifier = Modifier.padding(vertical = 4.dp),
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                }
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.End)),
                ) { page() }
            }
        }
    } else {
        Scaffold(
            containerColor = c.background,
            bottomBar = {
                NavigationBar(containerColor = c.surfaceContainer, tonalElevation = 0.dp) {
                    Dest.entries.forEach { d ->
                        NavigationBarItem(
                            selected = dest == d,
                            onClick = { dest = d },
                            icon = { DestIcon(d, badge && d == Dest.ABOUT) },
                            label = { Text(d.title) },
                            colors = NavigationBarItemDefaults.colors(
                                indicatorColor = c.primary.copy(alpha = 0.14f),
                                selectedIconColor = c.primary,
                                selectedTextColor = c.primary,
                            ),
                        )
                    }
                }
            },
        ) { padding ->
            Box(Modifier.padding(padding).consumeWindowInsets(padding).fillMaxSize()) { page() }
        }
    }
}

@Composable
private fun DestIcon(d: Dest, badge: Boolean) {
    if (badge) {
        BadgedBox(badge = { Badge() }) { Icon(d.icon, null) }
    } else {
        Icon(d.icon, null)
    }
}

/** Foldate's mark: the opening phone on the brand gradient. */
@Composable
fun AppMark(modifier: Modifier = Modifier, size: Dp = 44.dp) {
    val dark = isSystemInDarkTheme()
    Box(
        modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.3f))
            .background(brandBrush(dark)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(FoldIcons.Flow, "Foldate", tint = Color.White, modifier = Modifier.size(size * 0.56f))
    }
}
