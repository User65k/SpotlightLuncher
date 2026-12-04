package com.luncher.launcher.settings

import android.view.View
import android.widget.TextView
import kotlin.math.ceil
import kotlin.math.sqrt
import com.luncher.launcher.ui.R as UiR

/**
 * One set of text heights for the content list, before LookAheadListView fits its first row.
 * minLines alone isn't uniform: a Chinese fallback font can be taller than the Latin font of
 * an app's name, and a blank second line uses only the primary font's metrics. Measure each
 * actual string as well as the scripts together, including states not currently shown: a
 * standalone fallback-font label can need more height than the combined sample on API 33.
 * Keep font padding and fallback line spacing, so the glyphs themselves aren't clipped.
 */
internal class ContentRowHeights(probe: View, labels: List<String>, gap: Int, details: List<String> = emptyList()) {

    private val label = height(probe, R.id.settings_content_label, labels, lines = 2)
    private val detail = height(probe, R.id.settings_content_detail, details + listOf(
        R.string.settings_content_unsupported,
        R.string.settings_content_permission,
        R.string.settings_content_denied,
        R.string.settings_content_available,
        R.string.settings_content_unavailable,
        R.string.settings_content_show,
        R.string.settings_content_watch_next,
        R.string.settings_content_channels,
        R.string.settings_content_sources,
    ).map { probe.resources.getString(it) })
    private val value = height(probe, R.id.settings_content_value, listOf(
        R.string.settings_content_allow,
        R.string.settings_content_allowed,
        R.string.settings_content_denied,
        R.string.settings_content_retry,
        R.string.settings_appearance_on,
        R.string.settings_appearance_off,
        R.string.settings_content_move,
        R.string.settings_content_open,
    ).map { probe.resources.getString(it) })

    // The fitter compares stretching n rows with squeezing n + 1. With at least two rows,
    // its greatest non-forced squeeze is sqrt(2/3), from two to three. Reserve the reciprocal,
    // including the divider and pixel rounding, so it can squeeze only spare room, not text.
    // The sheet must still leave room for at least two rows' content.
    private val minimum = maxOf(
        probe.resources.getDimensionPixelSize(UiR.dimen.row_height),
        ceil(sqrt(1.5) * (label + maxOf(detail, value) + gap + 1)).toInt() - gap,
    )

    fun apply(row: View) {
        row.minimumHeight = minimum
        row.findViewById<TextView>(R.id.settings_content_label).layoutParams.height = label
        row.findViewById<TextView>(R.id.settings_content_detail).layoutParams.height = detail
        row.findViewById<TextView>(R.id.settings_content_value).layoutParams.height = value
    }

    private fun height(probe: View, id: Int, texts: List<String>, lines: Int = 1): Int {
        val view = probe.findViewById<TextView>(id)
        val samples = texts.map { it.replace('\n', ' ').replace('\r', ' ') }.distinct()
        val unbounded = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        return (samples + samples.joinToString(" ")).maxOf { sample ->
            view.text = List(lines) { sample }.joinToString("\n")
            // A recycled text has a fixed height; setText can then invalidate without measuring.
            view.forceLayout()
            view.measure(unbounded, unbounded)
            view.measuredHeight
        }
    }
}
