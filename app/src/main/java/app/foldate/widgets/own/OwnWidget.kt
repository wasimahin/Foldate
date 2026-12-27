// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.widgets.own

import app.foldate.motion.SlideEvery

/** What the picker groups them by. */
enum class Family(val label: String, val about: String) {
    FOLD("Fold", "Only a foldable can have these."),
    TIME("Time", "From this minute to the whole year."),
    YOURS("Yours", "Your battery and your pictures."),
}

/**
 * One design of a widget. [w] by [h] is the size it starts out with, in grid cells, and [suits] says which sizes it can fill: a
 * widget pulled to a size its design can't use changes to one that shows more, or less.
 */
enum class Face(val label: String, val w: Int, val h: Int, private val suited: (Int, Int) -> Boolean = { _, _ -> true }) {
    SHAPES("Shapes", 2, 2, { w, h -> w == 2 && h >= 2 }),
    SCREENS_WEEK("Week", 4, 2, { w, h -> w >= 3 && h >= 2 }),
    SHARE("Share", 2, 2),

    COUNT("Count", 2, 2, { w, h -> w <= 2 || h == 1 }),
    FOLDS_WEEK("Week", 4, 2, { w, h -> w >= 3 && h >= 2 }),
    DAY("Day", 2, 2, { w, h -> w >= 2 && h >= 2 }),

    PROFILE("Profile", 2, 2),
    HINGE_DIAL("Dial", 2, 2, { w, h -> w >= 2 && h >= 2 }),

    ROW("Row", 4, 2, { w, _ -> w >= 3 }),
    ONE("One", 2, 2, { w, _ -> w <= 2 }),

    STACKED("Stacked", 2, 2, { w, h -> w == 1 || h >= 2 }),
    LINE("One line", 4, 2, { w, _ -> w >= 2 }),
    CLOCK_DIAL("Dial", 2, 2),
    CREASE("Crease", 4, 2, { w, _ -> w >= 2 }),
    FLIP("Flip", 4, 2, { w, _ -> w >= 2 }),
    CLOCK_RING("Ring", 2, 2, { w, h -> w >= 2 && h >= 2 }),
    OUTLINE("Outline", 2, 2, { w, h -> w == 1 || h >= 2 }),
    WORDS("In words", 2, 2, { w, h -> w >= 2 && h >= 2 }),

    DATE("Date", 2, 2, { w, _ -> w <= 2 }),
    MONTH("Month", 2, 2, { w, h -> w >= 2 && h >= 2 }),
    CALENDAR_WEEK("Week", 4, 2, { w, _ -> w >= 3 }),

    NUMBER("Number", 2, 2),
    COUNT_RING("Ring", 2, 2),
    COUNT_DOTS("Dots", 2, 2, { w, h -> w >= 2 && h >= 2 }),

    YEAR_DOTS("Dots", 4, 2, { w, h -> w >= 3 && h >= 2 }),
    MONTHS("Months", 2, 2, { w, h -> w >= 2 && h >= 2 }),
    BAR("Bar", 4, 1),

    FILL("Fill", 2, 2),
    BATTERY_RING("Ring", 2, 2),
    CELLS("Cells", 4, 2, { w, _ -> w >= 3 }),

    FULL("Full", 2, 2),
    ARCH("Arch", 2, 2),
    CIRCLE("Circle", 2, 2),
    PHOTO_TIME("With the time", 4, 2, { w, h -> w >= 2 && h >= 2 }),
    ;

    fun suits(w: Int, h: Int) = suited(w, h)
}

