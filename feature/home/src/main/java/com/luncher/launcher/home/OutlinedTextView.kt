package com.luncher.launcher.home

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Shader
import android.text.TextUtils
import android.util.AttributeSet
import android.view.Gravity
import android.widget.TextView
import com.luncher.launcher.ui.WallpaperOutline

/**
 * A text the home screen shows on the wallpaper, with [WallpaperOutline]'s edge around it. Its padding
 * is the layout's plus the outline's room on every side.
 *
 * Static text's layout supplies the outline; a marquee goes through `TextView` for both passes so
 * its outline shares the text's scrolling, clipping and repeated copy.
 */
internal class OutlinedTextView(context: Context, attrs: AttributeSet?) : TextView(context, attrs) {

    private val outline = WallpaperOutline(context)
    private val outlineInk = LinearGradient(0f, 0f, 1f, 0f, outline.color, outline.color, Shader.TileMode.CLAMP)
    private var changingTitleMode = false

    init {
        val room = outline.room
        setPadding(paddingLeft + room, paddingTop + room, paddingRight + room, paddingBottom + room)
    }

    /** A content title keeps its one-line slot while its overflow changes between scroll and dots. */
    fun marquee(active: Boolean) {
        val mode = if (active) TextUtils.TruncateAt.MARQUEE else TextUtils.TruncateAt.END
        if (ellipsize == mode && isSelected == active) return
        val local = isLaidOut && !isLayoutRequested && maxLines == 1 && layout != null && width > 0 && height > 0
        changingTitleMode = local
        try {
            // TextView stops the old marquee on deselection only while MARQUEE is still set.
            if (!active) isSelected = false
            ellipsize = mode
            if (active) isSelected = true
            if (local) {
                // setEllipsize clears the text layout even though the slot has not changed.
                // Rebuild it here: laying out the ancestors would cancel the body's smooth scroll.
                forceLayout()
                measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
                layout(left, top, right, bottom)
            }
        } finally {
            changingTitleMode = false
        }
    }

    override fun requestLayout() {
        if (!changingTitleMode) super.requestLayout()
    }

    override fun onDraw(canvas: Canvas) {
        val layout = layout
        if (ellipsize == TextUtils.TruncateAt.MARQUEE) {
            // TextView owns the marquee's offset, clipping and repeated copy. Draw its outline
            // through the same path; a direct layout.draw would leave a stationary outline.
            // TextView resets the color. Use a solid shader, not a color filter: Layout copies
            // the paint for each marquee copy on Android 16, and Paint.set leaves its native
            // filter cache out of sync. The repeated copy then gets a white, bold-looking stroke.
            val shader = paint.shader
            paint.shader = outlineInk
            try {
                outline.under(paint) { super.onDraw(canvas) }
            } finally {
                paint.shader = shader
            }
        } else if (layout != null) {
            canvas.save()
            canvas.translate(compoundPaddingLeft.toFloat(), extendedPaddingTop.toFloat() + verticalOffset())
            outline.under(paint) { layout.draw(canvas) }
            canvas.restore()
        }
        super.onDraw(canvas)
    }

    /** Where `TextView` puts the text in a view taller than it: by the gravity, as `TextView` does. */
    private fun verticalOffset(): Int {
        val room = height - extendedPaddingTop - extendedPaddingBottom - layout.height
        return when (gravity and Gravity.VERTICAL_GRAVITY_MASK) {
            Gravity.BOTTOM -> room
            Gravity.CENTER_VERTICAL -> room / 2
            else -> 0
        }.coerceAtLeast(0)
    }
}
