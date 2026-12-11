package com.luncher.launcher.home

import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.luncher.domain.appearance.Appearance
import com.luncher.domain.appearance.FakeAppearanceSettings
import com.luncher.domain.appearance.VerticalAlignment
import com.luncher.domain.apps.AppArrangement
import com.luncher.domain.apps.FakeAppArrangements
import com.luncher.domain.apps.FakeInstalledApps
import com.luncher.domain.apps.FakeInstalledApps.Companion.app
import com.luncher.domain.content.ContentCatalog
import com.luncher.domain.content.ContentChannel
import com.luncher.domain.content.ContentPreferences
import com.luncher.domain.content.ContentProgram
import com.luncher.domain.content.FakeContentArtwork
import com.luncher.domain.content.FakeContentSettings
import com.luncher.domain.content.FakeContentSourceImages
import com.luncher.domain.content.FakeTvContent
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
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import com.luncher.launcher.ui.R as UiR

/** Header and favorites share one viewport on every TV, language and text scale, not two stacked ones. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33, Config.TARGET_SDK])
class HomeFeaturedLayoutTest(private val screen: TvScreen) {
    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun screens() = TV_SCREENS_IN_EVERY_LANGUAGE.map { arrayOf<Any>(it) }
    }

    private val locale = Locale.getDefault()
    private val settings = FakeContentSettings()
    private val appearance = FakeAppearanceSettings()
    private val jobs = ManualJobs()
    private var controller: ActivityController<HomeActivity>? = null

    @Before
    fun useScreen() {
        RuntimeEnvironment.setFontScale(screen.fontScale)
        RuntimeEnvironment.setQualifiers(screen.qualifiers)
        val application = RuntimeEnvironment.getApplication() as HomeTestApplication
        Locale.setDefault(application.resources.configuration.locales[0])
        val source = app("movies").launchable.packageName
        val poster = Bitmap.createBitmap(64, 36, Bitmap.Config.ARGB_8888)
        val logo = Bitmap.createBitmap(24, 24, Bitmap.Config.ARGB_8888)
        val featured = ContentProgram(1, source,
            "A new film with a title deliberately too long for one caption line ".repeat(4), "intent:1",
            posterUri = "content://posters/featured", watchNextType = WatchNextType.NEW,
            episodeTitle = "An episode title deliberately too long for the caption ".repeat(4),
            seasonNumber = "12", episodeNumber = "123", releaseDate = "2026", durationMillis = 2_700_000,
            description = "A long description that must be omitted or ellipsized, never cut vertically. ".repeat(8))
        val continuing = (2L..21L).map {
            ContentProgram(it, source, "A long content-card title that must fit vertically $it", "intent:$it",
                watchNextType = WatchNextType.CONTINUE)
        }
        val catalog = ContentCatalog(listOf(featured) + continuing,
            listOf(ContentChannel(1, source, "A channel", continuing.map { it.copy(watchNextType = null) })))
        application.graph = object : TestHomeGraph(application) {
            override val installedApps = FakeInstalledApps((1..15).map { app("app%02d".format(it)) } + app("movies"))
            override val appArrangements = FakeAppArrangements(AppArrangement(
                order = null, hidden = emptyList(),
                favorites = (1..5).map { app("app%02d".format(it)).launchable },
                secondFavorites = (6..10).map { app("app%02d".format(it)).launchable },
            ))
            override val contentSettings = settings
            override val appearanceSettings = appearance
            override val jobs = this@HomeFeaturedLayoutTest.jobs
            override val tvContent = FakeTvContent(catalog)
            override val contentArtwork = FakeContentArtwork(mutableMapOf(checkNotNull(featured.posterUri) to poster))
            override val contentSourceImages = FakeContentSourceImages(mutableMapOf(source to logo))
        }
    }

    @After
    fun closeHomeAndRestoreLocale() {
        try {
            controller?.pause()?.stop()?.destroy()
        } finally {
            Locale.setDefault(locale)
        }
    }

    private fun HomeActivity.settle() {
        repeat(3) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
            // Advancing Robolectric's clock does not draw the scrolling frame.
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
    fun `ready header shares the original body with favorites and captions and focus stay inside it`() {
        val activityController = Robolectric.buildActivity(HomeActivity::class.java).setup()
        controller = activityController
        val home = activityController.get()
        home.settle()
        val bar = home.findViewById<View>(R.id.home_top_bar)
        val body = home.findViewById<HomeBody>(R.id.home_body)
        val header = home.findViewById<FeaturedContentView>(R.id.home_featured)
        val grid = home.findViewById<AppTilesView>(R.id.home_favorites)
        val column = home.findViewById<LinearLayout>(R.id.home_content_rows)
        val artwork = home.findViewById<FeaturedArtworkView>(R.id.home_featured_artwork)
        val originalBar = bounds(bar)
        val originalBody = bounds(body)
        val originalHeight = grid.height
        assertEquals(View.GONE, header.visibility)
        assertEquals(View.INVISIBLE, artwork.visibility)
        assertFalse(artwork.isFocusable)
        assertEquals(0, grid.top)
        assertEquals(body.height, originalHeight)
        settings.save(ContentPreferences(watchNextEnabled = true, channelsEnabled = true))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(View.INVISIBLE, header.visibility)
        assertFalse(header.isFocusable)
        assertEquals(header.headerHeight, grid.top)
        val loadingGrid = bounds(grid)
        val loadingTiles = (0 until grid.childCount).map { bounds(grid.getChildAt(it)) }
        home.settle()
        assertEquals("favorites viewport stays put after loading on $screen", loadingGrid, bounds(grid))
        assertEquals("both favorites lines stay put after loading on $screen", loadingTiles,
            (0 until grid.childCount).map { bounds(grid.getChildAt(it)) })
        assertEquals(View.VISIBLE, header.visibility)
        assertEquals(1L, checkNotNull(header.program).id)
        assertEquals(2, home.rows().size)
        assertTrue(header.hasFocusable())
        assertFalse(header.hasFocus())
        assertEquals(View.LAYOUT_DIRECTION_LTR, body.layoutDirection)

        for (alignment in VerticalAlignment.entries) {
            appearance.write(Appearance(topLeftTiles.copy(verticalAlignment = alignment)))
            body.requestLayout()
            home.settle()
            val expectedHeight = minOf((220 * home.resources.displayMetrics.density).toInt(), (body.height * .4f).toInt())
            assertEquals("caption height on $screen, $alignment", expectedHeight, header.headerHeight)
            assertEquals("artwork fills the body on $screen, $alignment", body.height, header.height)
            assertEquals(body.width, header.width)
            val artworkBounds = bounds(artwork)
            assertEquals("artwork starts at screen top, behind the fixed bar on $screen", 0f, artworkBounds.top)
            assertEquals(0f, artworkBounds.left)
            assertEquals(originalBody.right, artworkBounds.right)
            assertEquals(originalBody.bottom, artworkBounds.bottom)
            assertEquals((artwork.height * .8f).toInt(), header.artworkHeight)
            assertEquals(View.VISIBLE, artwork.visibility)
            assertEquals(0, header.left)
            assertEquals(0, header.top)
            assertEquals(header.headerHeight, grid.top)
            assertEquals(originalHeight - expectedHeight, grid.height)
            assertEquals(originalHeight, header.headerHeight + grid.height)
            assertEquals(body.height, grid.bottom)
            assertEquals("rows start after the original viewport", body.height, column.top)
            assertEquals(body.width, column.width)
            assertEquals(originalBody, bounds(body))
            assertEquals("top bar never changes", originalBar, bounds(bar))
            assertInside(screen, originalBody, "featured header", bounds(header))
            assertInside(screen, originalBody, "remaining grid viewport", bounds(grid))
            val captions = bounds(header).apply { bottom = top + header.headerHeight }
            assertApart(screen, "captions and grid", captions, bounds(grid))
            assertCaptionsFit(header)
        }

        val tile = grid.getChildAt(grid.childCount - 1)
        tile.requestFocus()
        home.settle()
        val first = home.rows().first().cards.first()
        assertSame(first, tile.focusSearch(View.FOCUS_DOWN))
        for (row in home.rows()) {
            for (card in listOf(row.cards.first(), row.cards.last(), row.cards.first())) {
                card.requestFocus()
                home.settle()
                assertZoomShown(screen, "content card below featured", card, 1.15f)
                assertApart(screen, "fixed top bar and focused content", originalBar, bounds(card, 1.15f))
                assertEquals(originalBar, bounds(bar))
                assertEquals(-body.scrollY.toFloat(), artwork.translationY)
                assertEquals(body.height, column.top)
            }
        }
        first.requestFocus()
        assertSame(tile, first.focusSearch(View.FOCUS_UP))
        checkNotNull(first.focusSearch(View.FOCUS_UP)).requestFocus()
        home.settle()
        assertSame(tile, home.window.decorView.findFocus())
        assertEquals(0, body.scrollY)
        assertEquals(0f, artwork.translationY, 0f)
        assertEquals(originalBody, bounds(body))
        assertEquals(View.VISIBLE, header.visibility)
        assertCaptionsFit(header)
    }

    private fun assertCaptionsFit(header: FeaturedContentView) {
        val slide = header.getChildAt(header.childCount - 1) as ViewGroup
        assertEquals(View.VISIBLE, slide.visibility)
        assertEquals(View.VISIBLE, slide.findViewById<View>(R.id.home_featured_title).visibility)
        val side = header.resources.getDimensionPixelSize(UiR.dimen.screen_padding_horizontal)
        var previousBottom = 0
        for (id in intArrayOf(R.id.home_featured_source, R.id.home_featured_title,
            R.id.home_featured_episode, R.id.home_featured_details, R.id.home_featured_description)) {
            val caption = slide.findViewById<TextView>(id)
            if (caption.visibility != View.VISIBLE) continue
            assertTrue("caption outside horizontal margins on $screen", caption.left >= side && caption.right <= header.width - side)
            assertTrue("caption outside header on $screen", caption.top >= 0 && caption.bottom <= header.headerHeight)
            assertTrue("caption overlaps previous line on $screen", caption.top >= previousBottom)
            previousBottom = caption.bottom
            val layout = caption.layout
            val height = caption.height - caption.compoundPaddingTop - caption.compoundPaddingBottom
            val width = caption.width - caption.compoundPaddingLeft - caption.compoundPaddingRight
            assertTrue("caption clipped vertically on $screen", layout.height <= height)
            assertTrue("caption exceeds maximum lines on $screen", layout.lineCount <= caption.maxLines)
            for (line in 0 until layout.lineCount) {
                assertTrue("caption line exceeds its width on $screen", layout.getLineMax(line) <= width + .5f)
            }
        }
        val frame = Rect()
        header.getFocusedRect(frame)
        val title = slide.findViewById<TextView>(R.id.home_featured_title)
        assertTrue("focus stays in the caption header on $screen", frame.top >= 0 && frame.bottom <= header.headerHeight)
        assertTrue("focus includes the title height on $screen", frame.top <= title.top && frame.bottom >= title.bottom)
        assertTrue("focus excludes the wide artwork on $screen", frame.right < header.width * .75f)
        for (id in intArrayOf(R.id.home_featured_episode, R.id.home_featured_details, R.id.home_featured_description)) {
            val optional = slide.findViewById<View>(id)
            if (optional.visibility == View.VISIBLE) assertTrue("focus excludes optional rows on $screen", frame.bottom < optional.top)
        }
        val logo = slide.findViewById<ImageView>(R.id.home_featured_logo)
        if (logo.visibility == View.VISIBLE) {
            val captions = bounds(header).apply { bottom = top + header.headerHeight }
            assertInside(screen, captions, "featured source logo", bounds(logo))
            val source = slide.findViewById<TextView>(R.id.home_featured_source)
            assertApart(screen, "source logo and name", bounds(logo), bounds(source))
            assertTrue("focus contains the source logo on $screen", frame.contains(logo.left, logo.top, logo.right, logo.bottom))
        }
    }
}
