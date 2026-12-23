// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.guide

import android.Manifest
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.foldate.AppContainer
import app.foldate.motion.GuideLookPicker
import app.foldate.motion.MotionHub
import app.foldate.motion.MotionService
import app.foldate.motion.askUnrestricted
import app.foldate.motion.notificationsAllowed
import app.foldate.motion.runsUnrestricted
import app.foldate.split.SideHomeDemo
import app.foldate.split.SideHomeSettings
import app.foldate.split.SplitAccess
import app.foldate.split.AccessSetup
import app.foldate.split.addTile
import app.foldate.ui.FoldIcons
import app.foldate.ui.Hint
import app.foldate.ui.IconTile
import app.foldate.ui.PageColumn
import app.foldate.ui.RowDivider
import app.foldate.ui.Section
import app.foldate.ui.SettingRow
import app.foldate.ui.StatusPill
import app.foldate.ui.theme.brandBrush
import app.foldate.update.Updater

/**
 * Foldate's first-run guide: what Foldate does, then each setup step in turn, with Android's own screens one tap
 * away and a tick as each is done, and the animation's look to pick. It shows once, on first launch, and again from
 * About. Every step can be skipped; the tabs hold the same settings.
 */
object Guide {
    private const val PREFS = "guide"
    private const val DONE = "done"

    fun done(context: Context): Boolean = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(DONE, false)

    fun markDone(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putBoolean(DONE, true) }
}

private enum class Step { WELCOME, ANIMATION, LOOK, SIDE_HOME, UPDATES, DONE }

@Composable
fun FirstRunGuide(container: AppContainer, onClose: () -> Unit) {
    var step by rememberSaveable { mutableIntStateOf(0) }
    var forward by remember { mutableStateOf(true) }
    val steps = Step.entries
    val last = step == steps.lastIndex
    fun go(to: Int) {
        forward = to > step
        step = to.coerceIn(0, steps.lastIndex)
    }
    BackHandler { if (step > 0) go(step - 1) else onClose() }
    val c = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxSize(), color = c.background, contentColor = c.onBackground) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            Row(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Progress(step, steps.size, Modifier.weight(1f))
                Spacer(Modifier.size(12.dp))
                TextButton(onClick = onClose) { Text(if (last) "Close" else "Skip") }
            }
            AnimatedContent(
                step,
                transitionSpec = {
                    val dir = if (forward) 1 else -1
                    (slideInHorizontally { it / 6 * dir } + fadeIn()) togetherWith (slideOutHorizontally { -it / 6 * dir } + fadeOut())
                },
                modifier = Modifier.weight(1f),
                label = "step",
            ) { s ->
                PageColumn(maxWidth = 640.dp) {
                    when (steps[s]) {
                        Step.WELCOME -> Welcome()
                        Step.ANIMATION -> AnimationStep(container.motion)
                        Step.LOOK -> LookStep(container.motion)
                        Step.SIDE_HOME -> SideHomeStep(container.sideHome)
                        Step.UPDATES -> UpdatesStep(container.updater)
                        Step.DONE -> DoneStep(container)
                    }
                }
            }
            HorizontalDivider(thickness = 1.dp, color = c.outlineVariant)
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Row(
                    Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (step > 0) TextButton(onClick = { go(step - 1) }) { Text("Back") }
                    Spacer(Modifier.weight(1f))
                    Button(onClick = { if (last) onClose() else go(step + 1) }) {
                        Text(
                            when {
                                step == 0 -> "Get started"
                                last -> "Start using Foldate"
                                else -> "Next"
                            },
                        )
                    }
                }
            }
        }
    }
}

/** A bar for each step, filled up to this one. */
@Composable
private fun Progress(step: Int, count: Int, modifier: Modifier) {
    val c = MaterialTheme.colorScheme
    Row(
        modifier.semantics { contentDescription = "Step ${step + 1} of $count" },
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        repeat(count) { i ->
            Box(
                Modifier
                    .weight(1f)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(if (i <= step) c.primary else c.primary.copy(alpha = 0.16f)),
            )
        }
    }
}

