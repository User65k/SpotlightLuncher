package com.luncher.launcher.home

import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.luncher.domain.appearance.TileGeometry
import com.luncher.domain.layout.TileLayouts
import com.luncher.domain.content.ContentProgram
import com.luncher.domain.content.ContentRow
import com.luncher.domain.content.WatchNextType
import com.luncher.launcher.testing.TV_1080P
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = TV_1080P)
class ContentRowViewTest {
    private val context = RuntimeEnvironment.getApplication()
    private val first = ContentProgram(1, "tv.movies", "First film", "movies://play/1", description = "The first film's story.")
    private val second = first.copy(id = 2, title = "Second film", description = "The second film's story is longer and can wrap onto two lines.")

    private fun row(vararg programs: ContentProgram) = ContentRowView(context,
        ContentRow("channel:tv.movies:1", "Movies · Films", programs.toList()), mapOf("tv.movies" to "Movies"),
        TestHomeGraph(context), Handler(Looper.getMainLooper())) { _, _ -> null }

    private fun measure(view: View) {
        view.measure(View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
    }

    private fun column(row: ContentRowView): Pair<LinearLayout, View> {
        val outside = View(context).apply {
            isFocusable = true
            isFocusableInTouchMode = true
        }
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(outside, ViewGroup.LayoutParams(100, 100))
            addView(row)
        }
        measure(column)
        assertTrue(outside.requestFocus())
        return column to outside
    }

    @Test
    fun `one full width description follows only the focused channel card without moving the row`() {
        val row = row(first, second, first.copy(id = 3, description = null))
        val (column, outside) = column(row)
        val description = row.findViewById<TextView>(R.id.home_content_item_description)
        val height = row.height
        val cardPlaces = row.cards.map { listOf(it.left, it.top, it.right, it.bottom) }
        assertEquals(View.INVISIBLE, description.visibility)
        assertEquals("", description.text.toString())
        assertEquals(2, description.maxLines)
        assertEquals(2, description.minLines)
        assertEquals(row.width - 2 * row.resources.getDimensionPixelSize(com.luncher.launcher.ui.R.dimen.screen_padding_horizontal),
            description.width)
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO, description.importantForAccessibility)

        for ((index, expected) in listOf(0 to first.description, 1 to second.description, 2 to null, 0 to first.description)) {
            assertTrue(row.cards[index].requestFocus())
            measure(column)
            assertEquals(expected ?: "", description.text.toString())
            assertEquals(if (expected == null) View.INVISIBLE else View.VISIBLE, description.visibility)
            assertEquals(height, row.height)
            assertEquals(cardPlaces, row.cards.map { listOf(it.left, it.top, it.right, it.bottom) })
            assertEquals("the description belongs to the row, not each card", 0,
                row.cards.count { it.findViewById<View>(R.id.home_content_item_description) != null })
        }