/** Foldate's own widgets. [leastW] is as narrow as it goes, and [mostH] as tall, in grid cells. */
enum class Kind(val label: String, val about: String, val family: Family, val faces: List<Face>, val leastW: Int = 1, val mostH: Int = 4) {
    SCREENS(
        "Two screens", "How long you've used each screen today, and how that splits.", Family.FOLD,
        listOf(Face.SHAPES, Face.SCREENS_WEEK, Face.SHARE), leastW = 2,
    ),
    FOLDS("Folds", "How often you've opened your phone, today and this week.", Family.FOLD, listOf(Face.COUNT, Face.FOLDS_WEEK, Face.DAY)),
    HINGE("Hinge", "How far open the phone is. It moves as you fold.", Family.FOLD, listOf(Face.PROFILE, Face.HINGE_DIAL)),
    PAIRS("Pairs", "Two apps, one tap: they open side by side.", Family.FOLD, listOf(Face.ROW, Face.ONE)),
    CLOCK(
        "Clock", "Eight clocks. They change size with the widget.", Family.TIME,
        listOf(Face.STACKED, Face.LINE, Face.CLOCK_DIAL, Face.CREASE, Face.FLIP, Face.CLOCK_RING, Face.OUTLINE, Face.WORDS),
    ),
    CALENDAR("Calendar", "The date, the week or the month.", Family.TIME, listOf(Face.DATE, Face.MONTH, Face.CALENDAR_WEEK)),
    COUNTDOWN("Countdown", "Days until something, or days since.", Family.TIME, listOf(Face.NUMBER, Face.COUNT_RING, Face.COUNT_DOTS)),
    YEAR("Year", "Where you are in the year.", Family.TIME, listOf(Face.YEAR_DOTS, Face.MONTHS, Face.BAR), leastW = 2),
    BATTERY("Battery", "What's left, and when it's full.", Family.YOURS, listOf(Face.FILL, Face.BATTERY_RING, Face.CELLS)),
    PHOTO("Photo", "Your pictures, in a shape you pick.", Family.YOURS, listOf(Face.FULL, Face.ARCH, Face.CIRCLE, Face.PHOTO_TIME), mostH = 6),
    ;

    /** The design to draw at [w] by [h]: the one that was chosen, if it can fill that. */
    fun faceAt(chosen: Face, w: Int, h: Int): Face =
        chosen.takeIf { it in faces && it.suits(w, h) } ?: faces.firstOrNull { it.suits(w, h) } ?: faces.first()
}

/** One of Foldate's own widgets, as the user set it up. */
data class OwnSpec(
    val kind: Kind,
    val face: Face = kind.faces.first(),
    /** Its own look, or null for the one all of them share. */
    val look: OwnLook? = null,
    /** Countdown: the day (since 1970), its name, and the day it was chosen, where its ring starts. */
    val day: Long? = null,
    val name: String = "",
    val from: Long? = null,
    /** Photo: Foldate's copies, and how long each is shown. */
    val pictures: List<String> = emptyList(),
    val every: SlideEvery = SlideEvery.HOUR,
    /** Pairs: the one pair the small design shows (as [app.foldate.split.AppPair.encode] writes it), or null for the first. */
    val pair: String? = null,
    /** What a tap opens instead of the usual: an app's package name, or [NOTHING]. */
    val opens: String? = null,
) {
    fun encode(): String = encodeFields(
        *listOfNotNull(
            "kind" to kind.name,
            "face" to face.name,
            look?.let { "look" to it.encode() },
            day?.let { "day" to "$it" },
            name.takeIf { it.isNotEmpty() }?.let { "name" to it },
            from?.let { "from" to "$it" },
            pictures.takeIf { it.isNotEmpty() }?.let { "pictures" to it.joinToString("/") },
            "every" to every.name,
            pair?.let { "pair" to it },
            opens?.let { "opens" to it },
        ).toTypedArray(),
    )

    companion object {
        const val NOTHING = "nothing"

        /** What stands for a widget's app in [app.foldate.widgets.PlacedWidget.provider]. Never a real app's. */
        const val PROVIDER = "foldate/own"

        /** Null for a widget this version of Foldate doesn't know. */
        fun decode(text: String?): OwnSpec? {
            val f = decodeFields(text)
            val kind = Kind.entries.firstOrNull { it.name == f["kind"] } ?: return null
            return OwnSpec(
                kind = kind,
                face = kind.faces.firstOrNull { it.name == f["face"] } ?: kind.faces.first(),
                look = OwnLook.decode(f["look"]),
                day = f["day"]?.toLongOrNull(),
                name = f["name"].orEmpty(),
                from = f["from"]?.toLongOrNull(),
                // Only ever names of files in Foldate's own folder.
                pictures = f["pictures"].orEmpty().split('/').filter { it.isNotBlank() && it != "." && it != ".." },
                every = named(f["every"], SlideEvery.HOUR),
                pair = f["pair"],
                opens = f["opens"],
            )
        }
    }
}
