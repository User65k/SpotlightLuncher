package com.luncher.launcher.home

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.ImageView
import android.widget.ProgressBar
import com.luncher.domain.content.ContentProgram
import com.luncher.domain.content.WatchNextType
import com.luncher.launcher.testing.TV_1080P
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
class ContentCardViewTest {
    private val program = ContentProgram(1, "tv.movies", "A film", "movies://play/1",
        watchNextType = WatchNextType.CONTINUE, playbackPositionMillis = 15_000, durationMillis = 60_000)

    private fun card(program: ContentProgram = this.program): ContentCardView {
        val context = RuntimeEnvironment.getApplication()
        return ContentCardView(context, program, "Movies", TestHomeGraph(context), Handler(Looper.getMainLooper())).apply {
            accent(Color.GREEN)
            measure(View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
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
        assertEquals(card.measuredHeight, card(program.copy(watchNextType = null)).measuredHeight)
        assertEquals(image.width * 9 / 16, image.height)
        assertTrue(progress.left > image.left)
        assertTrue(progress.right < image.right)
        assertTrue(progress.top > image.height / 2)
        assertTrue(progress.bottom < image.bottom)
        assertEquals(card.resources.getDimensionPixelSize(R.dimen.home_content_progress_height), progress.height)
        card.showArtwork(null)
        card.clearArtwork()
        assertEquals(View.VISIBLE, progress.visibility)
    }
}