@Composable
private fun StepHeader(icon: ImageVector, title: String, body: String) {
    Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        IconTile(icon, MaterialTheme.colorScheme.primary, size = 52.dp)
        Text(title, style = MaterialTheme.typography.headlineMedium)
        Text(body, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** One thing to do: its number (a tick once done), what and why, and the button that does it. */
@Composable
private fun Task(
    n: Int,
    title: String,
    body: String,
    done: Boolean,
    optional: Boolean = false,
    action: (@Composable () -> Unit)? = null,
) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(
            Modifier.size(28.dp).clip(CircleShape).background(if (done) c.tertiary else c.primary.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            if (done) Icon(FoldIcons.Check, "Done", tint = c.onTertiary, modifier = Modifier.size(16.dp))
            else Text("$n", style = MaterialTheme.typography.labelLarge, color = c.primary)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f, fill = false))
                if (done) StatusPill("Done", c.tertiary) else if (optional) StatusPill("Optional", c.secondary)
            }
            Text(body, style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
            if (!done && action != null) action()
        }
    }
}

// ── The steps ─────────────────────────────────────────────────────────────────

@Composable
private fun Welcome() {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 16.dp)
            .clip(MaterialTheme.shapes.large)
            .background(brandBrush(isSystemInDarkTheme()))
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        IconTile(FoldIcons.Flow, Color.White, size = 56.dp)
        Text("Welcome to Foldate", style = MaterialTheme.typography.headlineMedium, color = Color.White)
        Text(
            "It smooths the rough edges of your foldable. Setting it up takes about two minutes, and any step " +
                "can wait: each one opens the right Android screen for you, and nothing changes until you say so.",
            style = MaterialTheme.typography.bodyLarge,
            color = Color.White.copy(alpha = 0.86f),
        )
    }
    Section(title = "What it does") {
        SettingRow(
            "Fold animation",
            subtitle = "Covers the jump between the cover screen and the inner screen with an animation that follows " +
                "the hinge, so opening and closing feel smooth.",
            icon = FoldIcons.Flow,
        )
        RowDivider(64.dp)
        SettingRow(
            "Side Home",
            subtitle = "A home screen for half the screen. In a split, swipe up the bar under one half to change just " +
                "that half; one tap in Quick Settings puts it beside any app.",
            icon = FoldIcons.SideHome,
        )
        RowDivider(64.dp)
        SettingRow(
            "App pairs",
            subtitle = "Two apps you use together, side by side in one tap, from Foldate's icon or your home screen.",
            icon = FoldIcons.Split,
        )
        RowDivider(64.dp)
        SettingRow(
            "Private",
            subtitle = "No ads, no tracking, no account. Foldate only goes online to check GitHub for its own updates.",
            icon = FoldIcons.Shield,
        )
    }
}

@Composable
private fun AnimationStep(hub: MotionHub) {
    val context = LocalContext.current
    val settings by hub.settings.settings.collectAsStateWithLifecycle()
    var canOverlay by remember { mutableStateOf(hub.canDrawOverlays()) }
    var unrestricted by remember { mutableStateOf(runsUnrestricted(context)) }
    var notifications by remember { mutableStateOf(notificationsAllowed(context)) }
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { notifications = it }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        canOverlay = hub.canDrawOverlays()
        unrestricted = runsUnrestricted(context)
        notifications = notificationsAllowed(context)
    }
    val on = settings.live && canOverlay

    StepHeader(
        FoldIcons.Flow,
        "The fold animation",
        "When you open or close the phone, the screen jumps from one display to the other. Foldate covers that " +
            "moment with an animation that follows your hand.",
    )
    Section {
        Task(
            1,
            "Let Foldate draw over other apps",
            "The animation sits on top of whatever app is open, so Android asks first. In the list that opens, find " +
                "Foldate and turn it on, then come back.",
            done = canOverlay,
        ) {
            Button(onClick = {
                runCatching {
                    context.startActivity(
                        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, "package:${context.packageName}".toUri())
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }
            }) { Text("Allow") }
        }
        RowDivider(58.dp)
        Task(
            2,
            "Turn the animation on",
            "Turn it off any time in the Flow tab, or with the Fold animation tile in Quick Settings.",
            done = on,
        ) {
            Button(enabled = canOverlay, onClick = {
                hub.settings.update { it.copy(live = true) }
                MotionService.start(context)
            }) { Text("Turn on") }
        }
        RowDivider(58.dp)
        Task(
            3,
            "Keep it running",
            "To save battery, your phone may stop apps in the background, and the animation with them. Foldate only " +
                "works while the hinge moves, so this costs very little.",
            done = unrestricted,
        ) {
            FilledTonalButton(onClick = { askUnrestricted(context) }) { Text("Allow") }
        }
        RowDivider(58.dp)
        Task(
            4,
            "Show its notification",
            "Shows that the animation is on, with a Turn off button, and tells you when an update is out.",
            done = notifications,
            optional = true,
        ) {
            FilledTonalButton(onClick = { askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS) }) { Text("Allow") }
        }
    }
    if (on) {
        Hint(
            "Try it now: with the phone unlocked, close it and open it again. Android doesn't let apps draw over the " +
                "lock screen, so there's no animation while it's locked.",
            Modifier.padding(horizontal = 16.dp),
        )
    }
}

