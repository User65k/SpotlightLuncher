package com.luncher.launcher.settings

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.KeyEvent
import android.view.SoundEffectConstants
import com.luncher.domain.appearance.ColorRoles
import com.luncher.launcher.ui.LookAheadListView
import com.luncher.launcher.ui.Themed

internal class ContentSourcesList @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    LookAheadListView(context, attrs), Themed {

    var showSections = false
        set(value) {
            if (value == field) return
            field = value
            invalidate()
        }

    private val separator = Paint().apply { strokeWidth = resources.displayMetrics.density }
    private var unmeasuredSelection: Int? = null

    override fun setSelection(position: Int) {
        if (!isLaidOut) unmeasuredSelection = position
        super.setSelection(position)
    }

    // Before measurement the whole-row list doesn't know how much room to leave above its
    // selection. Place it again once it does, keeping the disabled access row in sight too.
    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val selected = unmeasuredSelection
        unmeasuredSelection = null
        if (selected != null) super.setSelection(selected)
        super.onLayout(changed, left, top, right, bottom)
    }

    override fun style(roles: ColorRoles) {
        separator.color = roles.outline
        invalidate()
    }

    // Draw in the existing gaps, not as differently sized adapter rows: the list fits whole rows.
    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        if (!showSections) return
        for (i in 0 until childCount) {
            val position = firstVisiblePosition + i
            if (position != 1 && position != 3) continue
            val y = getChildAt(i).top - dividerHeight / 2f
            canvas.drawLine(paddingLeft.toFloat(), y, (width - paddingRight).toFloat(), y, separator)
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val down = keyCode == KeyEvent.KEYCODE_DPAD_DOWN
        if ((down || keyCode == KeyEvent.KEYCODE_DPAD_UP) && event.hasNoModifiers() && !isInTouchMode) {
            val step = if (down) 1 else -1
            var target = selectedItemPosition + step
            val adjacent = target
            while (target in 0 until count && adapter?.isEnabled(target) != true) target += step
            if (target !in 0 until count) return true
            if (target != adjacent) {
                selectMoved(target)
                playSoundEffect(SoundEffectConstants.getContantForFocusDirection(if (down) FOCUS_DOWN else FOCUS_UP))
                return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    /**
     * After a reorder, settle the held row now, as LookAheadListView does after an arrow.
     * Otherwise Left then OK before the next layout can act on its neighbor's old position.
     */
    fun selectMoved(position: Int) {
        setSelection(position)
        if (isLaidOut) layoutChildren()
    }
}
