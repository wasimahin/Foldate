// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.report

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.app.NotificationManager
import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.PowerManager
import android.view.Display
import app.foldate.AppContainer
import app.foldate.BuildConfig
import app.foldate.motion.MotionSettings
import app.foldate.split.SplitAccess
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** One part of the report: a heading and its lines. */
data class ReportPart(val title: String, val lines: List<String>)

/**
 * What helps to find a problem, as text the user reads before sharing it. It's about the phone and Foldate, not about the
 * person: no app names, messages, pictures, widgets' names or anything typed.
 */
object ProblemReport {
    fun make(context: Context, container: AppContainer): String = text(
        listOf(
            ReportPart("Phone", phone(context)),
            ReportPart("Foldate", foldate(context, container)),
            ReportPart("Settings", settings(container.motion.settings.settings.value) + side(container)),
            ReportPart("Latest folds and unfolds", container.motion.reports.value.takeLast(8).map { it.summary() }),
            ReportPart("Why Foldate last closed", closed(context)),
            ReportPart("Last crash", CrashNote.read(context)?.let { masked(it) }?.lines().orEmpty()),
        ),
    )

    /** Parts with nothing in them are left out. */
    internal fun text(parts: List<ReportPart>): String = parts.filter { it.lines.isNotEmpty() }
        .joinToString("\n\n") { p -> p.title.uppercase() + "\n" + p.lines.joinToString("\n") }

    private val ours = Regex("^(android|androidx|com\\.android|dalvik|java|javax|kotlin|kotlinx|libcore|sun|app\\.foldate)\\b")
    private val names = Regex("\\b[A-Za-z]\\w*(\\.\\w+){2,}")
    private val places = Regex("\\b(content|file|https?)://\\S+|(?<![\\w.])/(data|storage|sdcard|mnt)/\\S+")

    /** Android's own messages can name other apps and files: those are left out. */
    internal fun masked(text: String): String = text.lineSequence().joinToString("\n") { line ->
        if (line.trimStart().startsWith("at ")) line
        else places.replace(line, "[a file]").let { names.replace(it) { m -> if (ours.containsMatchIn(m.value)) m.value else "[an app]" } }
    }

    private fun phone(context: Context): List<String> {
        val displays = context.getSystemService(DisplayManager::class.java).displays.map { d: Display ->
            val m = d.mode
            "Screen ${d.displayId}: ${m.physicalWidth} × ${m.physicalHeight}, ${m.refreshRate.toInt()} Hz"
        }
        return listOf(
            "${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})",
            "Android ${Build.VERSION.RELEASE} (${Build.VERSION.SDK_INT})${oneUi()?.let { ", One UI $it" }.orEmpty()}, security update ${Build.VERSION.SECURITY_PATCH}",
        ) + displays
    }

    private fun oneUi(): String? = runCatching {
        oneUiName(Build.VERSION::class.java.getField("SEM_PLATFORM_INT").getInt(null))
    }.getOrNull()

    /** Samsung counts One UI from 90000: 150100 is 6.1. */
    internal fun oneUiName(platform: Int): String? {
        val n = platform - 90_000
        return if (n < 10_000) null else "${n / 10_000}.${n / 100 % 100}"
    }

    private fun foldate(context: Context, container: AppContainer): List<String> {
        val status = container.motion.status.value
        val power = context.getSystemService(PowerManager::class.java)
        fun yes(on: Boolean) = if (on) "yes" else "no"
        return listOfNotNull(
            "Version ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
            "Animation running: ${yes(status.running)}, connected: ${yes(status.connected)}",
            status.feed.takeIf { it.isNotBlank() },
            status.states.takeIf { it.isNotBlank() }?.let { "Fold states: $it" },
            status.earlyWake.takeIf { it.isNotBlank() }?.let { "Early wake: $it" },
            "Can light both screens: ${yes(status.canLightBoth)}",
            status.overlayFlag.takeIf { it.isNotBlank() },
            status.error?.let { "Problem: $it" },
            "May draw over apps: ${yes(container.motion.canDrawOverlays())}",
            "May run in the background freely: ${yes(power.isIgnoringBatteryOptimizations(context.packageName))}",
            "Battery saver on: ${yes(power.isPowerSaveMode)}",
            "Notifications: ${yes(context.getSystemService(NotificationManager::class.java).areNotificationsEnabled())}",
            "Split screen service on: ${yes(SplitAccess.running() != null)}",
            "Hearing what's playing: ${container.sound.hearing.value.name.lowercase().replace('_', ' ')}",
        )
    }

    internal fun settings(s: MotionSettings): List<String> = listOf(
        "Animation: ${if (s.live) "on" else "off"}, unfold ${s.unfold.style.name.lowercase()}${if (s.unfold.glass) " glass" else ""}, fold ${
            if (!s.foldOn) "off" else if (s.foldSame) "the same" else s.fold.style.name.lowercase()
        }",
        "Feel ${s.feel.name.lowercase()}, reveal ${s.reveal.name.lowercase()}, pause ${s.pause.label}, rotation hold ${s.rotationHold.label}",
        "Early wake: ${if (s.earlyWake) s.wakeSpeed.label else "off"}",
        "Both screens: ${if (s.bothScreens) "${s.cover.style.label}, ${s.handover.label}" else "off"}",
        "Always-on cover screen: " + if (!s.always.on) "off" else {
            "${s.always.back.label}${if (s.always.music) ", music ${s.always.sound.design.label}" else ""}, clock ${s.always.clock.label}, at night ${s.always.night.label.lowercase()}, stay on ${s.always.stay.label.lowercase()}" +
                if (s.always.chargingOnly) ", only charging" else ""
        },
    )

    private fun side(container: AppContainer): List<String> {
        val s = container.sideHome.state.value
        return listOf(
            "Side Home: bars ${if (s.bars) "on" else "off"}, tile ${if (s.tile) "added" else "not added"}, ${container.pairs.pairs.value.size} app pairs",
            "Widgets: ${container.widgets.side.value.size} in Side Home, ${container.widgets.cover.value.size} on the cover screen",
        )
    }

    private fun closed(context: Context): List<String> = runCatching {
        val time = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault())
        context.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(context.packageName, 0, 6).map {
            "${time.format(Instant.ofEpochMilli(it.timestamp))}: ${reason(it.reason)}${it.description?.let { d -> " (${masked(d)})" }.orEmpty()}"
        }
    }.getOrDefault(emptyList())

    internal fun reason(code: Int): String = when (code) {
        ApplicationExitInfo.REASON_EXIT_SELF -> "closed itself"
        ApplicationExitInfo.REASON_SIGNALED -> "stopped by Android"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "the phone ran out of memory"
        ApplicationExitInfo.REASON_CRASH, ApplicationExitInfo.REASON_CRASH_NATIVE -> "crashed"
        ApplicationExitInfo.REASON_ANR -> "stopped responding"
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "couldn't start"
        ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "a permission changed"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "stopped for using too much battery"
        ApplicationExitInfo.REASON_USER_REQUESTED -> "stopped by you"
        ApplicationExitInfo.REASON_USER_STOPPED -> "the user was switched"
        ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "something it needs stopped"
        ApplicationExitInfo.REASON_FREEZER -> "frozen by Android"
        ApplicationExitInfo.REASON_PACKAGE_UPDATED -> "updated"
        ApplicationExitInfo.REASON_PACKAGE_STATE_CHANGE -> "turned off or on in Settings"
        else -> "other reasons"
    }
}
