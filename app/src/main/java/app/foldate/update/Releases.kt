// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.update

import java.time.Instant
import org.json.JSONArray
import org.json.JSONObject

/** One GitHub release with an installable APK. */
data class Release(
    val version: String,
    val tag: String,
    val title: String,
    val notes: String,
    val prerelease: Boolean,
    val pageUrl: String,
    val apkName: String,
    val apkUrl: String,
    val apkSize: Long,
    /**
     * Hex SHA-256 from the asset's `digest` field (GitHub adds it to every uploaded asset). Without one, Foldate won't
     * download the update.
     */
    val sha256: String?,
    /** When it came out, or 0 if GitHub didn't say. */
    val publishedAt: Long = 0,
)

/** Pure parts of the updater, unit-tested: version order and picking the release to offer. */
object Releases {
    /** Compares "0.4.0", "v0.4.1", "0.5.0-beta.2". A release beats its own pre-releases; build metadata is ignored. */
    fun compare(a: String, b: String): Int {
        val (coreA, preA) = split(a)
        val (coreB, preB) = split(b)
        for (i in 0 until maxOf(coreA.size, coreB.size)) {
            val c = coreA.getOrElse(i) { 0 }.compareTo(coreB.getOrElse(i) { 0 })
            if (c != 0) return c
        }
        if (preA.isEmpty() && preB.isEmpty()) return 0
        if (preA.isEmpty()) return 1
        if (preB.isEmpty()) return -1
        for (i in 0 until maxOf(preA.size, preB.size)) {
            val x = preA.getOrNull(i) ?: return -1
            val y = preB.getOrNull(i) ?: return 1
            val nx = x.toIntOrNull()
            val ny = y.toIntOrNull()
            val c = when {
                nx != null && ny != null -> nx.compareTo(ny)
                nx != null -> -1
                ny != null -> 1
                else -> x.compareTo(y)
            }
            if (c != 0) return c
        }
        return 0
    }

    private fun split(v: String): Pair<List<Int>, List<String>> {
        val clean = v.trim().removePrefix("v").removePrefix("V").substringBefore('+')
        val core = clean.substringBefore('-')
        val pre = if ('-' in clean) clean.substringAfter('-').split('.').filter { it.isNotEmpty() } else emptyList()
        return core.split('.').map { it.toIntOrNull() ?: 0 } to pre
    }

    /** The updater only talks to GitHub, over HTTPS. */
    fun trusted(url: String): Boolean {
        val host = runCatching { java.net.URI(url) }.getOrNull()?.takeIf { it.scheme == "https" }?.host ?: return false
        return host == "github.com" || host == "api.github.com" || host.endsWith(".githubusercontent.com")
    }

    /** Parses GitHub's `/releases` list and returns the newest release newer than [installed], or null. */
    fun pickUpdate(json: String, installed: String, includeBeta: Boolean): Release? =
        parse(json)
            .filter { includeBeta || !it.prerelease }
            .filter { compare(it.version, installed) > 0 }
            .maxWithOrNull { x, y -> compare(x.version, y.version) }

    fun parse(json: String): List<Release> {
        val list = JSONArray(json)
        val out = ArrayList<Release>()
        for (i in 0 until list.length()) {
            val r = list.getJSONObject(i)
            if (r.optBoolean("draft")) continue
            val tag = r.optString("tag_name")
            val assets = r.optJSONArray("assets") ?: continue
            var apk: JSONObject? = null
            for (j in 0 until assets.length()) {
                val a = assets.getJSONObject(j)
                val name = a.optString("name")
                if (name.endsWith(".apk") && !name.contains("bridge", ignoreCase = true)) {
                    apk = a
                    break
                }
            }
            if (apk == null || tag.isEmpty()) continue
            val digest = apk.optString("digest").takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:")
            out += Release(
                version = tag.removePrefix("v"),
                tag = tag,
                title = r.optString("name").ifEmpty { tag },
                notes = r.optString("body"),
                prerelease = r.optBoolean("prerelease"),
                pageUrl = r.optString("html_url"),
                apkName = apk.optString("name"),
                apkUrl = apk.optString("browser_download_url"),
                apkSize = apk.optLong("size"),
                sha256 = digest?.lowercase(),
                publishedAt = runCatching { Instant.parse(r.optString("published_at")).toEpochMilli() }.getOrDefault(0),
            )
        }
        return out
    }

    /** [r] as text, to keep between checks, and back again (null if it can't be read). */
    fun save(r: Release): String = JSONObject()
        .put("version", r.version).put("tag", r.tag).put("title", r.title).put("notes", r.notes)
        .put("prerelease", r.prerelease).put("page", r.pageUrl).put("name", r.apkName).put("url", r.apkUrl)
        .put("size", r.apkSize).put("sha256", r.sha256.orEmpty()).put("published", r.publishedAt)
        .toString()

    fun restore(text: String?): Release? = runCatching {
        val o = JSONObject(text!!)
        Release(
            version = o.getString("version"),
            tag = o.getString("tag"),
            title = o.getString("title"),
            notes = o.getString("notes"),
            prerelease = o.getBoolean("prerelease"),
            pageUrl = o.getString("page"),
            apkName = o.getString("name"),
            apkUrl = o.getString("url"),
            apkSize = o.getLong("size"),
            sha256 = o.getString("sha256").ifEmpty { null },
            publishedAt = o.getLong("published"),
        )
    }.getOrNull()
}
