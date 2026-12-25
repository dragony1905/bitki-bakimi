package com.dragony.bitkibakimi.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.util.Base64
import android.util.LruCache
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Recipe photos, kept only on the phone in filesDir/bitki_photos as JPEG (longest side 1600 px).
 * A new file name is used for every new photo, so cached thumbnails never show an old picture.
 */
object BitkiPhotos {

    private const val DIR = "bitki_photos"
    private const val MAX_SIDE = 1600
    private const val QUALITY = 85

    private val cache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    fun dir(ctx: Context): File = File(ctx.filesDir, DIR).apply { mkdirs() }

    fun file(ctx: Context, name: String): File = File(dir(ctx), name)

    fun exists(ctx: Context, name: String): Boolean = name.isNotBlank() && file(ctx, name).isFile

    /**
     * Copies the picked image (Photo Picker uri) into the app, scaled down. Returns the new file
     * name, or null when the image could not be read. Call off the main thread.
     */
    fun importFromUri(ctx: Context, uri: Uri, recipeId: String): String? {
        return try {
            val bmp = decodeScaled(ctx, uri) ?: return null
            val name = newName(recipeId)
            file(ctx, name).outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, QUALITY, it) }
            bmp.recycle()
            name
        } catch (e: Exception) {
            null
        } catch (e: OutOfMemoryError) {
            null
        }
    }

    private fun decodeScaled(ctx: Context, uri: Uri): Bitmap? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            // ImageDecoder also turns the picture the right way up (EXIF orientation).
            val src = ImageDecoder.createSource(ctx.contentResolver, uri)
            return ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
                val w = info.size.width
                val h = info.size.height
                val longest = maxOf(w, h)
                if (longest > MAX_SIDE) {
                    val s = MAX_SIDE.toFloat() / longest
                    decoder.setTargetSize((w * s).toInt().coerceAtLeast(1), (h * s).toInt().coerceAtLeast(1))
                }
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        val longest = maxOf(bounds.outWidth, bounds.outHeight)
        if (longest <= 0) return null
        var sample = 1
        while (longest / (sample * 2) >= MAX_SIDE) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val raw = ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return null
        val l = maxOf(raw.width, raw.height)
        if (l <= MAX_SIDE) return raw
        val s = MAX_SIDE.toFloat() / l
        val scaled = Bitmap.createScaledBitmap(raw, (raw.width * s).toInt(), (raw.height * s).toInt(), true)
        if (scaled != raw) raw.recycle()
        return scaled
    }

    /**
     * The photo decoded to roughly [maxPx] on its longest side (cached). Null when there is
     * no photo. Safe to call on the main thread for list thumbnails; prefer a thread for big sizes.
     */
    fun load(ctx: Context, name: String, maxPx: Int): Bitmap? {
        if (!exists(ctx, name)) return null
        val key = "$name@$maxPx"
        cache.get(key)?.let { return it }
        return try {
            val f = file(ctx, name)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(f.path, bounds)
            var sample = 1
            val longest = maxOf(bounds.outWidth, bounds.outHeight)
            while (longest / (sample * 2) >= maxPx) sample *= 2
            val bmp = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample })
            if (bmp != null) cache.put(key, bmp)
            bmp
        } catch (e: Exception) {
            null
        } catch (e: OutOfMemoryError) {
            null
        }
    }

    fun delete(ctx: Context, name: String) {
        if (name.isBlank()) return
        file(ctx, name).delete()
        cache.evictAll()
    }

    /** Removes photo files that no recipe uses any more. */
    fun cleanUnused(ctx: Context, used: Set<String>) {
        dir(ctx).listFiles()?.forEach { if (it.name !in used) it.delete() }
    }

    fun deleteAll(ctx: Context) {
        dir(ctx).listFiles()?.forEach { it.delete() }
        cache.evictAll()
    }

    fun toBase64(ctx: Context, name: String): String? =
        if (!exists(ctx, name)) null
        else try { Base64.encodeToString(file(ctx, name).readBytes(), Base64.NO_WRAP) } catch (e: Exception) { null }

    /** Writes a photo from a backup; returns the new file name or null. */
    fun fromBase64(ctx: Context, data: String, recipeId: String): String? = try {
        val bytes = Base64.decode(data, Base64.DEFAULT)
        val name = newName(recipeId)
        file(ctx, name).writeBytes(bytes)
        name
    } catch (e: Exception) {
        null
    }

    /** JPEG bytes of a bitmap (for sharing). */
    fun jpeg(bmp: Bitmap): ByteArray = ByteArrayOutputStream().also {
        bmp.compress(Bitmap.CompressFormat.JPEG, QUALITY, it)
    }.toByteArray()

    private fun newName(recipeId: String): String =
        recipeId.filter { it.isLetterOrDigit() || it == '_' }.take(40) + "_" + System.currentTimeMillis() + ".jpg"
}
