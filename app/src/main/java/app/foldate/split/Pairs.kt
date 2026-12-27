// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.split

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.Icon
import androidx.core.content.edit
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Two apps to open side by side: [first] on the left (or top), [second] on the right (or bottom). */
data class AppPair(val first: String, val second: String) {
    val id: String get() = "pair:$first|$second"

    fun swapped() = AppPair(second, first)

    /** The app paired with [pkg], or null if [pkg] isn't in this pair. */
    fun partnerOf(pkg: String): String? = when (pkg) {
        first -> second
        second -> first
        else -> null
    }

    /**
     * Which app goes into this half, and which beside it. [inFirst]: this half is the left or top one. An app that's already
     * in the other half ([there]) stays in it, even if the pair has it in this one: Android brings an open app forward where
     * it is, so asking for it here would only put it on top of the other over there.
     */
    fun around(inFirst: Boolean, there: String?): Pair<String, String> {
        val (here, beside) = if (inFirst) first to second else second to first
        return if (there == here) beside to here else here to beside
    }

    fun encode() = "$first|$second"

    companion object {
        fun decode(s: String): AppPair? {
            val parts = s.split('|')
            if (parts.size != 2 || parts.any { it.isBlank() } || parts[0] == parts[1]) return null
            return AppPair(parts[0].trim(), parts[1].trim())
        }

        /** Saved pairs in order, without duplicates or broken lines. */
        fun decodeAll(text: String?): List<AppPair> =
            text.orEmpty().lines().mapNotNull { decode(it) }.distinct()

        fun encodeAll(pairs: List<AppPair>) = pairs.joinToString("\n") { it.encode() }
    }
}

/**
 * Saved pairs, on the phone. The first few also appear when you long-press Foldate's icon, and any pair can be
 * pinned to the home screen as its own icon.
 */
class PairStore(private val context: Context) {
    private val prefs = context.getSharedPreferences("split", Context.MODE_PRIVATE)

    // Test builds could pair an app with Side Home; it now opens only from its Quick Settings tile.
    private val _pairs = MutableStateFlow(
        AppPair.decodeAll(prefs.getString(KEY, null)).filter { PairLauncher.SIDE_HOME !in listOf(it.first, it.second) },
    )
    val pairs: StateFlow<List<AppPair>> = _pairs.asStateFlow()

    fun add(pair: AppPair) = save(listOf(pair) + _pairs.value.filter { it != pair && it != pair.swapped() })

    fun remove(pair: AppPair) = save(_pairs.value - pair)

    fun swap(pair: AppPair) = save(_pairs.value.map { if (it == pair) pair.swapped() else it })

    private fun save(list: List<AppPair>) {
        _pairs.value = list
        prefs.edit { putString(KEY, AppPair.encodeAll(list)) }
        runCatching { PairLauncher.publishShortcuts(context, list) }
    }

    private companion object {
        const val KEY = "pairs"
    }
}

/** Opening pairs, and their icons and shortcuts. */
object PairLauncher {
    const val ACTION_OPEN = "app.foldate.OPEN_PAIR"
    const val EXTRA_FIRST = "first"
    const val EXTRA_SECOND = "second"
    const val EXTRA_FIRST_INTENT = "first_intent"
    const val EXTRA_SECOND_INTENT = "second_intent"
    private const val MAX_DYNAMIC = 4

    /** Stands for Side Home where an app's package name would go. Never a real package name. */
    const val SIDE_HOME = "app.foldate:side-home"

    /** Two Side Homes side by side: a home screen in each half. The Side Home tile opens it from the home screen. */
    val DUO = AppPair(SIDE_HOME, SIDE_HOME)