        assertTrue(outside.requestFocus())
        assertFalse(row.hasFocus())
        assertEquals(View.INVISIBLE, description.visibility)
        assertEquals("", description.text.toString())
        assertFalse(row.cards.first().contentDescription.toString().contains(first.description!!))
        measure(column)
        assertEquals(height, row.height)
        assertEquals(cardPlaces, row.cards.map { listOf(it.left, it.top, it.right, it.bottom) })
        assertTrue(row.cards[1].requestFocus())
        assertEquals(View.VISIBLE, description.visibility)
        assertEquals(second.description, description.text.toString())
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = [33, Config.TARGET_SDK])
    fun `wrapping focused descriptions never request ancestor layout at either font scale`() {
        try {
            for (scale in listOf(1f, 1.3f)) {
                RuntimeEnvironment.setFontScale(scale)
                val long = second.copy(description = "A longer story with enough detail to wrap onto a second line. ".repeat(3))
                val row = row(first, long, first.copy(id = 3, description = null))
                val (column, outside) = column(row)
                val description = row.findViewById<TextView>(R.id.home_content_item_description)
                val height = description.height
                assertFalse(column.isLayoutRequested)

                // Do not remeasure between focus moves: even a same-size layout cancels the
                // body's smooth scroll. Native text metrics make the longer description wrap.
                for ((index, lines) in listOf(0 to 1, 1 to 2, 0 to 1, 2 to 1, 1 to 2)) {
                    assertTrue(row.cards[index].requestFocus())
                    assertEquals("the fixture must really change line count", lines, description.layout.lineCount)
                    assertFalse("focus at font scale $scale must not lay out the column", column.isLayoutRequested)
                    assertFalse(row.isLayoutRequested)
                    assertEquals(height, description.height)
                    assertTrue("both full lines fit the outlined text's padding",
                        description.layout.height <= height - description.compoundPaddingTop - description.compoundPaddingBottom)
                    assertEquals(if (index == 2) View.INVISIBLE else View.VISIBLE, description.visibility)
                }
                assertTrue(outside.requestFocus())
                assertFalse(column.isLayoutRequested)
                assertFalse(row.isLayoutRequested)
                assertEquals(View.INVISIBLE, description.visibility)
                assertEquals("", description.text.toString())
                assertEquals(height, description.height)
            }
        } finally {
            RuntimeEnvironment.setFontScale(1f)
        }
    }

    @Test
    fun `a channel with no descriptions reserves no blank description text`() {
        for (description in listOf(null, "", "  \n ")) {
            val row = row(first.copy(description = description))
            measure(row)
            assertNull(row.findViewById<View>(R.id.home_content_item_description))
            assertTrue(row.cards.single().requestFocus())
            assertNull(row.findViewById<View>(R.id.home_content_item_description))
        }
        val watchNext = ContentRowView(context,
            ContentRow("watch_next", "Watch Next", listOf(first.copy(watchNextType = WatchNextType.CONTINUE))),
            mapOf("tv.movies" to "Movies"), TestHomeGraph(context), Handler(Looper.getMainLooper())) { _, _ -> null }
        assertNull(watchNext.findViewById<View>(R.id.home_content_item_description))
    }

    @Test
    fun `cards expose app source and only their own focused description to accessibility`() {
        val row = row(first, second)
        column(row)
        assertTrue(row.cards.first().requestFocus())
        assertTrue(row.cards.first().contentDescription.toString().contains("Movies"))
        assertTrue(row.cards.first().contentDescription.toString().contains(first.description!!))
        assertFalse(row.cards.last().contentDescription.toString().contains(second.description!!))
        assertTrue(row.cards.last().requestFocus())
        assertFalse(row.cards.first().contentDescription.toString().contains(first.description!!))
        assertTrue(row.cards.last().contentDescription.toString().contains(second.description!!))
    }

    @Test
    fun `replacing a focused row cannot leave its description on the replacement`() {
        val old = row(first)
        val (column, outside) = column(old)
        assertTrue(old.cards.single().requestFocus())
        val replacement = row(second)
        column.removeView(old)
        column.addView(replacement)
        assertTrue(outside.requestFocus())
        measure(column)
        val description = replacement.findViewById<TextView>(R.id.home_content_item_description)
        assertEquals("", description.text.toString())
        assertEquals(View.INVISIBLE, description.visibility)
        assertTrue(replacement.cards.single().requestFocus())
        assertEquals(second.description, description.text.toString())
    }

    @Test
    fun `the channel row owns card presentation even when the same program also appears in Watch Next`() {
        val row = row(first.copy(watchNextType = WatchNextType.CONTINUE, durationMillis = 60_000))
        column(row)
        val card = row.cards.single()
        assertNull(card.findViewById<View>(R.id.home_content_progress))
        assertEquals(listOf(first.title), (0 until card.childCount)
            .mapNotNull { (card.getChildAt(it) as? TextView)?.text?.toString() })
        assertTrue(card.requestFocus())
        assertEquals(first.description, row.findViewById<TextView>(R.id.home_content_item_description).text.toString())
    }

    @Test
    fun `Watch Next and app channels leave eight dp between their heading and cards`() {
        val expectedGap = (8 * context.resources.displayMetrics.density).toInt()
        for (id in listOf("watch_next", "channel:tv.movies:1")) {
            val row = ContentRowView(context,
                ContentRow(id, "Films", listOf(first.copy(watchNextType = WatchNextType.CONTINUE))),
                mapOf("tv.movies" to "Movies"), TestHomeGraph(context), Handler(Looper.getMainLooper())) { _, _ -> null }
            measure(row)
            val heading = row.findViewById<View>(R.id.home_content_heading)
            val card = row.cards.single()
            val strip = card.parent as ViewGroup
            assertEquals(id, expectedGap, strip.top + card.top - heading.bottom)
            assertEquals("keep the bottom focus and overscan clearance", row.resources.getDimensionPixelSize(R.dimen.home_content_zoom_room),
                strip.paddingBottom)
        }
    }

    @Test
    fun `Watch Next and channel artwork sizes and image gaps match the app grid`() {
        val side = context.resources.getDimensionPixelSize(com.luncher.launcher.ui.R.dimen.screen_padding_horizontal)
        val layouts = TileLayouts(TileGeometry(), context.resources.displayMetrics.density)
        val size = layouts.tileSize(1920 - 2 * side)
        for (id in listOf("watch_next", "channel:tv.movies:1")) {
            val row = ContentRowView(context,
                ContentRow(id, "Films", listOf(first, second, first.copy(id = 3, posterAspectRatio = 2f / 3f))),
                mapOf("tv.movies" to "Movies"), TestHomeGraph(context), Handler(Looper.getMainLooper())) { _, _ -> null }
            measure(row)
            for (card in row.cards.take(2)) {
                assertEquals(id, size.width, card.artworkWidth)
                assertEquals(id, size.height, card.artworkHeight)
            }
            for ((left, right) in row.cards.zipWithNext()) {
                val imageGap = right.left + right.paddingLeft - (left.right - left.paddingRight)
                assertEquals("$id image gap, including mixed shapes", layouts.gap, imageGap)
            }
        }
    }

    @Test
    fun `horizontal scrolling keeps the artwork at the same side margins as the app grid`() {
        val row = row(*(1L..20L).map { first.copy(id = it) }.toTypedArray())
        column(row)
        val strip = row.cards.first().parent as ViewGroup
        assertTrue(row.cards.last().requestFocus())
        val last = row.cards.last()
        assertEquals(strip.width - strip.paddingRight, last.right - last.paddingRight - strip.scrollX)
        assertTrue(row.cards.first().requestFocus())
        val first = row.cards.first()
        assertEquals(strip.paddingLeft, first.left + first.paddingLeft - strip.scrollX)
    }

    @Test
    fun `mixed poster shapes have aligned captions bounded height and nonwrapping arrow targets`() {
        val row = row(first.copy(posterAspectRatio = 2f / 3f), second, first.copy(id = 3, posterAspectRatio = 1f))
        measure(row)
        val cards = row.cards
        val strip = cards.first().parent as ViewGroup
        assertFalse(strip.clipChildren)
        assertFalse(strip.clipToPadding)
        val titleTops = cards.map { it.top + it.findViewById<TextView>(R.id.home_content_title).top }
        assertEquals(1, titleTops.distinct().size)
        assertTrue(cards.first().artworkHeight > cards.first().artworkWidth)
        assertTrue(cards.first().width < cards[1].width)
        assertEquals(cards.first(), cards.first().focusSearch(View.FOCUS_LEFT))
        assertEquals(cards.last(), cards.last().focusSearch(View.FOCUS_RIGHT))
        assertEquals(cards[1], cards.first().focusSearch(View.FOCUS_RIGHT))
        assertEquals(row.resources.getDimensionPixelSize(R.dimen.home_content_zoom_room), strip.paddingBottom)
        assertEquals(row.resources.getDimensionPixelSize(R.dimen.home_content_row_gap), row.paddingBottom)
        assertTrue("inter-row padding is smaller without removing focus clearance",
            row.paddingBottom < row.resources.getDimensionPixelSize(R.dimen.home_padding_vertical))
    }
}
