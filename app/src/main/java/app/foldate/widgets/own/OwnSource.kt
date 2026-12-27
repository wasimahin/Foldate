// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.widgets.own

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.drawable.AdaptiveIconDrawable
import android.provider.AlarmClock
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.toBitmap
import app.foldate.split.AppPair
import app.foldate.split.PairLauncher
import app.foldate.split.PairStore
import app.foldate.split.WallpaperWash
import app.foldate.ui.PictureBox
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.withContext

/** Where Foldate's own widgets get what they show. Shared by all of them, on any thread. */
class OwnSource(
    private val app: Context,
    val look: StateFlow<OwnLook>,
    val folds: FoldLog,
    private val pairs: PairStore,
    private val counting: StateFlow<Boolean>,
) {
    /** Copies of the pictures chosen for photo widgets. */
    val pictures = PictureBox(app, "widgets")

    /** Emits when something other than the time may have changed. */
    val changes: Flow<List<Any>> = combine(look, folds.changes, pairs.pairs, counting) { a, b, c, d -> listOf(a, b, c, d) }

    val isCounting: Boolean get() = counting.value

    /** Pairs drawn before, so that the next widget to show them needn't wait. */
    @Volatile private var known: Map<AppPair, PairPicture> = emptyMap()

    /** [pairPictures] as they were last time, at once. Null if there are any that haven't been loaded yet. */
    fun knownPairs(wanted: String?): List<PairPicture>? {
        val now = known
        return shown(pairs.pairs.value, wanted).map { now[it] ?: return null }
    }

    private fun shown(from: List<AppPair>, wanted: String?) = (from.take(3) + from.filter { it.encode() == wanted }).distinct()

    fun wallpaper(): Int = WallpaperWash.of(app).first.toArgb()

    /** The saved pairs whose apps are both there, with their icons. The one called [wanted] is among them if it's still saved. */
    suspend fun pairPictures(wanted: String?): List<PairPicture> = withContext(Dispatchers.IO) {
        val there = pairs.pairs.value.filter { PairLauncher.installed(app, it.first) && PairLauncher.installed(app, it.second) }
        shown(there, wanted).map(::picture).also { found -> known = known + found.associateBy { it.pair } }
    }

    private fun picture(pair: AppPair) = PairPicture(
        pair, PairLauncher.label(app, pair.first) to PairLauncher.label(app, pair.second), icon(pair.first), icon(pair.second),
    )

    /** The app's one-color icon, if it has one, so the widget can draw it in its own color. Otherwise its usual one, in greys. */
    private fun icon(pkg: String): IconPicture? = runCatching {
        val whole = app.packageManager.getApplicationIcon(pkg)
        val shape = (whole as? AdaptiveIconDrawable)?.monochrome
        if (shape != null) {
            val bitmap = createBitmap(ICON_PX, ICON_PX)
            // An adaptive icon's layers reach half as far again as what's seen of them.
            val out = (ICON_PX * AdaptiveIconDrawable.getExtraInsetFraction()).toInt()
            shape.setBounds(-out, -out, ICON_PX + out, ICON_PX + out)
            shape.draw(Canvas(bitmap))
            IconPicture(bitmap, mask = true)
        } else {
            val grey = createBitmap(ICON_PX, ICON_PX)
            val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) }) }
            val plain: Bitmap = whole.toBitmap(ICON_PX, ICON_PX)
            Canvas(grey).drawBitmap(plain, 0f, 0f, paint)
            IconPicture(grey, mask = false)
        }
    }.getOrNull()

    /** What a tap on the widget opens, or null for nothing. A pair is opened by where the tap was, not from here. */
    fun opens(spec: OwnSpec): Intent? {
        if (spec.opens == OwnSpec.NOTHING) return null
        val pm = app.packageManager
        spec.opens?.let { return pm.getLaunchIntentForPackage(it) }
        return when (spec.kind) {
            // Asking the clock app for its alarms would take a permission. Opening it doesn't.
            Kind.CLOCK -> pm.resolveActivity(Intent(AlarmClock.ACTION_SHOW_ALARMS), 0)?.activityInfo?.packageName?.let { pm.getLaunchIntentForPackage(it) }
            Kind.CALENDAR, Kind.COUNTDOWN, Kind.YEAR -> Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALENDAR)
            Kind.BATTERY -> Intent(Intent.ACTION_POWER_USAGE_SUMMARY)
            Kind.SCREENS, Kind.FOLDS, Kind.HINGE, Kind.PAIRS, Kind.PHOTO -> null
        }?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    internal companion object {
        const val ICON_PX = 144
        val READER: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(2)
    }
}
