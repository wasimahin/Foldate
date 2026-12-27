// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.util.Log
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Pictures the user chose for one of Foldate's screens. Android's photo picker hands over just those, with no
 * permission. Foldate keeps its own copy, because access to the original can end at any time: a still picture is made
 * smaller, which also drops where and when it was taken, and an animated one is kept as it is. The copies are private
 * to Foldate, aren't backed up, and are deleted when the picture is removed.
 */
class PictureBox(context: Context, name: String) {
    private val resolver = context.applicationContext.contentResolver
    private val dir = File(context.applicationContext.filesDir, "pictures/$name")

    fun file(name: String) = File(dir, name)

    /** The ones of [names] that are really there: after a restore from a backup, none are. */
    fun present(names: List<String>): List<String> = names.filter { file(it).isFile }

    /** Copies [uris] in, and returns the new names in the same order. A picture that can't be read is left out. */
    suspend fun add(uris: List<Uri>): List<String> = withContext(Dispatchers.IO) {
        dir.mkdirs()
        val stamp = System.currentTimeMillis()
        uris.mapIndexedNotNull { i, uri ->
            val target = file("$stamp-$i")
            runCatching { copy(uri, target) }
                .onFailure {
                    Log.w(TAG, "picture: ${it.javaClass.simpleName}")
                    target.delete()
                }
                .getOrNull()?.let { target.name }
        }
    }

    private fun copy(uri: Uri, target: File) {
        var moving = false
        val picture = ImageDecoder.decodeDrawable(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
            moving = info.isAnimated
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val long = max(info.size.width, info.size.height)
            if (long > MAX_SIDE) {
                val s = MAX_SIDE.toFloat() / long
                decoder.setTargetSize(max(1, (info.size.width * s).toInt()), max(1, (info.size.height * s).toInt()))
            }
        }
        if (moving) {
            resolver.openInputStream(uri)!!.use { from ->
                target.outputStream().use { to ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val n = from.read(buffer)
                        if (n < 0) break
                        total += n
                        require(total <= MAX_ANIMATED_BYTES) { "too big" }
                        to.write(buffer, 0, n)
                    }
                }
            }
        } else {
            val bitmap = (picture as android.graphics.drawable.BitmapDrawable).bitmap
            target.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.WEBP_LOSSY, 90, it)) }
        }
    }

    fun remove(name: String) {
        file(name).delete()
    }

    /** Deletes every copy that isn't in [names] and was made more than [olderThanMs] ago. */
    fun keepOnly(names: Collection<String>, olderThanMs: Long = 0) {
        val before = System.currentTimeMillis() - olderThanMs
        dir.listFiles().orEmpty().filter { it.name !in names && it.lastModified() <= before }.forEach { it.delete() }
    }

    /**
     * Reads one to be shown at about [w] by [h], filling that or fitting in it. Animated pictures come back as an
     * [AnimatedImageDrawable], not yet started. Slow, so not for the main thread. Null if it can't be read.
     */
    fun load(name: String, w: Int, h: Int, fill: Boolean = true): Drawable? = runCatching {
        ImageDecoder.decodeDrawable(ImageDecoder.createSource(file(name))) { decoder, info, _ ->
            val sx = w.toFloat() / info.size.width
            val sy = h.toFloat() / info.size.height
            val s = min(1f, if (fill) max(sx, sy) else min(sx, sy))
            if (s < 1f) decoder.setTargetSize(max(1, (info.size.width * s).toInt()), max(1, (info.size.height * s).toInt()))
        }
    }.getOrNull()

    private companion object {
        const val TAG = "FoldatePictures"

        /** Enough for the inner screen's long side. */
        const val MAX_SIDE = 2_600
        const val MAX_ANIMATED_BYTES = 40L * 1024 * 1024
    }
}
