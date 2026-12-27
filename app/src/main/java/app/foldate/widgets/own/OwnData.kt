// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.widgets.own

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.BatteryManager
import android.text.format.DateFormat
import app.foldate.split.AppPair
import java.util.Calendar
import java.util.Locale

/** The battery now. [full] is how long until it is, in ms: null while it isn't charging, -1 when the phone doesn't know. */
data class BatteryNow(val level: Int, val full: Long? = null) {
    companion object {
        fun read(context: Context): BatteryNow {
            val battery = context.getSystemService(BatteryManager::class.java)
            val level = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).coerceIn(0, 100)
            return BatteryNow(level, if (battery.isCharging) runCatching { battery.computeChargeTimeRemaining() }.getOrDefault(-1L) else null)
        }
    }
}

/**
 * How far open the phone is. Samsung phones tell apps only shut, part open or flat, whatever the angle: then [exact] is false,
 * and the widget says so in words rather than with a number that could be wrong.
 */
data class HingeNow(val angle: Float, val exact: Boolean) {
    val word: String get() = if (angle < SHUT) "Closed" else if (angle < FLAT) "Part open" else "Flat"

    companion object {
        private const val SHUT = 8f
        private const val FLAT = 172f

        /** A sensor with steps larger than this doesn't measure the angle. */
        private const val COARSE = 20f

        fun sensor(context: Context): Sensor? = context.getSystemService(SensorManager::class.java)?.getDefaultSensor(Sensor.TYPE_HINGE_ANGLE)

        fun isExact(sensor: Sensor?): Boolean = sensor != null && sensor.resolution < COARSE
    }
}

/** An app's icon: only its shape, to be drawn in the widget's own color ([mask]), or as it is but in greys. */
class IconPicture(val bitmap: Bitmap, val mask: Boolean)

/** A pair, its apps' names and their icons. */
class PairPicture(val pair: AppPair, val names: Pair<String, String>, val first: IconPicture?, val second: IconPicture?)

/** Everything a widget may show, at one moment. */
class OwnData(
    val now: Calendar,
    val battery: BatteryNow = BatteryNow(76),
    val folds: FoldNow = FoldNow((-6L..0L).map { FoldDay(it) }),
    /** The fold animation is on, so folds and screen time are being counted. */
    val counting: Boolean = true,
    val hinge: HingeNow = HingeNow(180f, false),
    /** Null while their icons are being loaded. */
    val pairs: List<PairPicture>? = emptyList(),
    val picture: Drawable? = null,
    val twentyFour: Boolean = false,
) {
    /** For choosing a widget: with believable numbers until there are real ones, and a battery that shows what the design does. */
    fun sampled(): OwnData = OwnData(
        now, BatteryNow(76), if (folds.days.count { it.opens > 0 } < 3) sample(folds.today.day) else folds, true, if (hinge.exact) HingeNow(128f, true) else HingeNow(110f, false), pairs, picture, twentyFour,
    )

    private companion object {
        fun sample(today: Long): FoldNow {
            val opens = listOf(52, 61, 38, 44, 55, 45, 47)
            val inner = listOf(156, 204, 246, 276, 132, 180, 192)
            val cover = listOf(48, 66, 36, 30, 78, 60, 48)
            val shape = listOf(0, 0, 0, 0, 0, 0, 2, 5, 3, 1, 2, 4, 6, 3, 2, 1, 4, 7, 5, 2, 0, 0, 0, 0)
            return FoldNow(
                opens.indices.map { i ->
                    val hours = shape.toMutableList()
                    hours[12] = (hours[12] + opens[i] - shape.sum()).coerceAtLeast(0)
                    FoldDay(today - 6 + i, hours, inner[i] * 60_000L, cover[i] * 60_000L)
                },
                usual = 53,
            )
        }
    }
}

/** "3h 12m", or "48m". */
internal fun spanText(ms: Long): String {
    val minutes = ms / 60_000
    return if (minutes < 60) "${minutes}m" else "${minutes / 60}h ${minutes % 60}m"
}

/** A date written the way the phone's language does it, with the parts in [skeleton]. */
internal fun dateText(skeleton: String, at: Calendar): String =
    DateFormat.format(DateFormat.getBestDateTimePattern(Locale.getDefault(), skeleton), at).toString()

/** Noon on [day] (days since 1970), which no change of the clocks can move to another day. */
internal fun calendarOf(day: Long): Calendar = java.time.LocalDate.ofEpochDay(day).let { d ->
    Calendar.getInstance().apply { clear(); set(d.year, d.monthValue - 1, d.dayOfMonth, 12, 0) }
}
