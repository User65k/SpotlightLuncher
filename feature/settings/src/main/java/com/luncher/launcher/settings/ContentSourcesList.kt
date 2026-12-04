package com.luncher.launcher.settings

import android.content.Context
import android.util.AttributeSet
import com.luncher.launcher.ui.LookAheadListView

internal class ContentSourcesList @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    LookAheadListView(context, attrs) {

    /**
     * After a reorder, settle the held row now, as LookAheadListView does after an arrow.
     * Otherwise Left then OK before the next layout can act on its neighbor's old position.
     */
    fun selectMoved(position: Int) {
        setSelection(position)
        if (isLaidOut) layoutChildren()
    }
}
