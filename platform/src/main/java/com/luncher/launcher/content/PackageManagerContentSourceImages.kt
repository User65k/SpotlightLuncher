package com.luncher.launcher.content

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.os.Looper
import com.luncher.domain.content.ContentSourceImages

/** Application branding only: no home-tile customizations, I/O on main, cache or worker of its own. */
class PackageManagerContentSourceImages(context: Context) : ContentSourceImages<Bitmap> {
    private val packageManager = context.applicationContext.packageManager

    override fun load(packageName: String, size: Int, stopped: () -> Boolean): Bitmap? {
        if (Looper.myLooper() == Looper.getMainLooper() || stopped() ||
            !validContentPackage(packageName) || size !in 1..MAX_SIZE) return null
        val logo = image(size, stopped) { packageManager.getApplicationLogo(packageName) }
        if (logo != null || stopped()) return logo
        return image(size, stopped) { packageManager.getApplicationIcon(packageName) }
    }

    private fun image(size: Int, stopped: () -> Boolean, load: () -> Drawable?): Bitmap? = try {
        val drawable = load()
        if (drawable == null || stopped()) null else draw(drawable, size, stopped)
    } catch (_: PackageManager.NameNotFoundException) {
        null
    } catch (_: RuntimeException) {
        null
    } catch (_: OutOfMemoryError) {
        null
    }

    private fun draw(source: Drawable, size: Int, stopped: () -> Boolean): Bitmap? {
        val drawable = source.constantState?.newDrawable()?.mutate() ?: source
        val oldBounds = Rect(drawable.bounds)
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        var keep = false
        try {
            val width = drawable.intrinsicWidth.takeIf { it > 0 } ?: size
            val height = drawable.intrinsicHeight.takeIf { it > 0 } ?: size
            val scale = minOf(size.toDouble() / width, size.toDouble() / height)
            val shownWidth = (width * scale).toInt().coerceIn(1, size)
            val shownHeight = (height * scale).toInt().coerceIn(1, size)
            val left = (size - shownWidth) / 2
            val top = (size - shownHeight) / 2
            drawable.setBounds(left, top, left + shownWidth, top + shownHeight)
            drawable.draw(Canvas(bitmap))
            if (stopped()) return null
            keep = true
            return bitmap
        } finally {
            drawable.bounds = oldBounds
            // PackageManager's Drawable may share its pixels with Android's resource cache.
            // Only our output belongs to this adapter and can be recycled on failure or stop.
            if (!keep) bitmap.recycle()
        }
    }

    private companion object {
        const val MAX_SIZE = 512
    }
}
