package com.luncher.launcher.home

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.luncher.domain.appearance.TileGeometry
import com.luncher.domain.layout.TileLayouts
import com.luncher.domain.content.ChannelId
import com.luncher.domain.content.ContentProgram
import com.luncher.domain.content.ContentRow
import com.luncher.domain.content.WatchNextType
import com.luncher.launcher.testing.TV_1080P
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.roundToInt

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = TV_1080P)
class ContentRowViewTest {
    private val context = RuntimeEnvironment.getApplication()
    private val first = ContentProgram(1, "tv.movies", "First film", "movies://play/1", description = "The first film's story.")
    private val second = first.copy(id = 2, title = "Second film", description = "The second film's story is longer and can wrap onto two lines.")

    private fun row(vararg programs: ContentProgram, channel: ChannelId? = ChannelId("tv.movies", 1)) = ContentRowView(context,
        ContentRow("channel:tv.movies:1", "Movies · Films", programs.toList(), channel), mapOf("tv.movies" to "Movies"),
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

    private fun dp(value: Int) = (value * context.resources.displayMetrics.density).roundToInt()

    private fun <T> drawn(row: ContentRowView, check: (Bitmap) -> T): T {
        val bitmap = Bitmap.createBitmap(row.width, row.height, Bitmap.Config.ARGB_8888)
        val children = (0 until row.childCount).map { row.getChildAt(it) to row.getChildAt(it).alpha }
        try {
            // Suppress native child/shadow spill, not focus or layout. The row still draws its indicator.
            children.forEach { (child, _) -> child.alpha = 0f }
            row.draw(Canvas(bitmap))
            return check(bitmap)
        } finally {
            children.forEach { (child, alpha) -> child.alpha = alpha }
            bitmap.recycle()
        }
    }

    private fun edgePixels(bitmap: Bitmap, right: Boolean = false): IntArray {
        val width = dp(40)
        return IntArray(width * bitmap.height).also {
            bitmap.getPixels(it, 0, width, if (right) bitmap.width - width else 0, 0, width, bitmap.height)
        }
    }

    private fun assertNoIndicator(bitmap: Bitmap) {
        assertTrue("no indicator at physical Left", edgePixels(bitmap).all { it == Color.TRANSPARENT })
        assertTrue("no mirrored indicator at physical Right", edgePixels(bitmap, right = true).all { it == Color.TRANSPARENT })
    }

    private fun assertLightNear(bitmap: Bitmap, x: Int, y: Int) {
        assertTrue("white icon stroke near $x,$y", (y - 1..y + 1).any { py ->
            (x - 1..x + 1).any { px ->
                val pixel = bitmap.getPixel(px, py)
                Color.alpha(pixel) > 240 && Color.red(pixel) > 240 && Color.green(pixel) > 240 && Color.blue(pixel) > 240
            }
        })
    }

    private fun assertIndicator(bitmap: Bitmap, row: ContentRowView, reordering: Boolean = false) {
        val artwork = row.cards.first().findViewById<View>(R.id.home_content_artwork)
        val artworkBounds = Rect(0, 0, artwork.width, artwork.height)
        row.offsetDescendantRectToMyCoords(artwork, artworkBounds)
        val centerY = artworkBounds.centerY()
        val width = dp(if (reordering) 32 else 24)
        val top = centerY - dp(18)
        val bottom = centerY + dp(18)
        val ink = Rect()
        edgePixels(bitmap).forEachIndexed { index, pixel ->
            if (Color.alpha(pixel) != 0) {
                val x = index % dp(40)
                val y = index / dp(40)
                ink.union(x, y, x + 1, y + 1)
            }
        }
        assertEquals("fixed-size pill centered on the first artwork at screen x=0", Rect(0, top, width, bottom), ink)
        val fill = bitmap.getPixel(0, centerY)
        assertEquals("translucent dark fill", 0xD9, Color.alpha(fill))
        assertTrue("the pill stays dark", Color.red(fill) < 64 && Color.green(fill) < 64 && Color.blue(fill) < 64)
        assertEquals("rounded upper right corner", Color.TRANSPARENT, bitmap.getPixel(width - 1, top))
        assertEquals("rounded lower right corner", Color.TRANSPARENT, bitmap.getPixel(width - 1, bottom - 1))
        assertTrue("nothing mirrors to the right edge", edgePixels(bitmap, right = true).all { it == Color.TRANSPARENT })
        if (reordering) {
            assertLightNear(bitmap, dp(8), centerY - dp(6)) // Trash handle.
            assertLightNear(bitmap, dp(8), centerY + dp(6)) // Trash base.
            assertLightNear(bitmap, dp(23), centerY - dp(7)) // Up tip.
            assertLightNear(bitmap, dp(23), centerY + dp(7)) // Down tip.
            assertEquals("the delete icon stays open between its strokes", fill, bitmap.getPixel(dp(8), centerY))
            assertEquals("separate Up and Down chevrons", fill, bitmap.getPixel(dp(23), centerY))
        } else {
            assertLightNear(bitmap, dp(10), centerY)
            assertLightNear(bitmap, dp(14), centerY - dp(4))
            assertLightNear(bitmap, dp(14), centerY + dp(4))
            assertEquals("the chevron points Left, not Right", fill, bitmap.getPixel(dp(14), centerY))
        }
    }

    private fun places(view: View): List<List<Int>> = listOf(listOf(
        view.left, view.top, view.right, view.bottom, view.measuredWidth, view.measuredHeight,
    )) + if (view is ViewGroup) (0 until view.childCount).flatMap { places(view.getChildAt(it)) } else emptyList()

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `only the first focused channel card draws the pill with normal or editing icons`() {
        val row = row(first.copy(posterAspectRatio = 2.39f), second)
        val (column, outside) = column(row)
        assertTrue("the first artwork has a different center from the second", row.cards.first().top > row.cards.last().top)
        drawn(row, ::assertNoIndicator)
        for (reordering in listOf(false, true, false)) {
            row.reordering = reordering
            assertTrue(row.cards.first().requestFocus())
            measure(column)
            drawn(row) { assertIndicator(it, row, reordering) }
            assertTrue(row.cards.last().requestFocus())
            assertTrue(row.hasFocus())
            drawn(row, ::assertNoIndicator)
            assertTrue(outside.requestFocus())
            assertFalse(row.hasFocus())
            drawn(row, ::assertNoIndicator)
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `Watch Next and rows without a channel identity never draw the indicator`() {
        val watchNext = ContentRowView(context,
            ContentRow("watch_next", "Watch Next", listOf(first.copy(watchNextType = WatchNextType.CONTINUE))),
            mapOf("tv.movies" to "Movies"), TestHomeGraph(context), Handler(Looper.getMainLooper())) { _, _ -> null }
        for (row in listOf(watchNext, row(first, channel = null))) {
            column(row)
            assertTrue(row.cards.single().requestFocus())
            for (reordering in listOf(false, true)) {
                row.reordering = reordering
                drawn(row, ::assertNoIndicator)
            }
        }
    }


    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `returning to the first card after horizontal scrolling restores the pill at screen zero`() {
        val row = row(*(1L..20L).map { first.copy(id = it) }.toTypedArray())
        column(row)
        val strip = row.cards.first().parent as ViewGroup
        for (reordering in listOf(false, true)) {
            row.reordering = reordering
            assertTrue(row.cards.first().requestFocus())
            val before = drawn(row) {
                assertIndicator(it, row, reordering)
                edgePixels(it)
            }
            assertTrue(row.cards.last().requestFocus())
            assertTrue("the fixture must scroll horizontally", strip.scrollX > 0)
            assertTrue(row.cards.first().requestFocus())
            assertEquals(0, strip.scrollX)
            drawn(row) {
                assertIndicator(it, row, reordering)
                assertArrayEquals("scrolling back must not move or clip the pill", before, edgePixels(it))
            }
            // Even a residual strip offset must not carry the row's overlay with its cards.
            strip.scrollTo(dp(4), 0)
            drawn(row) {
                assertIndicator(it, row, reordering)
                assertArrayEquals("the pill is outside the scrolling strip", before, edgePixels(it))
            }
            strip.scrollTo(0, 0)
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `the indicator changes no layout or focus targets and stays physically left in RTL`() {
        for (direction in listOf(View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL)) {
            val reference = row(first, second, channel = null)
            val (referenceColumn, _) = column(reference)
            referenceColumn.layoutDirection = direction
            assertTrue(reference.cards.first().requestFocus())
            measure(referenceColumn)
            val expected = places(reference)
            val row = row(first, second)
            val (column, _) = column(row)
            column.layoutDirection = direction
            assertTrue(row.cards.first().requestFocus())
            measure(column)
            assertEquals(direction, row.layoutDirection)
            for (reordering in listOf(false, true, false)) {
                row.reordering = reordering
                assertFalse("the overlay must not request layout", column.isLayoutRequested)
                drawn(row) { assertIndicator(it, row, reordering) }
                measure(column)
                assertEquals("all measured sizes and child bounds stay unchanged in direction $direction", expected, places(row))
                val focusables = ArrayList<View>()
                row.addFocusables(focusables, View.FOCUS_FORWARD)
                assertEquals(row.cards.size, focusables.size)
                assertEquals(row.cards.toSet(), focusables.toSet())
                assertSame(row.cards.first(), column.findFocus())
                assertSame(row.cards.first(), row.cards.first().focusSearch(View.FOCUS_LEFT))
                assertSame(row.cards[1], row.cards.first().focusSearch(View.FOCUS_RIGHT))
            }
        }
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
