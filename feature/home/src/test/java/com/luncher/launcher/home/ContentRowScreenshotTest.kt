package com.luncher.launcher.home

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import com.luncher.domain.content.ChannelId
import com.luncher.domain.content.ContentProgram
import com.luncher.domain.content.ContentRow
import com.luncher.launcher.testing.TV_1080P
import com.luncher.launcher.testing.captureFocused
import com.luncher.launcher.testing.focusFrontWindow
import com.luncher.launcher.ui.color
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration
import com.luncher.launcher.ui.R as UiR

/** Full channel rows with synthetic artwork; child painting and focus zoom stay enabled. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-rUS-$TV_1080P")
class ContentRowScreenshotTest {
    @Test
    fun firstChannelCardShowsChevron() = capture("home_content_row_first.png")

    @Test
    fun reorderingShowsDeleteAndMove() = capture("home_content_row_reordering.png", reordering = true)

    @Test
    fun laterChannelCardHasNoIndicator() = capture("home_content_row_later.png", focused = 1)

    private fun capture(file: String, focused: Int = 0, reordering: Boolean = false) {
        val controller = Robolectric.buildActivity(Activity::class.java)
        val artwork = mutableListOf<Bitmap>()
        var row: ContentRowView? = null
        try {
            val activity = controller.get()
            activity.setTheme(UiR.style.Theme_Luncher)
            controller.setup()
            val programs = listOf("Beyond the Blue", "Tide", "Quiet Orbit", "Night Signal", "New Horizons")
                .mapIndexed { index, title ->
                    ContentProgram(index + 1L, "tv.orbit", title, "orbit://play/${index + 1}",
                        posterAspectRatio = if (index == 1) 2f / 3f else 16f / 9f,
                        description = "$title: a journey through remarkable places and unexpected discoveries.")
                }
            val view = ContentRowView(activity,
                ContentRow("channel:tv.orbit:1", "Orbit TV · Featured films", programs, ChannelId("tv.orbit", 1)),
                mapOf("tv.orbit" to "Orbit TV"), TestHomeGraph(activity), Handler(Looper.getMainLooper())) { _, _ -> null }
            row = view
            view.layoutDirection = View.LAYOUT_DIRECTION_LTR
            view.setBackgroundColor(0xFF344151.toInt())
            view.reordering = reordering
            view.cards.forEach { it.accent(activity.color(UiR.color.accent)) }
            activity.setContentView(view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            focusFrontWindow()
            val colors = intArrayOf(0xFF447E9B.toInt(), 0xFF497C70.toInt(), 0xFF6D638F.toInt(), 0xFF9B6555.toInt(), 0xFF55758F.toInt())
            view.cards.forEachIndexed { index, card ->
                val picture = landscape(card.artworkWidth, card.artworkHeight, colors[index])
                artwork += picture
                card.showArtwork(picture)
            }
            check(view.cards[focused].requestFocusFromTouch())
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1)) // Finish the real card's focus zoom.
            check(view.cards[focused].isFocused)
            view.captureFocused("src/test/screenshots/home/$file")
        } finally {
            row?.cards?.forEach { it.clearArtwork() }
            controller.pause().stop().destroy()
            artwork.forEach { it.recycle() }
        }
    }

    private fun landscape(width: Int, height: Int, color: Int): Bitmap =
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { bitmap ->
            val canvas = Canvas(bitmap)
            canvas.drawColor(color)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = 0xFFFFD8A0.toInt() }
            canvas.drawCircle(width * 0.72f, height * 0.28f, minOf(width, height) * 0.16f, paint)
            paint.color = 0xFF28465E.toInt()
            canvas.drawOval(-width * 0.25f, height * 0.55f, width * 1.25f, height * 1.8f, paint)
            paint.color = 0xFF192F48.toInt()
            canvas.drawOval(width * 0.3f, height * 0.7f, width * 1.6f, height * 1.7f, paint)
        }
}
