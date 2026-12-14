// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.split

import android.content.Context
import androidx.core.content.edit

/**
 * What you open from Side Home, kept on the phone so Side Home can suggest it: the apps you open most recently, and
 * for each app, the apps you open beside it. Nothing leaves the phone.
 */
class SideHistory(context: Context) {
    private val prefs = context.getSharedPreferences("side_home", Context.MODE_PRIVATE)

    /** Notes that [pkg] was opened beside [other] (if known). */
    fun opened(pkg: String, other: String?) {
        prefs.edit {
            putString(RECENT, bump(prefs.getString(RECENT, null), pkg, MAX_RECENT))
            if (other != null && other != pkg) {
                putString(BESIDE + other, bump(prefs.getString(BESIDE + other, null), pkg, MAX_BESIDE))
                putString(BESIDE + pkg, bump(prefs.getString(BESIDE + pkg, null), other, MAX_BESIDE))
            }
        }
    }

    fun recent(): List<String> = split(prefs.getString(RECENT, null))

    fun beside(other: String): List<String> = split(prefs.getString(BESIDE + other, null))

    companion object {
        private const val RECENT = "recent"
        private const val BESIDE = "beside:"
        private const val MAX_RECENT = 12
        private const val MAX_BESIDE = 8

        private fun split(s: String?) = s.orEmpty().split(',').filter { it.isNotBlank() }

        /** [pkg] moved to the front of a comma list, which keeps at most [max] entries. */
        internal fun bump(list: String?, pkg: String, max: Int): String =
            (listOf(pkg) + split(list).filter { it != pkg }).take(max).joinToString(",")

        /**
         * Up to [count] apps for Side Home's dock: what you've opened beside [other] before, then apps paired with it,
         * then what you've opened lately. Never [other] itself (it's already on screen) or anything not installed.
         */
        /**
         * The dock: the two apps you've opened most often beside [other], then apps already running (reopening one
         * keeps its place), then [other]'s pair partners, then what you opened last anywhere.
         */
        fun suggest(
            beside: List<String>,
            paired: List<String>,
            recent: List<String>,
            other: String?,
            installed: Set<String>,
            running: List<String> = emptyList(),
            count: Int = 5,
        ): List<String> =
            (beside.take(2) + running + paired + recent + beside).distinct().filter { it != other && it in installed }.take(count)
    }
}
