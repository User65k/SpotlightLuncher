package com.luncher.launcher.home

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.widget.Scroller

/** Drawing and slide for the focused line; no extra focus target or layout on a focus move. */
internal class FavoriteAppsIndicator(context: Context) {
    private val density = context.resources.displayMetrics.density
    private val width = 22f * density
    private val retracted = (12f * density).toInt()
    private val radius = 11f * density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xB3181A20.toInt() }
    private val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x55FFFFFF
        style = Paint.Style.STROKE
        strokeWidth = density
    }
    private val shape = Path()
    private val edge = Path()
    private val icon = checkNotNull(context.getDrawable(R.drawable.home_apps))
    private val slide = Scroller(context)
    private var height = 0
    private var offset = -retracted
    private var target = -retracted

    fun size(height: Int) {
        if (this.height == height) return
        this.height = height
        val inset = border.strokeWidth / 2f
        val right = width - inset
        val bottom = height - inset
        val corner = radius.coerceAtMost(bottom / 2f)
        // Only the outside contour is stroked: no seam against the physical screen edge.
        edge.rewind()
        edge.moveTo(0f, inset)
        edge.lineTo(right - corner, inset)
        edge.quadTo(right, inset, right, inset + corner)
        edge.lineTo(right, bottom - corner)
        edge.quadTo(right, bottom, right - corner, bottom)
        edge.lineTo(0f, bottom)
        shape.set(edge)
        shape.close()
        val left = ((width - icon.intrinsicWidth) / 2f).toInt()
        val top = (height - icon.intrinsicHeight) / 2
        icon.setBounds(left, top, left + icon.intrinsicWidth, top + icon.intrinsicHeight)
    }

    fun focus(expanded: Boolean, animate: Boolean) {

        val next = if (expanded) 0 else -retracted
        if (!animate) {
            slide.forceFinished(true)
            offset = next
        } else if (target != next) {
            slide.startScroll(offset, 0, next - offset, 0, 160)
        }
        target = next
    }

    fun computeScroll(): Boolean {
        if (!slide.computeScrollOffset()) return false
        offset = slide.currX

        return true
    }

    fun draw(canvas: Canvas, left: Int, top: Int) {
        val saved = canvas.save()
        canvas.translate((left + offset).toFloat(), top.toFloat())
        // Composite the overlapping fill, border and icon together at 80% opacity.
        canvas.saveLayerAlpha(0f, 0f, width, height.toFloat(), 204)
        canvas.drawPath(shape, fill)
        canvas.drawPath(edge, border)
        icon.draw(canvas)
        canvas.restoreToCount(saved)
    }
}
