package com.luncher.launcher.home

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.KeyEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import com.luncher.domain.content.ContentProgram
import com.luncher.domain.content.FakeContentLauncher
import com.luncher.domain.content.WatchNextType
import com.luncher.launcher.testing.TV_1080P
import com.luncher.launcher.testing.focusFrontWindow
import com.luncher.launcher.ui.homeTileSize
import com.luncher.domain.appearance.TileGeometry
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = TV_1080P)
class ContentCardViewTest {
    private val program = ContentProgram(1, "tv.movies", "A film", "movies://play/1",
        watchNextType = WatchNextType.CONTINUE, playbackPositionMillis = 15_000, durationMillis = 60_000)

    private fun card(program: ContentProgram = this.program, graph: HomeGraph? = null): ContentCardView {
        val context = RuntimeEnvironment.getApplication()
        return ContentCardView(context, program, "Movies", graph ?: TestHomeGraph(context), Handler(Looper.getMainLooper())).apply {
            accent(Color.GREEN)
            measure(View.MeasureSpec.makeMeasureSpec(preferredWidth, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            layout(0, 0, measuredWidth, measuredHeight)
        }
    }

    @Test
    fun `Watch Next artwork shows the published playback fraction without taking focus`() {
        val card = card()
        val progress = card.findViewById<ProgressBar>(R.id.home_content_progress)
        assertNotNull(progress)
        assertEquals(10_000, progress.max)
        assertEquals(2_500, progress.progress)
        assertFalse(progress.isIndeterminate)
        assertFalse(progress.isFocusable)
        assertEquals(Color.GREEN, progress.progressTintList!!.defaultColor)
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO, progress.importantForAccessibility)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `progress draws the accent at the published fraction with a dark track beyond it`() {
        for ((position, quarters) in listOf(15_000L to 1, 60_000L to 4)) {
            val progress = card(program.copy(playbackPositionMillis = position))
                .findViewById<ProgressBar>(R.id.home_content_progress)
            val image = Bitmap.createBitmap(progress.width, progress.height, Bitmap.Config.ARGB_8888)
            try {
                progress.draw(Canvas(image))
                val expectedFill = image.width * quarters / 4
                var accentPixels = 0
                for (x in 0 until image.width) {
                    val pixel = image.getPixel(x, image.height / 2)
                    if (pixel == Color.GREEN) accentPixels++
                    if (x < expectedFill - 1) {
                        assertEquals("position=$position fill at x=$x", Color.GREEN, pixel)
                    } else if (x > expectedFill + 1) {
                        assertTrue("position=$position track at x=$x must be visible and dark",
                            Color.alpha(pixel) > 0 && Color.red(pixel) in 30..34 &&
                                Color.green(pixel) in 30..34 && Color.blue(pixel) in 30..34)
                    }
                }
                assertTrue("position=$position filled $accentPixels of ${image.width} pixels",
                    accentPixels in (expectedFill - 1)..(expectedFill + 1))
            } finally {
                image.recycle()
            }
        }
    }

    @Test
    fun `playback fractions are bounded even for invalid or very large published times`() {
        for ((position, duration, expected) in listOf(
            Triple(-1L, 60_000L, 0),
            Triple(0L, 60_000L, 0),
            Triple(90_000L, 60_000L, 10_000),
            Triple(Long.MAX_VALUE / 2, Long.MAX_VALUE, 5_000),
            Triple(Long.MAX_VALUE, Long.MAX_VALUE, 10_000),
        )) {
            val progress = card(program.copy(playbackPositionMillis = position, durationMillis = duration))
                .findViewById<ProgressBar>(R.id.home_content_progress)
            assertEquals("position=$position duration=$duration", expected, progress.progress)
        }
    }

    @Test
    fun `unknown duration and channel posters do not show a misleading progress bar`() {
        for (program in listOf(
            program.copy(durationMillis = 0),
            program.copy(durationMillis = -1),
            program.copy(watchNextType = null),
        )) {
            assertNull(card(program).findViewById<ProgressBar>(R.id.home_content_progress))
        }
    }

    @Test
    fun `progress overlays the bottom of the poster without changing card geometry`() {
        val card = card()
        val image = card.findViewById<ImageView>(R.id.home_content_artwork)
        val progress = card.findViewById<ProgressBar>(R.id.home_content_progress)
        val withoutProgress = card(program.copy(durationMillis = 0))
        assertEquals(card.measuredWidth, withoutProgress.measuredWidth)
        assertEquals(card.measuredHeight, withoutProgress.measuredHeight)
        assertEquals(image.width * 9 / 16, image.height)
        assertEquals(image.left, progress.left)
        assertEquals(image.right, progress.right)
        assertTrue(progress.top > image.height / 2)
        assertEquals(image.bottom, progress.bottom)
        val poster = image.parent as FrameLayout
        assertEquals(poster, progress.parent)
        assertTrue("poster and progress share one rounded clip", poster.clipToOutline)
        // View sets its background's bounds during the first draw, not during layout.
        poster.draw(Canvas())
        val outline = Outline()
        poster.background.getOutline(outline)
        val rect = Rect()
        assertTrue(outline.getRect(rect))
        assertEquals(Rect(0, 0, poster.width, poster.height), rect)
        assertEquals(8 * card.resources.displayMetrics.density, outline.radius, 0f)
        assertEquals(card.resources.getDimensionPixelSize(R.dimen.home_content_progress_height), progress.height)
        card.showArtwork(null)
        card.clearArtwork()
        assertEquals(View.VISIBLE, progress.visibility)
    }

    @Test
    fun `published poster proportions fit inside bounded cards instead of cropping to landscape`() {
        for (ratio in listOf(16f / 9f, 4f / 3f, 3f / 2f, 1f, 2f / 3f, 3f / 4f, 9f / 16f, 2.39f)) {
            val card = card(program.copy(posterAspectRatio = ratio))
            val image = card.findViewById<ImageView>(R.id.home_content_artwork)
            assertTrue("ratio=$ratio has the published shape within pixel rounding",
                kotlin.math.abs(image.width - image.height * ratio) <= maxOf(1f, ratio))
            val size = card.context.homeTileSize(TileGeometry())
            assertTrue(image.height <= size.height)
            assertTrue(image.width <= size.width)
            assertEquals(ImageView.ScaleType.FIT_CENTER, image.scaleType)
        }
        val landscape = card()
        val size = landscape.context.homeTileSize(TileGeometry())
        assertEquals("landscape artwork has exactly the app tile's width", size.width, landscape.artworkWidth)
        assertEquals("landscape artwork has exactly the app tile's height", size.height, landscape.artworkHeight)
        val portrait = card(program.copy(posterAspectRatio = 2f / 3f))
        assertTrue(portrait.artworkHeight > portrait.artworkWidth)
        assertTrue(portrait.width < card().width)
    }

    @Test
    fun `missing and invalid poster shapes retain the landscape fallback`() {
        val fallback = card()
        for (ratio in listOf(null, 0f, -1f, Float.NaN, Float.POSITIVE_INFINITY)) {
            val card = card(program.copy(posterAspectRatio = ratio))
            assertEquals(fallback.width, card.width)
            assertEquals(fallback.artworkWidth, card.artworkWidth)
            assertEquals(fallback.artworkHeight, card.artworkHeight)
        }
    }

    @Test
    fun `channel cards keep source names accessible without repeating them below every title`() {
        val channel = card(program.copy(watchNextType = null))
        val labels = (0 until channel.childCount).mapNotNull { channel.getChildAt(it) as? TextView }
        assertEquals(listOf(program.title), labels.map { it.text.toString() })
        assertTrue(channel.contentDescription.toString().contains("Movies"))
        val watchNext = card()
        assertEquals(listOf(program.title, "Movies"), (0 until watchNext.childCount)
            .mapNotNull { (watchNext.getChildAt(it) as? TextView)?.text?.toString() })
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = [28, 33, 36])
    fun `long Watch Next and channel titles marquee only on the focused card in the focused window`() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        try {
            for (type in listOf(WatchNextType.CONTINUE, null)) {
                val card = card(program.copy(title = "A long title that must scroll to reveal its entire name. ".repeat(4), watchNextType = type))
                val outside = View(controller.get()).apply { isFocusableInTouchMode = true }
                val parent = FrameLayout(controller.get()).apply {
                    addView(card, FrameLayout.LayoutParams(card.preferredWidth, FrameLayout.LayoutParams.WRAP_CONTENT))
                    addView(outside, FrameLayout.LayoutParams(100, 100))
                }
                controller.get().setContentView(parent)
                focusFrontWindow()
                val title = card.findViewById<TextView>(R.id.home_content_title)
                assertTrue(outside.requestFocus())
                // Finish the host's initial layout before checking synchronous focus changes.
                val display = parent.resources.displayMetrics
                parent.measure(View.MeasureSpec.makeMeasureSpec(display.widthPixels, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(display.heightPixels, View.MeasureSpec.EXACTLY))
                parent.layout(0, 0, parent.measuredWidth, parent.measuredHeight)
                assertFalse(parent.isLayoutRequested)
                assertEquals(TextUtils.TruncateAt.END, title.ellipsize)
                assertEquals(-1, title.marqueeRepeatLimit)
                assertFalse(title.isSelected)
                assertFalse(title.isFocusable)
                assertTrue("fixture overflows the title", title.paint.measureText(title.text.toString()) > title.width)
                assertTrue("inactive overflow has an ellipsis", title.layout.getEllipsisCount(0) > 0)
                val geometry = listOf(card.width, card.height, title.left, title.top, title.width, title.height)
                fun checkTitle(active: Boolean) {
                    assertEquals(if (active) TextUtils.TruncateAt.MARQUEE else TextUtils.TruncateAt.END, title.ellipsize)
                    assertEquals(active, title.isSelected)
                    assertFalse("title mode must not interrupt its parent's scroll", parent.isLayoutRequested)
                    assertFalse(card.isLayoutRequested)
                    assertFalse(title.isLayoutRequested)
                    assertNotNull("the title rebuilds its text layout locally", title.layout)
                    if (!active) {
                        // No ancestor layout should be needed to stop the old marquee.
                        val marquee = ReflectionHelpers.getField<Any?>(title, "mMarquee")
                        if (marquee != null) assertTrue("inactive marquee stops immediately",
                            ReflectionHelpers.callInstanceMethod<Boolean>(marquee, "isStopped"))
                    }

                    assertEquals("focus changes neither the card nor its title slot", geometry,
                        listOf(card.width, card.height, title.left, title.top, title.width, title.height))
                    assertEquals("only inactive overflow is ellipsized", !active, title.layout.getEllipsisCount(0) > 0)
                    if (active) assertEquals(card, parent.findFocus())
                    assertFalse(title.isFocusable)
                }
                assertTrue(card.requestFocus())
                checkTitle(true)
                assertTrue("type=$type cardWindowFocus=${card.hasWindowFocus()}", title.isSelected)
                assertEquals(card, parent.findFocus())
                val before = Bitmap.createBitmap(title.width, title.height, Bitmap.Config.ARGB_8888)
                val after = Bitmap.createBitmap(title.width, title.height, Bitmap.Config.ARGB_8888)
                try {
                    ShadowChoreographer.setPaused(true)
                    ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
                    title.draw(Canvas(before))
                    // Paused frames advance once per look, rather than skipping ahead while idle.
                    repeat(180) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16)) }
                    title.draw(Canvas(after))
                    assertFalse("focused title actually moves", before.sameAs(after))
                } finally {
                    ShadowChoreographer.setPaused(false)
                    before.recycle()
                    after.recycle()
                }
                card.onWindowFocusChanged(false)
                assertFalse("a menu over the card pauses the title", title.isSelected)
                checkTitle(false)
                card.onWindowFocusChanged(true)
                checkTitle(true)
                assertTrue(outside.requestFocus())
                checkTitle(false)
                assertEquals(outside, parent.findFocus())
                parent.removeView(card)
                assertEquals(TextUtils.TruncateAt.END, title.ellipsize)
                assertFalse(title.isSelected)
            }
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `marquee clips the title's dark outline along with its text`() {
        val card = card(program.copy(title = "A long outlined title that needs to scroll. ".repeat(4)))
        val title = card.findViewById<TextView>(R.id.home_content_title)
        val image = Bitmap.createBitmap(title.width + 200, title.height, Bitmap.Config.ARGB_8888)
        try {
            title.draw(Canvas(image))
            var darkPixels = 0
            var lightPixels = 0
            for (y in 0 until image.height) for (x in 0 until image.width) {
                val pixel = image.getPixel(x, y)
                if (x >= title.width) assertEquals("no stationary outline beyond the title at $x,$y", 0, pixel)
                else if (Color.alpha(pixel) > 128) {
                    if (Color.red(pixel) < 64) darkPixels++
                    if (Color.red(pixel) > 192) lightPixels++
                }
            }
            assertTrue("title keeps its dark outline", darkPixels > 0)
            assertTrue("title keeps its light fill", lightPixels > 0)
        } finally {
            image.recycle()
        }
    }


    @Test
    fun `short OK opens the program once and never long clicks`() {
        for (key in listOf(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER)) {
            val graph = TestHomeGraph(RuntimeEnvironment.getApplication())
            val controller = Robolectric.buildActivity(Activity::class.java).setup()
            try {
                val card = card(graph = graph)
                controller.get().setContentView(card)
                card.requestFocus()
                var held = 0
                card.setOnLongClickListener { held++; true }
                assertTrue(card.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key)))
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200))
                assertTrue((graph.contentLauncher as FakeContentLauncher).opened.isEmpty())
                assertTrue(card.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key)))
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
                assertEquals(listOf(program), (graph.contentLauncher as FakeContentLauncher).opened)
                assertEquals(0, held)
            } finally {
                controller.pause().stop().destroy()
            }
        }
    }

    @Test
    fun `long OK long clicks once and its release cannot play even before a menu takes focus`() {
        val graph = TestHomeGraph(RuntimeEnvironment.getApplication())
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        try {
            val card = card(graph = graph)
            controller.get().setContentView(card)
            card.requestFocus()
            var held = 0
            card.setOnLongClickListener { held++; true }
            assertTrue(ViewConfiguration.getLongPressTimeout() > 360)
            card.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(360))
            assertEquals(1, held)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
            assertEquals("Android's original long press was cancelled", 1, held)
            assertTrue(card.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER)))
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue((graph.contentLauncher as FakeContentLauncher).opened.isEmpty())
            assertFalse(card.isPressed)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun `detaching a pressed card cancels its pending hold`() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        try {
            val card = card()
            val parent = FrameLayout(controller.get()).apply { addView(card) }
            controller.get().setContentView(parent)
            card.requestFocus()
            var held = 0
            card.setOnLongClickListener { held++; true }
            card.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
            parent.removeView(card)
            // Deliberately keep the pressed flag: detaching must cancel the runnable itself.
            card.isPressed = true
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
            assertEquals(0, held)
        } finally {
            controller.pause().stop().destroy()
        }
    }
}
