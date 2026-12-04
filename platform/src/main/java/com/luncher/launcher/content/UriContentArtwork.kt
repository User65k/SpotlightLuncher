package com.luncher.launcher.content

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorSpace
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.os.Build
import android.os.Looper
import android.util.LruCache
import com.luncher.domain.content.ContentArtwork
import com.luncher.launcher.outside.OutsideCalls
import com.luncher.launcher.outside.Stop
import com.luncher.launcher.pictures.isWhole
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/** One image per consumer job, with bounded memory and encoded-source disk caches; no prefetch or URL logging. */
class UriContentArtwork internal constructor(
    context: Context,
    private val outsideCalls: OutsideCalls,
    private val connect: (URL) -> HttpURLConnection,
    private val timeoutMs: Long,
) : ContentArtwork<Bitmap> {

    constructor(context: Context, outsideCalls: OutsideCalls) : this(
        context, outsideCalls, { it.openConnection() as HttpURLConnection }, 10_000,
    )

    private val appContext = context.applicationContext
    private val resolver = appContext.contentResolver
    // Resolve cacheDir only inside a job or its outside call, not during construction on main.
    private val disk = ContentArtworkDiskCache(directory = { File(appContext.cacheDir, "content-artwork") })
    private data class Key(val uri: String, val width: Int, val height: Int)
    private data class Decoded(val bitmap: Bitmap, val bytes: ByteArray, val fromDisk: Boolean)
    private var retainedUris: Set<String>? = null
    private val cache = object : LruCache<Key, Bitmap>(8 * 1024 * 1024) {
        override fun sizeOf(key: Key, value: Bitmap): Int = value.allocationByteCount
        // A view may still draw an evicted image, so eviction must not recycle it.
    }

    override fun load(uri: String, width: Int, height: Int, stopped: () -> Boolean): Bitmap? {
        if (stopped() || uri.length > MAX_URI || width !in 1..MAX_SIDE || height !in 1..MAX_SIDE || width.toLong() * height > MAX_PIXELS) return null
        val key = Key(uri, width, height)
        synchronized(cache) {
            cache.get(key)?.let { if (!it.isRecycled) return it else cache.remove(key) }
        }
        // A consumer may show a cached image at once, but a miss is always slow work in Jobs.
        if (Looper.myLooper() == Looper.getMainLooper()) return null
        val source = Uri.parse(uri)
        if (source.scheme !in setOf("content", "android.resource", "http", "https") || source.authority.isNullOrBlank()) return null
        val stop = Stop()
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        val ended = { stop.isStopped || stopped() || System.nanoTime() >= deadline }
        return try {
            // Includes opens, reads, DNS, redirects AND decode. No blocking operation on an
            // untrusted source can monopolize the single Jobs thread, even if it ignores stop.
            val loaded = outsideCalls.call(stop, timeoutMs, close = { it?.bitmap?.recycle() }, stopped = stopped) {
                val cached = disk.read(uri, ended)
                if (cached != null) {
                    val bitmap = try {
                        decode(cached, width, height, ended)
                    } catch (_: IOException) {
                        null
                    } catch (_: RuntimeException) {
                        null
                    }
                    if (bitmap != null) return@call Decoded(bitmap, cached, fromDisk = true)
                }
                checkRunning(ended)
                val bytes = when (source.scheme) {
                    "http", "https" -> remote(URL(uri), ended)
                    else -> resolver.openInputStream(source)?.use { readBytes(it, ended) }
                }
                bytes?.let { encoded -> decode(encoded, width, height, ended)?.let { Decoded(it, encoded, fromDisk = false) } }
            } ?: return null
            // The outside worker only reads. Once Jobs has stopped waiting, that worker cannot
            // write a source after a later catalog's retain has removed it.
            if (!ended()) disk.keep(uri, if (loaded.fromDisk) null else loaded.bytes, ended)
            if (ended()) {
                loaded.bitmap.recycle()
                null
            } else {
                synchronized(cache) {
                    if (retainedUris?.contains(uri) != false) cache.put(key, loaded.bitmap)
                }
                loaded.bitmap
            }
        } catch (_: IOException) {
            null
        } catch (_: RuntimeException) {
            null
        } catch (_: OutOfMemoryError) {
            cache.evictAll()
            null
        } finally {
            stop.stop()
        }
    }

    override fun retain(uris: Set<String>, stopped: () -> Boolean) {
        if (Looper.myLooper() == Looper.getMainLooper() || stopped()) return
        val retained = uris.toSet()
        synchronized(cache) {
            if (stopped()) return
            retainedUris = retained
            for (key in cache.snapshot().keys) {
                if (stopped()) return
                if (key.uri !in retained) cache.remove(key)
            }
        }
        disk.retain(retained, stopped)
    }

    private fun remote(initial: URL, ended: () -> Boolean): ByteArray? {
        var url = initial
        repeat(MAX_REDIRECTS + 1) { redirects ->
            checkRunning(ended)
            if (url.protocol !in setOf("http", "https") || url.host.isBlank() || url.userInfo != null) return null
            val connection = connect(url)
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 2_500
                connection.readTimeout = 2_500
                connection.useCaches = false
                connection.setRequestProperty("Accept", "image/*")
                // No ambient authenticator or cookie header is deliberately added by this adapter.
                val status = connection.responseCode
                if (status in REDIRECTS) {
                    if (redirects == MAX_REDIRECTS) return null
                    val location = connection.getHeaderField("Location")?.takeIf { it.length <= MAX_URI } ?: return null
                    val next = URL(url, location)
                    if (url.protocol == "https" && next.protocol != "https") return null
                    url = next
                } else {
                    if (status != HttpURLConnection.HTTP_OK) return null
                    val length = connection.getHeaderField("Content-Length")?.toLongOrNull()
                    if (length != null && (length < 0 || length > MAX_BYTES)) return null
                    return connection.inputStream.use { readBytes(it, ended) }
                }
            } finally {
                connection.disconnect()
            }
        }
        return null
    }

    private fun readBytes(input: InputStream, ended: () -> Boolean): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8_192)
        while (true) {
            checkRunning(ended)
            val count = input.read(buffer)
            if (count < 0) break
            if (count == 0) continue
            if (output.size().toLong() + count > MAX_BYTES) throw IOException("Artwork too large")
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    private fun decode(bytes: ByteArray, width: Int, height: Int, ended: () -> Boolean): Bitmap? {
        fun input() = StoppableInput(ByteArrayInputStream(bytes), ended)
        // Reuse the library's structural checks without writing a temporary file. In particular,
        // malformed PNGs can trap old Android decoders without ever reading from the stream again.
        if (!input().use(::isWhole)) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        input().use { BitmapFactory.decodeStream(it, null, bounds) }
        val w = bounds.outWidth
        val h = bounds.outHeight
        if (w <= 0 || h <= 0 || w > MAX_SOURCE_SIDE || h > MAX_SOURCE_SIDE || w.toLong() * h > MAX_SOURCE_PIXELS) return null
        var sample = 1
        fun sampled(side: Int) = (side.toLong() + sample - 1) / sample
        while (sampled(w) > width * 2L || sampled(h) > height * 2L || sampled(w) * sampled(h) > MAX_PIXELS) sample *= 2
        checkRunning(ended)
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
            if (Build.VERSION.SDK_INT >= 26) inPreferredColorSpace = ColorSpace.get(ColorSpace.Named.SRGB)
        }
        val decoded = input().use { BitmapFactory.decodeStream(it, null, options) } ?: return null
        try {
            checkRunning(ended)
            val scale = minOf(width.toDouble() / w, height.toDouble() / h)
            val shownWidth = (w * scale).roundToInt().coerceIn(1, width)
            val shownHeight = (h * scale).roundToInt().coerceIn(1, height)
            val bitmap = Bitmap.createBitmap(shownWidth, shownHeight, Bitmap.Config.ARGB_8888)
            try {
                Canvas(bitmap).drawBitmap(decoded, null, RectF(0f, 0f, shownWidth.toFloat(), shownHeight.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
                checkRunning(ended)
                return bitmap
            } catch (e: Exception) {
                bitmap.recycle()
                throw e
            }
        } finally {
            decoded.recycle()
        }
    }

    private class StoppableInput(input: InputStream, private val ended: () -> Boolean) : FilterInputStream(input) {
        override fun read(): Int { checkRunning(ended); return `in`.read() }
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int { checkRunning(ended); return `in`.read(buffer, offset, length) }
        override fun skip(count: Long): Long { checkRunning(ended); return `in`.skip(count) }
    }

    private companion object {
        const val MAX_URI = 8_192
        const val MAX_SIDE = 2_048
        const val MAX_PIXELS = 1_048_576L
        const val MAX_SOURCE_SIDE = 16_384
        const val MAX_SOURCE_PIXELS = 20_000_000L
        const val MAX_BYTES = ContentArtworkDiskCache.MAX_ENTRY_BYTES
        const val MAX_REDIRECTS = 3
        val REDIRECTS = setOf(301, 302, 303, 307, 308)

        fun checkRunning(ended: () -> Boolean) {
            if (ended()) throw IOException("Artwork read ended")
        }
    }
}