@Composable
private fun LookStep(hub: MotionHub) {
    StepHeader(
        FoldIcons.Drop,
        "Make it yours",
        "Pick how the animation looks; it plays below as it will on your phone. Liquid glass is clear glass over your " +
            "app that bends the light at its edges. Turn it off for a solid colour.",
    )
    GuideLookPicker(hub)
    Hint(
        "The Flow tab has the rest: a different look for folding, the colour of the edge, timing, and animations of " +
            "your own.",
        Modifier.padding(horizontal = 16.dp),
    )
}

@Composable
private fun SideHomeStep(sideHome: SideHomeSettings) {
    val context = LocalContext.current
    val settings by sideHome.state.collectAsStateWithLifecycle()
    var accessOn by remember { mutableStateOf(SplitAccess.enabled(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { accessOn = SplitAccess.enabled(context) }

    StepHeader(
        FoldIcons.SideHome,
        "Side Home",
        "A home screen for half the screen. In a split, swipe up the bar under one half and just that half goes to " +
            "Side Home; pick an app there and it opens in that half. With one app open, tap Side Home in Quick " +
            "Settings: your app moves over and Side Home opens beside it.",
    )
    Box(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .background(brandBrush(isSystemInDarkTheme()))
            .padding(16.dp),
        contentAlignment = Alignment.Center,
    ) {
        SideHomeDemo(
            Modifier
                .fillMaxWidth()
                .height(170.dp)
                .semantics {
                    contentDescription = "An app fills the screen. Quick Settings comes down and the Side Home tile " +
                        "is tapped: the app moves to the left and a home screen opens on the right."
                },
        )
    }
    Section {
        Task(
            1,
            "Turn on Foldate split screen",
            "Side Home needs Foldate's accessibility service to see which app is open and where. Android warns that " +
                "this means full control, as it does for every such service. Foldate only looks at where windows are " +
                "and which app each belongs to, never what's in them, and sends nothing anywhere.",
            done = accessOn,
        ) {
            AccessSetup(Modifier.padding(top = 4.dp))
        }
        RowDivider(58.dp)
        Task(
            2,
            "Add the Side Home tile",
            "Android asks once to put it in Quick Settings. You can move it to the front there, so it's always in reach.",
            done = settings.tile,
        ) {
            FilledTonalButton(onClick = { addTile(context, sideHome) }) { Text("Add tile") }
        }
        RowDivider(58.dp)
        Task(
            3,
            "Try it",
            "In a split, swipe up the small bar under either half. With one app open, swipe down from the top of the " +
                "screen and tap Side Home; in a split the tile gives each half its own Side Home, and on the home " +
                "screen it opens Side Home in both halves. Back in Side Home brings the app that was there back.",
            done = false,
        )
    }
}

/** Foldate is set up once and then works out of sight, so this is the moment to settle how new versions get there. */
@Composable
private fun UpdatesStep(updater: Updater) {
    val context = LocalContext.current
    val prefs by updater.settings.collectAsStateWithLifecycle()
    var canInstall by remember { mutableStateOf(updater.canInstall) }
    var notifications by remember { mutableStateOf(notificationsAllowed(context)) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { notifications = it }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        canInstall = updater.canInstall
        notifications = notificationsAllowed(context)
    }
    StepHeader(
        FoldIcons.Download,
        "Stay up to date",
        "New features and fixes come out often, and once it's set up you may hardly ever open Foldate. Choose how they " +
            "reach you.",
    )
    Section {
        Task(
            1,
            "Let Foldate update itself",
            "New versions install at a quiet moment, such as overnight, about a day after they come out. Android asks " +
                "once whether Foldate may install apps: turn on “Allow from this source”, then come back. Foldate only " +
                "ever installs its own updates, and Android checks that each one comes from the same maker.",
            done = prefs.autoInstall && canInstall,
        ) {
            Button(onClick = { updater.setAutoInstall(true) }) { Text("Turn on") }
        }
        RowDivider(58.dp)
        Task(
            2,
            "Get a notification",
            "Tells you when an update is out, or what's new after one has installed itself.",
            done = notifications,
            optional = true,
        ) {
            FilledTonalButton(onClick = { ask.launch(Manifest.permission.POST_NOTIFICATIONS) }) { Text("Allow") }
        }
    }
    Hint("Change your mind any time in the About tab.", Modifier.padding(horizontal = 16.dp))
}

@Composable
private fun DoneStep(container: AppContainer) {
    val context = LocalContext.current
    val c = MaterialTheme.colorScheme
    val motion by container.motion.settings.settings.collectAsStateWithLifecycle()
    val side by container.sideHome.state.collectAsStateWithLifecycle()
    val animationOn = motion.live && container.motion.canDrawOverlays()
    val sideHomeReady = SplitAccess.enabled(context) && side.tile

    StepHeader(FoldIcons.Check, "You're set", "Here's where things stand. Anything left waits in its tab.")
    Section {
        SettingRow("Fold animation", subtitle = if (animationOn) "On" else "Off: turn it on in the Flow tab", icon = FoldIcons.Flow) {
            StatusPill(if (animationOn) "On" else "Off", if (animationOn) c.tertiary else c.outline)
        }
        RowDivider(64.dp)
        SettingRow(
            "Side Home",
            subtitle = if (sideHomeReady) "Swipe up a bar under a split, or tap Side Home in Quick Settings" else "Finish setting it up in the Split tab",
            icon = FoldIcons.SideHome,
        ) {
            StatusPill(if (sideHomeReady) "Ready" else "Not yet", if (sideHomeReady) c.tertiary else c.outline)
        }
        RowDivider(64.dp)
        val byItself = container.updater.installsItself
        val told = notificationsAllowed(context)
        SettingRow(
            "Updates",
            subtitle = when {
                byItself -> "Foldate updates itself"
                told -> "You'll get a notification when one is out"
                else -> "Open Foldate now and then to hear of one, or turn on Update by itself in the About tab"
            },
            icon = FoldIcons.Download,
        ) {
            StatusPill(if (byItself) "By itself" else if (told) "On" else "Off", if (byItself || told) c.tertiary else c.outline)
        }
    }
    Section(title = "Where things are") {
        SettingRow("Flow", subtitle = "The fold animation: on and off, its look, and its speed", icon = FoldIcons.Flow)
        RowDivider(64.dp)
        SettingRow("Cover", subtitle = "What the cover screen shows while the phone is open, and as it opens and folds", icon = FoldIcons.Cover)
        RowDivider(64.dp)
        SettingRow("Split", subtitle = "Side Home, app pairs, and tips for One UI's own split screen", icon = FoldIcons.Split)
        RowDivider(64.dp)
        SettingRow("About", subtitle = "Updates from GitHub, privacy, and this guide again", icon = FoldIcons.Info)
    }
}
