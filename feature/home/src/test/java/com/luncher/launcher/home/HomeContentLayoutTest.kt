package com.luncher.launcher.home

import android.graphics.RectF
import android.os.Looper
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import com.luncher.domain.appearance.Appearance
import com.luncher.domain.appearance.FakeAppearanceSettings
import com.luncher.domain.appearance.VerticalAlignment
import com.luncher.domain.layout.TileLayouts
import com.luncher.domain.apps.AppArrangement
import com.luncher.domain.apps.FakeAppArrangements
import com.luncher.domain.apps.FakeInstalledApps
import com.luncher.domain.apps.FakeInstalledApps.Companion.app
import com.luncher.domain.content.ContentAccess
import com.luncher.domain.content.ContentCatalog
import com.luncher.domain.content.ContentChannel
import com.luncher.domain.content.ContentPreferences
import com.luncher.domain.content.ContentProgram
import com.luncher.domain.content.FakeContentSettings
import com.luncher.domain.content.FakeTvContent
import com.luncher.domain.content.TvContent
import com.luncher.domain.content.WatchNextType
import com.luncher.domain.jobs.ManualJobs
import com.luncher.launcher.testing.TV_SCREENS_IN_EVERY_LANGUAGE
import com.luncher.launcher.testing.TvScreen
import com.luncher.launcher.testing.assertApart
import com.luncher.launcher.testing.assertInside
import com.luncher.launcher.testing.assertZoomShown
import com.luncher.launcher.testing.bounds
import java.time.Duration
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Optional rows on every supported TV, language and text scale, with the original grid intact. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33, Config.TARGET_SDK])
class HomeContentLayoutTest(private val screen: TvScreen) {
    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun screens() = TV_SCREENS_IN_EVERY_LANGUAGE.map { arrayOf<Any>(it) }
    }

    private val locale = Locale.getDefault()
    private val settings = FakeContentSettings()
    private val appearance = FakeAppearanceSettings()
    private val jobs = ManualJobs()

    @Before
    fun useScreen() {
        RuntimeEnvironment.setFontScale(screen.fontScale)
        RuntimeEnvironment.setQualifiers(screen.qualifiers)
        val application = RuntimeEnvironment.getApplication() as HomeTestApplication
        Locale.setDefault(application.resources.configuration.locales[0])
        val source = app("movies").launchable.packageName
        val programs = (1L..20L).map {
            ContentProgram(it, source, "A title that is deliberately too long to fit in a card $it", "intent:$it",
                watchNextType = WatchNextType.CONTINUE, playbackPositionMillis = 15_000, durationMillis = 60_000,
                posterAspectRatio = when (it % 3) {
                    1L -> 2f / 3f
                    2L -> 16f / 9f
                    else -> 1f
                })
        }
        val catalog = ContentCatalog(programs, listOf(ContentChannel(1, source, "A channel",
            programs.map { it.copy(watchNextType = null,
                description = if (it.id == 20L) null else "A channel item's description with enough detail to use the full width and wrap onto a second line when the TV has less room. ".repeat(4)) })))
        application.graph = object : TestHomeGraph(application) {
            override val installedApps = FakeInstalledApps((1..15).map { app("app%02d".format(it)) } + app("movies"))
            override val appArrangements = FakeAppArrangements(AppArrangement(
                order = null, hidden = emptyList(),
                favorites = (1..5).map { app("app%02d".format(it)).launchable },
                secondFavorites = (6..10).map { app("app%02d".format(it)).launchable },
            ))
            override val contentSettings = settings
            override val appearanceSettings = appearance
            override val jobs = this@HomeContentLayoutTest.jobs
            override val tvContent = object : TvContent by FakeTvContent() {
                override fun access() = ContentAccess.AVAILABLE
                override fun read(stopped: () -> Boolean) = catalog
            }
        }
    }

    @After
    fun restoreLocale() = Locale.setDefault(locale)

    private fun HomeActivity.settle() {
        repeat(3) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
            // Apply the scrolling frame Robolectric doesn't draw after advancing its clock.
            findViewById<HomeBody>(R.id.home_body).computeScroll()
            findViewById<AppTilesView>(R.id.home_favorites).computeScroll()
            shadowOf(Looper.getMainLooper()).idle()
            jobs.runAll()
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun HomeActivity.rows(): List<ContentRowView> {
        val column = findViewById<LinearLayout>(R.id.home_content_rows)
        return (0 until column.childCount).map { column.getChildAt(it) as ContentRowView }
    }

    @Test
    fun `adding rows preserves the grid's viewport, every tile place and every vertical alignment`() {
        val activity = Robolectric.buildActivity(HomeActivity::class.java).setup().get().also { it.openGridForTest() }
        val grid = activity.findViewById<AppTilesView>(R.id.home_apps)
        for (alignment in VerticalAlignment.entries) {
            settings.save(ContentPreferences())
            appearance.write(Appearance(topLeftTiles.copy(verticalAlignment = alignment)))
            activity.settle()
            val places = (0 until grid.childCount).map { bounds(grid.getChildAt(it)) }
            val bar = bounds(activity.findViewById(R.id.home_top_bar))
            val size = grid.width to grid.height
            settings.save(ContentPreferences(watchNextEnabled = true, channelsEnabled = true))
            activity.settle()
            assertEquals(size, grid.width to grid.height)
            assertEquals(16, grid.childCount)
            assertEquals(places, (0 until grid.childCount).map { bounds(grid.getChildAt(it)) })
            assertEquals(bar, bounds(activity.findViewById(R.id.home_top_bar)))
            assertEquals(2, activity.rows().size)
        }
    }

    @Test
    fun `content artwork follows changes to the app grid's tile size and spacing`() {
        settings.save(ContentPreferences(watchNextEnabled = true, channelsEnabled = true))
        val activity = Robolectric.buildActivity(HomeActivity::class.java).setup().get()
        val grid = activity.findViewById<AppTilesView>(R.id.home_favorites)
        for ((width, gap) in listOf(154 to 24, 120 to 20, 180 to 32)) {
            appearance.write(Appearance(topLeftTiles.copy(tileWidthDp = width, gapDp = gap)))
            activity.settle()
            val tile = grid.getChildAt(0)
            val expectedGap = TileLayouts(grid.tileGeometry, activity.resources.displayMetrics.density).gap
            for (row in activity.rows()) {
                for (card in row.cards) {
                    assertTrue(card.artworkWidth <= tile.width)
                    assertTrue(card.artworkHeight <= tile.height)
                    if (card.program.posterAspectRatio == 16f / 9f) {
                        assertEquals(tile.width, card.artworkWidth)
                        assertEquals(tile.height, card.artworkHeight)
                    }
                }
                for ((left, right) in row.cards.zipWithNext()) {
                    assertEquals(expectedGap, right.left + right.paddingLeft - (left.right - left.paddingRight))
                }
            }
        }
    }

    @Test
    fun `horizontal and vertical scrolling show the whole focused zoom inside overscan with a fixed top bar`() {
        settings.save(ContentPreferences(watchNextEnabled = true, channelsEnabled = true))
        val activity = Robolectric.buildActivity(HomeActivity::class.java).setup().get()
        activity.settle()
        val bar = activity.findViewById<View>(R.id.home_top_bar)
        val barBounds = bounds(bar)
        val body = activity.findViewById<HomeBody>(R.id.home_body)
        val density = activity.resources.displayMetrics.density
        val safe = RectF(32 * density, barBounds.bottom, activity.window.decorView.width - 32 * density,
            activity.window.decorView.height - 24 * density)
        for (row in activity.rows()) {
            val rowHeight = row.height
            val description = row.findViewById<TextView>(R.id.home_content_item_description)
            if (row.cards.first().program.watchNextType != null) assertNull(description)
            for (card in listOf(row.cards.first(), row.cards.last(), row.cards.first())) {
                card.requestFocus()
                activity.settle()
                assertZoomShown(screen, "content card", card, 1.15f)
                assertInside(screen, safe, "content card's focused zoom", bounds(card, 1.15f))
                assertApart(screen, "top bar and focused content", barBounds, bounds(card, 1.15f))
                assertEquals("the top bar is fixed", barBounds, bounds(bar))
                assertEquals("focus changes reserve the same row height", rowHeight, row.height)
                val image = card.findViewById<ImageView>(R.id.home_content_artwork)
                assertTrue("published artwork proportions survive pixel rounding",
                    kotlin.math.abs(image.width - image.height * card.program.posterAspectRatio!!) <= 2f)
                val tile = activity.findViewById<AppTilesView>(R.id.home_favorites).getChildAt(0)
                assertTrue(image.height <= tile.height)
                assertTrue(image.width <= tile.width)
                val title = card.findViewById<TextView>(R.id.home_content_title)
                assertTrue("one ellipsized line, not clipped vertically", title.layout.height <= title.height - title.totalPaddingTop - title.totalPaddingBottom)
                description?.let {
                    if (card.program.description == null) {
                        assertEquals(View.INVISIBLE, it.visibility)
                        assertEquals("", it.text.toString())
                    } else {
                        assertEquals(View.VISIBLE, it.visibility)
                        assertEquals(card.program.description, it.text.toString())
                        assertTrue("no more than two full lines", it.layout.lineCount <= 2 &&
                            it.layout.height <= it.height - it.totalPaddingTop - it.totalPaddingBottom)
                        assertInside(screen, safe, "focused channel description", bounds(it))
                    }
                }
                assertEquals(View.LAYOUT_DIRECTION_LTR, body.layoutDirection)
                if (card.program.watchNextType != null) {
                    val progress = card.findViewById<ProgressBar>(R.id.home_content_progress)
                    assertInside(screen, bounds(image), "playback progress", bounds(progress))
                    assertEquals(bounds(image).left, bounds(progress).left)
                    assertEquals(bounds(image).right, bounds(progress).right)
                    assertEquals(bounds(image).bottom, bounds(progress).bottom)
                    assertEquals(2_500, progress.progress)
                }
            }
        }
        activity.findViewById<AppTilesView>(R.id.home_favorites).getChildAt(0).requestFocus()
        activity.settle()
        assertEquals(0, body.scrollY)
        for (row in activity.rows()) {
            row.findViewById<TextView>(R.id.home_content_item_description)?.let {
                assertEquals(View.INVISIBLE, it.visibility)
                assertEquals("", it.text.toString())
            }
        }
        assertFalse(body.contentHasFocus)
    }
}
