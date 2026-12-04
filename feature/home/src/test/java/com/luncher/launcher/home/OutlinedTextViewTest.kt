package com.luncher.launcher.home

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Looper
import android.text.TextUtils
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.luncher.launcher.testing.TV_1080P
import com.luncher.launcher.testing.focusFrontWindow
import com.luncher.launcher.ui.WallpaperOutline
import java.time.Duration
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28, 33, 36], qualifiers = TV_1080P)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OutlinedTextViewTest {
    @Test
    fun `marquee keeps one aligned dark outline and normal fill through scrolling and repeating`() {
        checkMarquee("A long title with different letters and spaces.", 280)
    }

    @Test
    fun `a title just wider than its window keeps the same outline fill and metrics`() {
        checkMarquee("A title just wider than its window", null)
    }

    @Test
    fun `initial layout and pending text font and size changes still reach the parent`() {
        val context = RuntimeEnvironment.getApplication()
        val title = OutlinedTextView(context, null).apply {
            text = "Short title"
            setSingleLine()
            ellipsize = TextUtils.TruncateAt.END
        }
        val parent = LinearLayout(context).apply {
            addView(title, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT))
        }
        title.marquee(true)
        assertFalse(title.isLaidOut)
        assertNull("initial measurement is still the parent's responsibility", title.layout)
        assertTrue(parent.isLayoutRequested)
        measure(parent)
        assertFalse(parent.isLayoutRequested)

        val changes = listOf(
            "text" to { title.text = "A much longer title with more words. ".repeat(6) },
            "font size" to { title.textSize = 22f },
            "typeface" to { title.typeface = Typeface.MONOSPACE },
            "bounds" to { title.layoutParams = LinearLayout.LayoutParams(300, title.height + 20) },
        )
        for ((name, change) in changes) {
            change()
            assertTrue("$name requests the parent's layout", parent.isLayoutRequested)
            assertTrue("$name needs a fresh title measure", title.isLayoutRequested)
            title.marquee(!title.isSelected)
            assertTrue("a title mode switch must not consume the pending $name layout", title.isLayoutRequested)
            assertTrue(parent.isLayoutRequested)
            measure(parent)
            assertFalse(parent.isLayoutRequested)
            assertFalse(title.isLayoutRequested)
        }
        title.marquee(false)
    }

    @Test
    fun `multiline text keeps normal layout propagation when its overflow mode changes`() {
        val context = RuntimeEnvironment.getApplication()
        val title = OutlinedTextView(context, null).apply {
            text = "Text on two lines\nwith a second line"
            setLines(2)
            ellipsize = TextUtils.TruncateAt.END
        }
        val parent = LinearLayout(context).apply { addView(title) }
        measure(parent)
        assertFalse(parent.isLayoutRequested)
        title.marquee(true)
        assertTrue(parent.isLayoutRequested)
        title.marquee(false)
    }

    private fun measure(view: View) {
        view.measure(View.MeasureSpec.makeMeasureSpec(640, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
    }

    private fun checkMarquee(value: String, fixedWidth: Int?) {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        try {
            val context = controller.get()
            val outline = WallpaperOutline(context)
            val outlined = OutlinedTextView(context, null)
            val plain = TextView(context)
            plain.setPadding(outlined.paddingLeft, outlined.paddingTop, outlined.paddingRight, outlined.paddingBottom)
            for (view in listOf(outlined, plain)) {
                view.text = value
                view.textSize = 16f
                view.setTextColor(Color.WHITE)
                view.setSingleLine()
                view.includeFontPadding = false
                view.ellipsize = TextUtils.TruncateAt.MARQUEE
                view.marqueeRepeatLimit = -1
                view.isFocusable = false
            }
            outlined.ellipsize = TextUtils.TruncateAt.END
            val width = fixedWidth ?: (plain.paint.measureText(value) / 1.03f).toInt()
            val parent = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(outlined, LinearLayout.LayoutParams(width, LinearLayout.LayoutParams.WRAP_CONTENT))
                addView(plain, LinearLayout.LayoutParams(width, LinearLayout.LayoutParams.WRAP_CONTENT))
            }
            context.setContentView(parent)
            parent.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            parent.layout(0, 0, parent.measuredWidth, parent.measuredHeight)
            focusFrontWindow()
            outlined.marquee(true)
            plain.isSelected = true
            // Leave room outside the view too: drawing a layout directly must not leak a
            // stationary outline past TextView's marquee clip.
            val margin = 8
            val actual = Bitmap.createBitmap(outlined.width + 2 * margin, outlined.height + 2 * margin, Bitmap.Config.ARGB_8888)
            val expected = Bitmap.createBitmap(plain.width + 2 * margin, plain.height + 2 * margin, Bitmap.Config.ARGB_8888)
            var first: Bitmap? = null
            var moved = false
            var repeatedCopy = false
            var returnedToStart = false
            try {
                // Reach the repeated copy and the next cycle, not just the first scrolling frames.
                repeat(1000) { frame ->
                    if (frame % 25 == 0) {
                        for (background in listOf(outline.color or Color.BLACK, Color.WHITE)) {
                            actual.eraseColor(background)
                            expected.eraseColor(background)
                            outlined.draw(Canvas(actual).apply { translate(margin.toFloat(), margin.toFloat()) })
                            // On dark, the outline disappears and the fill must match an ordinary
                            // TextView. On white, compare the complete outline too, drawn at each
                            // reference text call rather than by entering TextView.onDraw twice.
                            val reference = ReferenceCanvas(expected, outline.takeIf { background == Color.WHITE }).apply {
                                translate(margin.toFloat(), margin.toFloat())
                            }
                            plain.draw(reference)
                            repeatedCopy = repeatedCopy || reference.copies > 1
                            assertPixels("frame=$frame background=$background", expected, actual)
                            if (background != Color.WHITE) {
                                if (first == null) first = actual.copy(Bitmap.Config.ARGB_8888, false)
                                else if (!first.sameAs(actual)) moved = true
                                else if (moved) returnedToStart = true
                            }
                        }
                        assertEquals("frame=$frame layout paint style", Paint.Style.FILL, outlined.layout.paint.style)
                        assertNull("frame=$frame layout paint tint", outlined.layout.paint.colorFilter)
                        assertNull("frame=$frame layout paint shader", outlined.layout.paint.shader)
                        assertEquals("frame=$frame text scale", plain.textScaleX, outlined.textScaleX, 0f)
                        assertEquals("frame=$frame text width", plain.layout.getLineWidth(0), outlined.layout.getLineWidth(0), 0f)
                    }
                    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
                }
                assertTrue("the sampled marquee really scrolled", moved)
                assertTrue("the repeated copy was drawn", repeatedCopy)
                assertTrue("the marquee returned to its beginning", returnedToStart)
                assertFalse(outlined.isFocused)
            } finally {
                first?.recycle()
                actual.recycle()
                expected.recycle()
            }
        } finally {
            ShadowChoreographer.setPaused(false)
            controller.pause().stop().destroy()
        }
    }

    /** The simple LTR fixtures use these two drawText overloads across the tested Android versions. */
    private class ReferenceCanvas(bitmap: Bitmap, private val outline: WallpaperOutline?) : Canvas(bitmap) {
        var copies = 0
            private set

        override fun drawText(text: String, x: Float, y: Float, paint: Paint) {
            copies++
            if (outline != null) {
                val stroke = Paint(paint)
                outline.under(stroke) { super.drawText(text, x, y, stroke) }
            }
            super.drawText(text, x, y, paint)
        }

        override fun drawText(text: CharSequence, start: Int, end: Int, x: Float, y: Float, paint: Paint) {
            copies++
            if (outline != null) {
                val stroke = Paint(paint)
                outline.under(stroke) { super.drawText(text, start, end, x, y, stroke) }
            }
            super.drawText(text, start, end, x, y, paint)
        }
    }

    private fun assertPixels(message: String, expected: Bitmap, actual: Bitmap) {
        assertEquals(expected.width, actual.width)
        assertEquals(expected.height, actual.height)
        for (y in 0 until actual.height) for (x in 0 until actual.width) {
            val a = actual.getPixel(x, y)
            val e = expected.getPixel(x, y)
            val difference = maxOf(abs(Color.red(a) - Color.red(e)),
                abs(Color.green(a) - Color.green(e)), abs(Color.blue(a) - Color.blue(e)))
            // A translucent outline's premultiplied channels can round by a few levels.
            if (difference > 4) assertEquals("$message shifted or thickened text at $x,$y", e, a)
        }
    }
}
