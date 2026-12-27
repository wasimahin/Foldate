// SPDX-License-Identifier: GPL-3.0-or-later
@file:OptIn(ExperimentalMaterial3Api::class)

package app.foldate

import android.annotation.SuppressLint
import android.content.Context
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import app.foldate.motion.CoverTab
import app.foldate.motion.CustomAnimation
import app.foldate.motion.EdgeColor
import app.foldate.motion.FlowTab
import app.foldate.motion.Frost
import app.foldate.motion.OpenWay
import app.foldate.motion.PreviewFreeze
import app.foldate.motion.SweepFrom
import app.foldate.motion.VeilColor
import app.foldate.motion.VeilFrame
import app.foldate.motion.VeilLook
import app.foldate.motion.VeilOverlay
import app.foldate.motion.VeilPhase
import app.foldate.motion.VeilStyle
import app.foldate.motion.palette
import app.foldate.guide.FirstRunGuide
import app.foldate.guide.Guide
import app.foldate.split.PairLauncher
import app.foldate.split.SplitPage
import app.foldate.split.SplitTab
import app.foldate.ui.FoldIcons
import app.foldate.ui.theme.FoldateTheme
import app.foldate.ui.theme.brandBrush
import app.foldate.update.AboutTab
import app.foldate.update.UpdatePrompt
import app.foldate.update.UpdateState
import app.foldate.update.Updater
import app.foldate.update.WhatsNew
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    /** A page of Split asked for by whatever opened Foldate (the Side Home tile opens the one to set it up on). */
    private val askedFor = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val container = (application as FoldateApp).container
        freezePreview(intent)
        if (savedInstanceState == null) showUpdate(intent)
        if (savedInstanceState == null) askedFor.value = intent?.getStringExtra(EXTRA_PAGE)
        setContent {
            FoldateTheme { FoldateRoot(container, askedFor.value) { askedFor.value = null } }
        }
        // Which way the crease runs, for the animation: only a window on the inner screen can tell.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { container.motion.crease.watch(this@MainActivity) }
        }
        if (savedInstanceState == null) lifecycleScope.launch { container.widgetFeed.tidy() }
        // Keeps Foldate's icon shortcuts (your pairs) current; Android allows that freely while it's open.
        if (savedInstanceState == null) {
            lifecycleScope.launch(Dispatchers.IO) {
                runCatching { PairLauncher.publishShortcuts(applicationContext, container.pairs.pairs.value) }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        freezePreview(intent)
        showUpdate(intent)
        intent.getStringExtra(EXTRA_PAGE)?.let { askedFor.value = it }
    }

    /** Opened from a notice about an update, before or after it: bring that up. */
    private fun showUpdate(intent: Intent?) {
        val updater = (application as FoldateApp).container.updater
        when (intent?.action) {
            Updater.ACTION_SHOW -> updater.showFromNotification()
            Updater.ACTION_UPDATE -> updater.updateFromNotification(intent.getStringExtra(Updater.EXTRA_KEY))
            Updater.ACTION_NEWS -> updater.showNews()
        }
    }

    companion object {
        private const val EXTRA_PAGE = "page"

        // Debug builds only. Built on the application context, so it holds no activity.
        @SuppressLint("StaticFieldLeak")
        private var debugOverlay: VeilOverlay? = null

        /** Opens Foldate where Side Home is set up. */
        fun sideHomeSetup(context: Context): Intent = split(context, SplitPage.WAYS)

        /** Opens Foldate where Side Home is customized. */
        fun sideHomeLayout(context: Context): Intent = split(context, SplitPage.LAYOUT)

        /** Opens Foldate on the app pairs. */
        fun appPairs(context: Context): Intent = split(context, SplitPage.PAIRS)

        private fun split(context: Context, page: SplitPage): Intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(EXTRA_PAGE, page.name)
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
                val ov = VeilOverlay(applicationContext, (application as FoldateApp).container.motion.crease, {}, {})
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
                way = runCatching { OpenWay.valueOf(intent.getStringExtra("way")!!) }.getOrDefault(OpenWay.FOLD),
                custom = intent.getStringExtra("custom")?.let { CustomAnimation.decode(it) },
            )
        }
    }
}

/** The app's places. On the cover screen they're a bar along the bottom; on the inner screen, a rail down the side. */
private enum class Dest(val title: String, val icon: ImageVector) {
    FLOW("Flow", FoldIcons.Flow),
    COVER("Cover", FoldIcons.Cover),
    SPLIT("Split", FoldIcons.Split),
    ABOUT("About", FoldIcons.Info),
}

