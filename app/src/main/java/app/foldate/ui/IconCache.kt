// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.ui

import android.content.Context
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** App icons as bitmaps, per package and size, capped by memory rather than count. */
class IconCache(private val context: Context) {
    private val cache = object : LruCache<String, ImageBitmap>(MAX_BYTES) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }

    suspend fun load(pkg: String, sizePx: Int): ImageBitmap? {
        val key = "$pkg@$sizePx"
        cache.get(key)?.let { return it }
        val bitmap = withContext(Dispatchers.IO) {
            runCatching {
                context.packageManager.getApplicationIcon(pkg).toBitmap(sizePx, sizePx).asImageBitmap()
            }.getOrNull()
        }
        if (bitmap != null) cache.put(key, bitmap)
        return bitmap
    }

    /** [pkg] was updated or removed: its icon may be another one now. */
    fun forget(pkg: String) {
        cache.snapshot().keys.filter { it.substringBeforeLast('@') == pkg }.forEach { cache.remove(it) }
    }

    private companion object {
        const val MAX_BYTES = 24 * 1024 * 1024
    }
}
