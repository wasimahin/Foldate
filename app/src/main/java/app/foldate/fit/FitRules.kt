// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.fit

import app.foldate.device.InnerShape

/** Pure Kotlin. Everything here is unit-tested in FitRulesTest. */

enum class OrientationLock { NONE, PORTRAIT, LANDSCAPE }

/** What Foldate can read about an app through public APIs. */
data class AppFacts(
    val packageName: String,
    val label: String,
    val targetSdk: Int,
    val isGame: Boolean,
    /** android.window.PROPERTY_COMPAT_ALLOW_RESTRICTED_RESIZABILITY = true (the Android 16 opt-out). */
    val optedOutOfResizing: Boolean,
    /** false when the app sets PROPERTY_COMPAT_ALLOW_USER_ASPECT_RATIO_OVERRIDE = false. */
    val userOverrideAllowed: Boolean,
    val orientationLock: OrientationLock,
)

enum class FitVerdict(val sortOrder: Int) {
    LIKELY_BOXED(0),
    MAY_BE_BOXED(1),
    GAME(2),
    /** Old rules apply, but nothing is locked and the app resizes by default. */
    PROBABLY_FILLS(3),
    FILLS(4),
}

data class FitPrediction(
    val verdict: FitVerdict,
    val reasons: List<String>,
    /** Samsung's App aspect ratios menu is worth trying. */
    val settingsMenuHelps: Boolean,
)

object FitRules {
    const val ANDROID_16 = 36
    const val ANDROID_17 = 37

    /** android:resizeableActivity defaults to true for apps targeting Android 7 (API 24) or newer. */
    const val RESIZABLE_BY_DEFAULT = 24

    /**
     * Predicts how an app behaves on the inner (large) screen.
     *
     * Platform rules (developer.android.com, Android 16 and 17 behaviour changes):
     * - On Android 16+, apps targeting API 36+ have orientation, aspect-ratio and resizability
     *   limits ignored on screens >= 600dp, unless they opt out.
     * - On Android 17+, apps targeting API 37+ can no longer opt out.
     * - Games (android:appCategory="game") are exempt.
     */
    fun predict(app: AppFacts, osSdk: Int, shape: InnerShape): FitPrediction {
        val reasons = mutableListOf<String>()
        val built = "Built for ${androidName(app.targetSdk)}"

        val limitsIgnored = when {
            app.isGame -> false
            osSdk >= ANDROID_17 && app.targetSdk >= ANDROID_17 -> true
            osSdk >= ANDROID_16 && app.targetSdk >= ANDROID_16 -> !app.optedOutOfResizing
            else -> false
        }

        val verdict: FitVerdict
        if (limitsIgnored) {
            verdict = FitVerdict.FILLS
            reasons += "$built, so Android stretches it to fit big screens."
            if (app.optedOutOfResizing) reasons += "Its opt-out from resizing no longer applies on Android 17."
        } else {
            when {
                app.isGame -> reasons += "Games are allowed to keep a fixed shape on big screens."
                app.optedOutOfResizing -> reasons += "$built, but it opted out of big-screen resizing."
                else -> reasons += "$built, from before Android's big-screen rules, so its shape limits still apply."
            }
            val against = lockedAgainst(app.orientationLock, shape)
            val resizesByDefault = app.targetSdk >= RESIZABLE_BY_DEFAULT
            verdict = when {
                app.isGame -> FitVerdict.GAME
                against == true -> FitVerdict.LIKELY_BOXED
                app.orientationLock == OrientationLock.NONE && resizesByDefault -> FitVerdict.PROBABLY_FILLS
                else -> FitVerdict.MAY_BE_BOXED
            }
            reasons += lockReason(app.orientationLock, shape, against, resizesByDefault)
        }

        val menuHelps = app.userOverrideAllowed &&
            verdict != FitVerdict.FILLS && verdict != FitVerdict.PROBABLY_FILLS
        if (!app.userOverrideAllowed) {
            reasons += "It blocks Samsung's aspect-ratio menu, so Settings can't change it."
        }
        return FitPrediction(verdict, reasons, menuHelps)
    }

    /** Short, ordered steps for the detail screen. */
    fun advice(p: FitPrediction): List<String> = when {
        p.verdict == FitVerdict.FILLS || p.verdict == FitVerdict.PROBABLY_FILLS -> listOf(
            "It should fill the inner screen. Nothing to do.",
            "If it looks boxed in or stretched, open its settings and check App aspect ratios.",
        )
        p.settingsMenuHelps -> listOf(
            "Open the app's settings below.",
            "Tap App aspect ratios.",
            "Choose Full screen.",
            "Open the app on the inner screen and check it looks right.",
        )
        else -> listOf(
            "Samsung's menu can't change this app.",
            "Power mode, coming in a later version, can override it.",
            "You can also ask the developer to support large screens.",
        )
    }

    /** true = locked against the screen's shape, false = matches it, null = not locked or unknown shape. */
    private fun lockedAgainst(lock: OrientationLock, shape: InnerShape): Boolean? = when {
        lock == OrientationLock.NONE || shape == InnerShape.UNKNOWN -> null
        shape == InnerShape.WIDE -> lock == OrientationLock.PORTRAIT
        else -> lock == OrientationLock.LANDSCAPE
    }

    private fun lockReason(
        lock: OrientationLock,
        shape: InnerShape,
        against: Boolean?,
        resizesByDefault: Boolean,
    ): String {
        val lockName = if (lock == OrientationLock.PORTRAIT) "portrait" else "landscape"
        return when {
            lock == OrientationLock.NONE && resizesByDefault ->
                "It doesn't lock its orientation and resizes by default, so it should fill the screen. A few apps turn resizing off; if this one looks boxed in, check its settings."
            lock == OrientationLock.NONE ->
                "It doesn't lock its orientation, but apps this old don't resize by default, so it may be boxed in or scaled after you unfold."
            shape == InnerShape.UNKNOWN ->
                "It's locked to $lockName. Unfold the phone once so Foldate can tell whether that leaves bars."
            against == true && shape == InnerShape.WIDE ->
                "It's locked to portrait, so expect black bars on this wide inner screen."
            against == true ->
                "It's locked to landscape, so expect black bars on this tall inner screen."
            else ->
                "It's locked to $lockName, which suits this screen held one way, but you'll see bars when you turn the phone."
        }
    }

    fun androidName(api: Int): String = when (api) {
        37 -> "Android 17"
        36 -> "Android 16"
        35 -> "Android 15"
        34 -> "Android 14"
        33 -> "Android 13"
        32 -> "Android 12L"
        31 -> "Android 12"
        30 -> "Android 11"
        29 -> "Android 10"
        28 -> "Android 9"
        27 -> "Android 8.1"
        26 -> "Android 8"
        25 -> "Android 7.1"
        24 -> "Android 7"
        else -> if (api > 37) "API level $api" else "Android 6 or older"
    }
}