/** Keeps which page is open in each tab. */
private val OPEN_PAGES = listSaver<SnapshotStateMap<String, String>, String>(
    save = { map -> map.flatMap { listOf(it.key, it.value) } },
    restore = { list -> mutableStateMapOf<String, String>().apply { list.chunked(2).forEach { (tab, page) -> put(tab, page) } } },
)

/** A place in the navigation: one of Foldate's own, or (debug builds only) a testing page. */
private class NavItem(val key: String, val title: String, val icon: ImageVector)

@Composable
private fun FoldateRoot(container: AppContainer, askedFor: String?, onAnswered: () -> Unit) {
    // Re-measure when the window changes size (fold, unfold, rotate, split). The activity handles these itself.
    val windowSize = LocalWindowInfo.current.containerSize
    val context = LocalContext.current
    var dest by rememberSaveable { mutableStateOf(Dest.FLOW.name) }
    // The page open in each tab; a tab that isn't here shows its menu.
    val open = rememberSaveable(saver = OPEN_PAGES) { mutableStateMapOf() }
    // The first-run guide, once; About opens it again.
    var guide by rememberSaveable { mutableStateOf(!Guide.done(context)) }
    if (guide) {
        FirstRunGuide(container) {
            // The guide shows Foldate as it is now, so there's nothing newer to tell.
            if (!Guide.done(context)) container.updater.newsRead()
            Guide.markDone(context)
            guide = false
        }
        return
    }
    val news by container.updater.news.collectAsStateWithLifecycle()
    if (news) {
        WhatsNew(container.updater) { container.updater.newsRead() }
        return
    }
    LaunchedEffect(askedFor) {
        if (askedFor != null) {
            // Anything can open Foldate and ask, so only for a page there is.
            if (SplitPage.entries.any { it.name == askedFor }) {
                open[Dest.SPLIT.name] = askedFor
                dest = Dest.SPLIT.name
            }
            onAnswered()
        }
    }
    UpdatePrompt(container.updater)
    val update by container.updater.state.collectAsStateWithLifecycle()
    val badge = update is UpdateState.Available
    val wide = with(LocalDensity.current) { windowSize.width.toDp() } >= 600.dp
    BackHandler(enabled = dest != Dest.FLOW.name) { dest = Dest.FLOW.name }

    val dev = DevTools.pages
    val items = remember(dev.size) {
        Dest.entries.filter { it != Dest.ABOUT }.map { NavItem(it.name, it.title, it.icon) } +
            dev.mapIndexed { i, p -> NavItem("dev$i", p.title, p.icon) } +
            NavItem(Dest.ABOUT.name, Dest.ABOUT.title, Dest.ABOUT.icon)
    }
    // Moved, not made again, when the phone is folded or opened: whatever was open stays open, as it was.
    val page = remember {
        movableContentOf<Boolean> { isWide ->
            Crossfade(dest, animationSpec = tween(200), label = "page") { d ->
                val chosen = open[d]
                val choose: (String?) -> Unit = { if (it == null) open -= d else open[d] = it }
                when (d) {
                    Dest.FLOW.name -> FlowTab(container.motion, isWide, chosen, choose)
                    Dest.COVER.name -> CoverTab(container, isWide, chosen, choose)
                    Dest.SPLIT.name -> SplitTab(container, isWide, chosen, choose)
                    Dest.ABOUT.name -> AboutTab(container, isWide, chosen, choose, onGuide = { guide = true })
                    else -> dev.getOrNull(d.removePrefix("dev").toIntOrNull() ?: -1)?.content?.invoke()
                }
            }
        }
    }
    val go: (String) -> Unit = { key ->
        // Under the screen, a tab always leads to its menu. Beside the page, the menu is there anyway.
        if (!wide) open -= key
        dest = key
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
                    items.forEach { d ->
                        if (d.key == Dest.ABOUT.name) Spacer(Modifier.weight(1f))
                        NavigationRailItem(
                            selected = dest == d.key,
                            onClick = { go(d.key) },
                            icon = { DestIcon(d.icon, badge && d.key == Dest.ABOUT.name) },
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
                ) { page(true) }
            }
        }
    } else {
        Scaffold(
            containerColor = c.background,
            bottomBar = {
                NavigationBar(containerColor = c.surfaceContainer, tonalElevation = 0.dp) {
                    items.forEach { d ->
                        NavigationBarItem(
                            selected = dest == d.key,
                            onClick = { go(d.key) },
                            icon = { DestIcon(d.icon, badge && d.key == Dest.ABOUT.name) },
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
            Box(Modifier.padding(padding).consumeWindowInsets(padding).fillMaxSize()) { page(false) }
        }
    }
}

@Composable
private fun DestIcon(icon: ImageVector, badge: Boolean) {
    if (badge) {
        BadgedBox(badge = { Badge() }) { Icon(icon, null) }
    } else {
        Icon(icon, null)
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
