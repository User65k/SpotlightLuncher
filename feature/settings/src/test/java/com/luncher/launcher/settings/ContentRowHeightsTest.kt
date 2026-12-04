package com.luncher.launcher.settings

import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import com.luncher.launcher.testing.TV_1080P
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33, Config.TARGET_SDK], qualifiers = "en-rUS-$TV_1080P")
class ContentRowHeightsTest {

    @Test
    fun `standalone publisher scripts fit the shared height even when the probe was recycled`() {
        val context = ContextThemeWrapper(RuntimeEnvironment.getApplication(), R.style.Theme_Luncher_Settings_Panel)
        val row = LayoutInflater.from(context).inflate(R.layout.settings_content_row, FrameLayout(context), false)
        val labels = listOf("Picks", "电影", "أفلام")
        val details = listOf("电影", "أفلام", "Movies")
        val width = View.MeasureSpec.makeMeasureSpec(
            context.resources.getDimensionPixelSize(R.dimen.settings_sheet_width), View.MeasureSpec.EXACTLY,
        )
        val unbounded = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        val rowHeights = mutableSetOf<Int>()
        // The second pass starts with the fixed child heights assigned by the first one.
        repeat(2) {
            ContentRowHeights(row, labels, 0, details).apply(row)
            for (index in details.indices) {
                row.findViewById<TextView>(R.id.settings_content_label).text = labels[index]
                val detail = row.findViewById<TextView>(R.id.settings_content_detail)
                detail.text = details[index]
                row.findViewById<TextView>(R.id.settings_content_value).setText(R.string.settings_appearance_on)
                row.forceLayout()
                row.measure(width, unbounded)
                row.layout(0, 0, row.measuredWidth, row.measuredHeight)
                val room = detail.height - detail.totalPaddingTop - detail.totalPaddingBottom
                assertTrue("${detail.text}: layout ${detail.layout.height} px in $room px", detail.layout.height <= room)
                rowHeights += row.height
            }
        }
        assertEquals("all publisher scripts share one row height", 1, rowHeights.size)
    }
}