    fun intent(context: Context, pair: AppPair): Intent =
        Intent(ACTION_OPEN).setClass(context, PairActivity::class.java)
            .putExtra(EXTRA_FIRST, pair.first)
            .putExtra(EXTRA_SECOND, pair.second)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)

    fun open(context: Context, pair: AppPair) = context.startActivity(intent(context, pair))

    /**
     * Opens two things side by side, each either an app ([firstPkg]/[secondPkg]) or a ready intent of Foldate's own
     * ([firstIntent]/[secondIntent], e.g. Side Home). The first goes left (or top).
     */
    fun openSides(
        context: Context,
        firstPkg: String? = null,
        firstIntent: Intent? = null,
        secondPkg: String? = null,
        secondIntent: Intent? = null,
    ) {
        val i = Intent(ACTION_OPEN).setClass(context, PairActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            .putExtra(EXTRA_FIRST, firstPkg)
            .putExtra(EXTRA_SECOND, secondPkg)
            .putExtra(EXTRA_FIRST_INTENT, firstIntent)
            .putExtra(EXTRA_SECOND_INTENT, secondIntent)
        context.startActivity(i)
    }

    fun label(context: Context, pkg: String): String = if (pkg == SIDE_HOME) "Side Home" else runCatching {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)

    fun installed(context: Context, pkg: String): Boolean = context.packageManager.getLaunchIntentForPackage(pkg) != null

    /** Adds the pair to the home screen. Returns false if the launcher doesn't take pinned icons. */
    fun pin(context: Context, pair: AppPair): Boolean {
        val sm = context.getSystemService(ShortcutManager::class.java) ?: return false
        if (!sm.isRequestPinShortcutSupported) return false
        return sm.requestPinShortcut(shortcut(context, pair), null)
    }

    /** The first few pairs as shortcuts on Foldate's icon (long-press it), kept in step with the list. */
    fun publishShortcuts(context: Context, pairs: List<AppPair>) {
        val sm = context.getSystemService(ShortcutManager::class.java) ?: return
        val usable = pairs.filter { installed(context, it.first) && installed(context, it.second) }
        sm.dynamicShortcuts = usable.take(MAX_DYNAMIC).mapIndexed { i, p -> shortcut(context, p, rank = i) }
        // Pinned icons of pairs that are gone stop working, with a plain message.
        val keep = usable.map { it.id }.toSet()
        val pinned = sm.pinnedShortcuts.map { it.id }.filter { it.startsWith("pair:") && it !in keep }
        val sideHome = pinned.filter { SIDE_HOME in it }
        if (sideHome.isNotEmpty()) sm.disableShortcuts(sideHome, "Side Home now opens from its Quick Settings tile")
        val gone = pinned - sideHome.toSet()
        if (gone.isNotEmpty()) sm.disableShortcuts(gone, "This pair was removed in Foldate")
        sm.enableShortcuts(sm.pinnedShortcuts.map { it.id }.filter { it in keep })
    }

    private fun shortcut(context: Context, pair: AppPair, rank: Int = 0): ShortcutInfo {
        val a = label(context, pair.first)
        val b = label(context, pair.second)
        return ShortcutInfo.Builder(context, pair.id)
            .setShortLabel("$a + $b".take(SHORT_LABEL_MAX))
            .setLongLabel("$a and $b side by side")
            .setIcon(Icon.createWithAdaptiveBitmap(pairIcon(context, pair)))
            .setIntent(intent(context, pair))
            .setRank(rank)
            .build()
    }

    /** An adaptive icon with both apps' icons side by side and a thin divider, like a split screen. */
    fun pairIcon(context: Context, pair: AppPair): Bitmap {
        val px = (ADAPTIVE_DP * context.resources.displayMetrics.density).toInt()
        val bmp = createBitmap(px, px)
        val c = Canvas(bmp)
        c.drawColor(Color.WHITE)
        // Adaptive icons show the middle 72 of 108 dp; keep both icons inside that.
        val safe = px * 72f / 108f
        val inset = (px - safe) / 2f
        val gap = safe * 0.06f
        val size = (safe - gap) / 2f
        val top = (px - size) / 2f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        listOf(pair.first, pair.second).forEachIndexed { i, pkg ->
            val icon = runCatching { context.packageManager.getApplicationIcon(pkg).toBitmap(size.toInt(), size.toInt()) }.getOrNull()
                ?: return@forEachIndexed
            val left = inset + i * (size + gap)
            c.drawBitmap(icon, null, RectF(left, top, left + size, top + size), paint)
        }
        paint.color = 0x33000000
        val mid = px / 2f
        c.drawRoundRect(mid - gap * 0.15f, top, mid + gap * 0.15f, top + size, gap, gap, paint)
        return bmp
    }

    private const val ADAPTIVE_DP = 108f
    private const val SHORT_LABEL_MAX = 25
}
