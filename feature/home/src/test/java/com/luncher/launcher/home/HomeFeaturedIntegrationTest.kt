package com.luncher.launcher.home

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import com.luncher.domain.apps.AppArrangement
import com.luncher.domain.apps.FakeAppArrangements
import com.luncher.domain.apps.FakeInstalledApps
import com.luncher.domain.apps.FakeInstalledApps.Companion.app
import com.luncher.domain.content.ChannelId
import com.luncher.domain.content.ContentArtwork
import com.luncher.domain.content.ContentCatalog
import com.luncher.domain.content.ContentChannel
import com.luncher.domain.content.ContentPreferences
import com.luncher.domain.content.ContentProgram
import com.luncher.domain.content.ContentSourceImages
import com.luncher.domain.content.FakeContentArtwork
import com.luncher.domain.content.FakeContentLauncher
import com.luncher.domain.content.FakeContentSettings
import com.luncher.domain.content.FakeContentSourceImages
import com.luncher.domain.content.FakeTvContent
import com.luncher.domain.content.MAX_PROGRAMS_PER_ROW
import com.luncher.domain.content.TvContent
import com.luncher.domain.content.WatchNextType
import com.luncher.domain.jobs.JobPriority
import com.luncher.domain.jobs.ManualJobs
import com.luncher.launcher.testing.TV_1080P
import com.luncher.launcher.testing.bounds
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.util.ReflectionHelpers

/** The real activity owns the header: ports control each catalog, poster and logo delivery. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-rUS-$TV_1080P")
class HomeFeaturedIntegrationTest {
    private val source = app("movies").launchable.packageName
    private val otherSource = app("series").launchable.packageName
    private val featured = program(100, source, WatchNextType.NEW)
    private val settings = FakeContentSettings()
    private val content = FakeTvContent(ContentCatalog(watchNext = listOf(featured)))
    private val jobs = ManualJobs()
    private val artwork = FakeContentArtwork<Bitmap>()
    private val sources = FakeContentSourceImages<Bitmap>()
    private val arrangements = FakeAppArrangements(AppArrangement(
        order = null, hidden = emptyList(),
        favorites = (1..5).map { app("app%02d".format(it)).launchable },
        secondFavorites = (6..10).map { app("app%02d".format(it)).launchable },
    ))
    private val installed = FakeInstalledApps((1..12).map { app("app%02d".format(it)) } + app("movies") + app("series"))
    private val launcher = FakeContentLauncher()
    private val enabled = ContentPreferences(watchNextEnabled = true, channelsEnabled = true)
    private var duringPoster: ((() -> Boolean) -> Unit)? = null
    private var duringLogo: ((() -> Boolean) -> Unit)? = null
    private var controller: ActivityController<HomeActivity>? = null
    private var stopped = false
    private val home: HomeActivity get() = checkNotNull(controller).get()

    private fun program(id: Long, owner: String, type: WatchNextType?) = ContentProgram(
        id, owner, "Program $id", "intent:$id", posterUri = "content://posters/$owner/$id", watchNextType = type,
    )

    @Before
    fun usePorts() {
        artwork.images[checkNotNull(featured.posterUri)] = bitmap()
        sources.images[source] = bitmap()
        val application = RuntimeEnvironment.getApplication() as HomeTestApplication
        application.graph = object : TestHomeGraph(application) {
            override val installedApps = installed
            override val contentLauncher = launcher
            override val appArrangements = arrangements
            override val jobs = this@HomeFeaturedIntegrationTest.jobs
            override val contentSettings = settings
            override val tvContent = object : TvContent by content {
                override fun read(stopped: () -> Boolean): ContentCatalog {
                    assertTrue("catalog reads must be jobs", jobs.running)
                    return content.read(stopped)
                }
            }
            override val contentArtwork = object : ContentArtwork<Bitmap> {
                override fun load(uri: String, width: Int, height: Int, stopped: () -> Boolean): Bitmap? {
                    assertTrue("artwork must load in a job", jobs.running)
                    duringPoster?.invoke(stopped)
                    // Deliberately return a bitmap even if a running job was cancelled.
                    return artwork.load(uri, width, height) { false }
                }
                override fun retain(uris: Set<String>, stopped: () -> Boolean) {
                    assertTrue("cache retention must be a job", jobs.running)
                    artwork.retain(uris, stopped)
                }
            }
            override val contentSourceImages = object : ContentSourceImages<Bitmap> {
                override fun load(packageName: String, size: Int, stopped: () -> Boolean): Bitmap? {
                    assertTrue("source logos must load in a job", jobs.running)
                    duringLogo?.invoke(stopped)
                    return sources.load(packageName, size) { false }
                }
            }
        }
    }

    @After
    fun closeHome() {
        controller?.let {
            if (!stopped) it.pause().stop()
            it.destroy()
        }
    }

    private fun bitmap() = Bitmap.createBitmap(32, 18, Bitmap.Config.ARGB_8888)
    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
    private fun header() = home.findViewById<FeaturedContentView>(R.id.home_featured)
    private fun body() = home.findViewById<HomeBody>(R.id.home_body)
    private fun grid() = home.findViewById<AppTilesView>(R.id.home_favorites)
    private fun rows(): List<ContentRowView> {
        val column = home.findViewById<LinearLayout>(R.id.home_content_rows)
        return (0 until column.childCount).map { column.getChildAt(it) as ContentRowView }
    }

    private fun start() {
        controller = Robolectric.buildActivity(HomeActivity::class.java).setup()
        // Leave the content read queued, just as HomeContentTest does at real startup.
        repeat(jobs.pending) {
            if (jobs.pendingPriorities().any { it > JobPriority.CONTENT }) assertTrue(jobs.runNext())
        }
    }

    private fun stop() {
        checkNotNull(controller).pause().stop()
        stopped = true
    }

    private fun step(priority: Int) {
        assertEquals(listOf(priority), jobs.pendingPriorities())
        assertTrue(jobs.runNext())
        idle()
        if (priority == JobPriority.CONTENT && JobPriority.CONTENT in jobs.pendingPriorities()) {
            // A delivered catalog queues its cache sweep ahead of decorative image work.
            val reads = content.reads
            assertTrue(jobs.runNext())
            idle()
            assertEquals("the extra job is retention, not another provider read", reads, content.reads)
        }
    }

    private fun ready(preferences: ContentPreferences = enabled, expected: ContentProgram = featured) {
        settings.save(preferences)
        start()
        step(JobPriority.CONTENT)
        step(JobPriority.FEATURED_ARTWORK) // poster, then the source-logo attempt
        step(JobPriority.FEATURED_ARTWORK)
        assertEquals(View.VISIBLE, header().visibility)
        assertEquals(expected, header().program)
    }

    private fun readyChannel(preferences: ContentPreferences = enabled): ContentProgram {
        val candidate = program(200, source, null)
        content.catalog = ContentCatalog(
            watchNext = listOf(program(1, otherSource, WatchNextType.CONTINUE)),
            channels = listOf(ContentChannel(1, source, "Picks", listOf(candidate))),
        )
        artwork.images[checkNotNull(candidate.posterUri)] = bitmap()
        ready(preferences, candidate)
        return candidate
    }

    private fun assertNoHeaderSpace() {
        assertEquals(View.GONE, header().visibility)
        assertEquals(View.INVISIBLE, home.findViewById<View>(R.id.home_featured_artwork).visibility)
        assertNull(header().program)
        assertEquals(0, grid().top)
        assertEquals(body().height, grid().height)
        assertEquals(body().height, home.findViewById<View>(R.id.home_content_rows).top)
    }

    private fun assertLoadingHeaderSpace() {
        assertEquals(View.INVISIBLE, header().visibility)
        assertEquals(View.INVISIBLE, home.findViewById<View>(R.id.home_featured_artwork).visibility)
        assertNull(header().program)
        assertFalse(header().isFocusable)
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS, header().importantForAccessibility)
        assertTrue(header().headerHeight > 0)
        assertEquals(header().headerHeight, grid().top)
        assertEquals(body().height, header().headerHeight + grid().height)
    }

    private fun scrollFrame() {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        body().computeScroll()
        grid().computeScroll()
        ReflectionHelpers.callInstanceMethod<Unit>(body().viewTreeObserver, "dispatchOnScrollChanged")
        idle()
    }

    private fun settle() {
        repeat(3) {
            scrollFrame()
            jobs.runAll()
            idle()
        }
    }

    @Test
    fun `opening Apps cancels a pending Featured image and resumes it only on return`() {
        settings.save(enabled)
        start()
        step(JobPriority.CONTENT)
        assertEquals(listOf(JobPriority.FEATURED_ARTWORK), jobs.pendingPriorities())

        body().openGrid(grid().getChildAt(0), View.FOCUS_RIGHT)
        idle()
        assertEquals(0, jobs.pending)
        jobs.runAll()
        idle()
        assertTrue(artwork.requests.isEmpty())
        assertNull(header().program)

        body().closeGrid()
        idle()
        step(JobPriority.FEATURED_ARTWORK)
        step(JobPriority.FEATURED_ARTWORK)
        assertEquals(featured, header().program)
    }

    @Test
    fun `the hidden Featured slideshow neither rotates nor loads while Apps is open`() {
        val next = program(101, otherSource, WatchNextType.NEW)
        content.catalog = ContentCatalog(watchNext = listOf(featured, next))
        artwork.images[checkNotNull(next.posterUri)] = bitmap()
        sources.images[otherSource] = bitmap()
        ready()
        val requests = artwork.requests.size
        body().openGrid(grid().getChildAt(0), View.FOCUS_RIGHT)
        idle()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(30))
        body().computeScroll()
        jobs.runAll()
        idle()
        assertEquals(requests, artwork.requests.size)
        assertEquals(featured, header().program)
        assertEquals(0, jobs.pending)
        body().closeGrid()
        idle()
        assertEquals(featured, header().program)
    }

    @Test
    fun `default opt outs leave no featured space or image job at real startup`() {
        start()
        assertNoHeaderSpace()
        assertEquals(0, content.reads)
        assertEquals(0, content.listenerCount)
        assertEquals(listOf(JobPriority.CONTENT), jobs.pendingPriorities())
        assertTrue(artwork.retained.isEmpty())
        jobs.runAll()
        idle()
        assertEquals(listOf(emptySet<String>()), artwork.retained)
        assertEquals(0, jobs.pending)
        assertTrue(artwork.requests.isEmpty())
        assertTrue(sources.requests.isEmpty())
    }

    @Test
    fun `startup reserves Featured space so neither favorites line moves when captions arrive`() {
        settings.save(enabled)
        start()
        val originalBar = bounds(home.findViewById(R.id.home_top_bar))
        assertLoadingHeaderSpace()
        val originalGrid = bounds(grid())
        val originalTiles = (0 until grid().childCount).map { bounds(grid().getChildAt(it)) }
        val originalFocus = home.window.decorView.findFocus()
        fun assertFavoritesUnchanged() {
            assertEquals(originalGrid, bounds(grid()))
            assertEquals(originalTiles, (0 until grid().childCount).map { bounds(grid().getChildAt(it)) })
            assertSame(originalFocus, home.window.decorView.findFocus())
        }
        step(JobPriority.CONTENT)
        assertLoadingHeaderSpace()
        assertFavoritesUnchanged()
        step(JobPriority.FEATURED_ARTWORK)
        assertEquals(listOf(featured.posterUri), artwork.requests.map { it.uri })
        assertLoadingHeaderSpace()
        assertFavoritesUnchanged()
        assertEquals(listOf(JobPriority.FEATURED_ARTWORK), jobs.pendingPriorities())
        assertTrue(jobs.runNext())
        assertTrue("logo loaded but not delivered", sources.requests.isNotEmpty())
        assertLoadingHeaderSpace()
        idle()
        assertFavoritesUnchanged()
        assertEquals(View.VISIBLE, header().visibility)
        assertEquals(featured, header().program)
        val slide = header().getChildAt(header().childCount - 1)
        val logo = slide.findViewById<ImageView>(R.id.home_featured_logo)
        assertSame(sources.images[source], (logo.drawable as BitmapDrawable).bitmap)
        assertEquals(originalBar, bounds(home.findViewById(R.id.home_top_bar)))
        assertEquals(body().height, header().height)
        val rootArtwork = home.findViewById<FeaturedArtworkView>(R.id.home_featured_artwork)
        assertEquals(View.VISIBLE, rootArtwork.visibility)
        assertFalse(rootArtwork.isFocusable)
        assertEquals(0f, bounds(rootArtwork).top)
        assertEquals(bounds(body()).bottom, bounds(rootArtwork).bottom)
        assertEquals((rootArtwork.height * .8f).toInt(), header().artworkHeight)
        val request = artwork.requests.single()
        val requestedRatio = request.width.toDouble() / request.height
        val artworkRatio = header().artworkWidth.toDouble() / header().artworkHeight
        assertTrue("Decoding must fit artwork at 80 percent of the screen, not the body below the bar",
            kotlin.math.abs(requestedRatio - artworkRatio) < .01)
        assertEquals(header().headerHeight, grid().top)
        assertEquals(body().height, header().headerHeight + grid().height)
    }

    @Test
    fun `an empty catalog releases the loading caption space`() {
        content.catalog = ContentCatalog()
        settings.save(enabled)
        start()
        assertLoadingHeaderSpace()
        step(JobPriority.CONTENT)
        assertNoHeaderSpace()
        assertEquals(0, jobs.pending)
        assertTrue(artwork.requests.isEmpty())
    }

    @Test
    fun `opting out during the catalog read releases the caption space and cancels loading`() {
        settings.save(enabled)
        start()
        assertLoadingHeaderSpace()
        settings.save(ContentPreferences())
        idle()
        assertNoHeaderSpace()
        jobs.runAll()
        idle()
        assertNoHeaderSpace()
        assertEquals(0, content.reads)
        assertTrue(artwork.requests.isEmpty())
    }

    @Test
    fun `a failed published logo still waits for the source logo attempt before revealing the header`() {
        val branded = featured.copy(logoUri = "content://branding/missing")
        content.catalog = ContentCatalog(watchNext = listOf(branded))
        sources.images.clear()
        settings.save(enabled)
        start()
        step(JobPriority.CONTENT)
        step(JobPriority.FEATURED_ARTWORK)
        assertLoadingHeaderSpace()
        step(JobPriority.FEATURED_ARTWORK)
        assertEquals(listOf(branded.posterUri, branded.logoUri), artwork.requests.map { it.uri })
        assertLoadingHeaderSpace()
        step(JobPriority.FEATURED_ARTWORK)
        assertEquals(View.VISIBLE, header().visibility)
        assertEquals(branded, header().program)
        assertEquals(1, sources.requests.size)
        assertNull(header().findViewById<ImageView>(R.id.home_featured_logo).drawable)
    }

    /** Fill the row cap with another app, leaving NEW eligible only for the featured header. */
    private fun keepRowsIndependentOfFeatured() {
        val continuing = (1L..MAX_PROGRAMS_PER_ROW.toLong()).map {
            program(it, otherSource, WatchNextType.CONTINUE).copy(lastEngagementTime = 1_000)
        }
        content.catalog = ContentCatalog(watchNext = continuing + featured)
    }

    private fun assertClearsBeforeRead(preferences: ContentPreferences) {
        val previousRows = rows()
        assertEquals(1, previousRows.size)
        assertTrue(previousRows.single().cards.all { it.program.watchNextType == WatchNextType.CONTINUE })
        val reads = content.reads
        settings.save(preferences)
        // No main-looper delivery or provider job: an opt-out must clear synchronously.
        assertEquals(View.GONE, header().visibility)
        assertNull(header().program)
        assertEquals(reads, content.reads)
        assertSame("unchanged row takes HomeContent's render fast path", previousRows.single(), rows().single())
        idle()
        assertNoHeaderSpace()
        settle()
        assertNoHeaderSpace()
    }

    @Test
    fun `Featured filtering prunes its URI without losing eligible artwork outside the slideshow or visible rows`() {
        keepRowsIndependentOfFeatured()
        ready()
        val all = content.catalog.watchNext.map { checkNotNull(it.posterUri) }.toSet()
        assertEquals(listOf(all), artwork.retained)
        val previousRows = rows()
        settings.save(enabled.copy(watchNextTypes = WatchNextType.entries.toSet() - WatchNextType.NEW))
        assertEquals(View.GONE, header().visibility)
        assertSame(previousRows.single(), rows().single())
        assertEquals(listOf(all), artwork.retained)
        val reads = content.reads
        assertTrue(jobs.runNext())
        assertEquals("filter cleanup precedes the fresh provider read", reads, content.reads)
        assertEquals(all - checkNotNull(featured.posterUri), artwork.retained.last())
        settle()
        assertEquals(2, artwork.retained.size)
    }

    @Test
    fun `turning off NEW clears the header immediately even when the rendered rows are unchanged`() {
        keepRowsIndependentOfFeatured()
        ready()
        assertClearsBeforeRead(enabled.copy(watchNextTypes = WatchNextType.entries.toSet() - WatchNextType.NEW))
    }

    @Test
    fun `disabling the featured source clears immediately even when the rendered rows are unchanged`() {
        keepRowsIndependentOfFeatured()
        ready()
        assertClearsBeforeRead(enabled.copy(disabledWatchNextSources = setOf(source)))
    }

    @Test
    fun `hiding the featured app clears its header while preserving other sources content`() {
        keepRowsIndependentOfFeatured()
        ready()
        val row = rows().single().row
        arrangements.save(arrangements.read().copy(hidden = listOf(app("movies").launchable)))
        assertEquals(View.GONE, header().visibility)
        assertNull(header().program)
        assertEquals(row, rows().single().row)
        idle()
        assertNoHeaderSpace()
    }

    @Test
    fun `Watch Next master disable clears NEW then loads an eligible channel slide`() {
        val candidate = program(200, otherSource, null)
        content.catalog = content.catalog.copy(channels = listOf(ContentChannel(1, otherSource, "Series", listOf(candidate))))
        artwork.images[checkNotNull(candidate.posterUri)] = bitmap()
        ready()
        settings.save(enabled.copy(watchNextEnabled = false))
        assertEquals(View.INVISIBLE, header().visibility)
        assertNull(header().program)
        assertEquals(1, content.listenerCount)
        idle()
        assertLoadingHeaderSpace()
        settle()
        assertEquals(1, rows().size)
        assertEquals(candidate, rows().single().cards.single().program)
        assertEquals(View.VISIBLE, header().visibility)
        assertEquals(candidate, header().program)
        settings.save(ContentPreferences())
        assertEquals(View.GONE, header().visibility)
        assertNull(header().program)
        idle()
        assertNoHeaderSpace()
        assertEquals(0, content.listenerCount)
        assertEquals(listOf(JobPriority.CONTENT), jobs.pendingPriorities())
        jobs.runAll()
        idle()
        assertEquals(emptySet<String>(), artwork.retained.last())
        assertEquals(0, jobs.pending)
    }

    @Test
    fun `channels alone load a slideshow independently of Watch Next master type and source opt outs`() {
        val candidate = readyChannel(ContentPreferences(channelsEnabled = true, watchNextTypes = emptySet(),
            disabledWatchNextSources = setOf(source)))
        assertEquals(1, content.reads)
        assertEquals(1, content.listenerCount)
        assertEquals(1, rows().size)
        assertEquals(candidate, rows().single().cards.single().program)
        assertEquals(listOf(candidate.posterUri), artwork.requests.map { it.uri })
        assertEquals(listOf(source), sources.requests.map { it.packageName })
        assertFalse(header().hasFocus())
        focusHeaderFrom(grid().getChildAt(0))
        assertTrue(header().performClick())
        assertEquals(listOf(candidate), launcher.opened)
    }

    @Test
    fun `channel slides remain eligible with Watch Next on but NEW turned off`() {
        val candidate = readyChannel(enabled.copy(watchNextTypes = WatchNextType.entries.toSet() - WatchNextType.NEW))
        assertEquals(candidate, header().program)
        assertEquals(2, rows().size)
        assertEquals(WatchNextType.CONTINUE, rows().first().cards.single().program.watchNextType)
    }

    private fun assertChannelClearsBeforeRead(preferences: ContentPreferences) {
        readyChannel()
        val departed = grid().getChildAt(1)
        focusHeaderFrom(departed)
        val reads = content.reads
        settings.save(preferences)
        assertEquals(View.GONE, header().visibility)
        assertNull(header().program)
        assertEquals(reads, content.reads)
        assertSame(departed, home.window.decorView.findFocus())
        idle()
        assertNoHeaderSpace()
        settle()
        assertNoHeaderSpace()
        assertEquals(1, rows().size)
        assertEquals(WatchNextType.CONTINUE, rows().single().cards.single().program.watchNextType)
        assertEquals(0, jobs.pending)
    }

    @Test
    fun `turning off app channels clears their focused slide before a provider read`() {
        assertChannelClearsBeforeRead(enabled.copy(channelsEnabled = false))
    }

    @Test
    fun `disabling a channel source clears its focused slide before a provider read`() {
        assertChannelClearsBeforeRead(enabled.copy(disabledChannelSources = setOf(source)))
    }

    @Test
    fun `disabling an individual channel clears its focused slide before a provider read`() {
        assertChannelClearsBeforeRead(enabled.copy(channelOverrides = mapOf(ChannelId(source, 1) to false)))
    }

    @Test
    fun `removing a channel clears its focused slide as soon as the catalog is delivered`() {
        val candidate = readyChannel()
        val departed = grid().getChildAt(1)
        focusHeaderFrom(departed)
        content.catalog = content.catalog.copy(channels = emptyList())
        content.changed()
        assertEquals(candidate, header().program)
        step(JobPriority.CONTENT)
        assertNoHeaderSpace()
        assertSame(departed, home.window.decorView.findFocus())
        settle()
        assertNoHeaderSpace()
        assertEquals(0, jobs.pending)
        assertEquals(1, rows().size)
    }

    @Test
    fun `a new Watch Next episode excludes its shows channel slide even when content rows do not change`() {
        keepRowsIndependentOfFeatured()
        val candidate = program(200, source, null).copy(title = "A series", episodeTitle = "First episode", episodeNumber = "1",
            contentId = "episode-1")
        val continuing = content.catalog.watchNext.filter { it.watchNextType == WatchNextType.CONTINUE }
        content.catalog = ContentCatalog(watchNext = continuing,
            channels = listOf(ContentChannel(1, source, "Series", listOf(candidate))))
        artwork.images[checkNotNull(candidate.posterUri)] = bitmap()
        ready(expected = candidate)
        val previousRows = rows()
        assertEquals(2, previousRows.size)
        val nextEpisode = program(300, source, WatchNextType.NEXT).copy(title = candidate.title,
            episodeTitle = "Second episode", episodeNumber = "2", contentId = "episode-2")
        content.catalog = content.catalog.copy(watchNext = continuing + nextEpisode)
        content.changed()
        assertEquals(candidate, header().program)
        step(JobPriority.CONTENT)
        assertNoHeaderSpace()
        for (index in previousRows.indices) assertSame(previousRows[index], rows()[index])
        settle()
        assertNoHeaderSpace()
        assertEquals(0, jobs.pending)
        content.catalog = content.catalog.copy(watchNext = continuing)
        content.changed()
        step(JobPriority.CONTENT)
        step(JobPriority.FEATURED_ARTWORK)
        step(JobPriority.FEATURED_ARTWORK)
        assertEquals(candidate, header().program)
    }

    @Test
    fun `onStop discards an already posted poster and requires fresh content on restart`() {
        settings.save(enabled)
        start()
        step(JobPriority.CONTENT)
        assertTrue(jobs.runNext()) // poster result queued on main, not delivered
        stop()
        idle()
        assertNoHeaderSpace()
        assertEquals(0, jobs.pending)
        assertTrue(sources.requests.isEmpty())
        content.availability = com.luncher.domain.content.ContentAccess.PERMISSION_REQUIRED
        checkNotNull(controller).restart().start().resume()
        stopped = false
        settle()
        assertNoHeaderSpace()
        assertEquals("no cached candidates before access is checked", 1, artwork.requests.size)
    }

    @Test
    fun `onStop discards an already posted logo and cannot reveal the complete late slide`() {
        settings.save(enabled)
        start()
        step(JobPriority.CONTENT)
        step(JobPriority.FEATURED_ARTWORK)
        assertTrue(jobs.runNext()) // logo has posted a complete result
        stop()
        idle()
        assertNoHeaderSpace()
        assertEquals(0, jobs.pending)
        assertEquals(0, content.listenerCount)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(20))
        assertEquals(View.GONE, header().visibility)
        assertEquals(0, jobs.pending)
    }

    @Test
    fun `stopping during a running poster cancels it and ignores its late bitmap`() {
        settings.save(enabled)
        start()
        step(JobPriority.CONTENT)
        duringPoster = { cancelled ->
            assertFalse(cancelled())
            stop()
            assertTrue(cancelled())
        }
        step(JobPriority.FEATURED_ARTWORK)
        assertNoHeaderSpace()
        assertTrue(sources.requests.isEmpty())
        assertEquals(0, jobs.pending)
    }

    @Test
    fun `stopping during a running source logo cancels it and ignores its late bitmap`() {
        settings.save(enabled)
        start()
        step(JobPriority.CONTENT)
        step(JobPriority.FEATURED_ARTWORK)
        duringLogo = { cancelled ->
            assertFalse(cancelled())
            stop()
            assertTrue(cancelled())
        }
        step(JobPriority.FEATURED_ARTWORK)
        assertNoHeaderSpace()
        assertEquals(0, jobs.pending)
    }

    @Test
    @Suppress("DEPRECATION") // Exercise the activity's Back entry point as well as focus search.
    fun `the ready header is focusable without taking focus and favorites and content round trips keep their tile`() {
        content.catalog = content.catalog.copy(channels = listOf(ContentChannel(1, otherSource, "Series",
            listOf(program(200, otherSource, WatchNextType.CONTINUE).copy(watchNextType = null)))))
        ready()
        val bar = home.findViewById<View>(R.id.home_top_bar)
        val originalBar = bounds(bar)
        val height = minOf((220 * home.resources.displayMetrics.density).toInt(), (body().height * .4f).toInt())
        assertEquals(height, header().headerHeight)
        assertEquals(body().height, header().height)
        assertEquals(0, header().top)
        assertEquals(header().headerHeight, grid().top)
        assertEquals(body().height, grid().bottom)
        assertEquals(body().height, home.findViewById<View>(R.id.home_content_rows).top)
        assertTrue(header().hasFocusable())
        assertTrue(header().isClickable)
        assertFalse(header().hasFocus())
        val focusables = ArrayList<View>()
        header().addFocusables(focusables, View.FOCUS_DOWN, View.FOCUSABLES_ALL)
        assertEquals(listOf(header()), focusables)
        val gear = home.findViewById<View>(R.id.home_settings)
        val firstTile = grid().getChildAt(0)
        assertTrue(firstTile.requestFocusFromTouch())
        assertSame(header(), firstTile.focusSearch(View.FOCUS_UP))
        assertTrue(header().requestFocus())
        assertSame(firstTile, header().focusSearch(View.FOCUS_DOWN))
        assertSame(gear, header().focusSearch(View.FOCUS_UP))
        gear.requestFocus()
        assertSame(grid(), checkNotNull(gear.focusSearch(View.FOCUS_DOWN)).parent)
        val lastTile = grid().getChildAt(grid().childCount - 1)
        lastTile.requestFocus()
        settle()
        val first = rows().first().cards.first()
        assertSame(first, lastTile.focusSearch(View.FOCUS_DOWN))
        first.requestFocus()
        settle()
        assertTrue(body().scrollY > 0)
        val second = rows()[1].cards.first()
        assertSame(second, first.focusSearch(View.FOCUS_DOWN))
        second.requestFocus()
        settle()
        assertSame(first, second.focusSearch(View.FOCUS_UP))
        first.requestFocus()
        assertSame(lastTile, first.focusSearch(View.FOCUS_UP))
        checkNotNull(first.focusSearch(View.FOCUS_UP)).requestFocus()
        settle()
        assertSame(lastTile, home.window.decorView.findFocus())
        assertEquals(0, body().scrollY)
        assertEquals(originalBar, bounds(bar))
        assertEquals(View.VISIBLE, header().visibility)

        val opened = checkNotNull(lastTile.focusSearch(View.FOCUS_RIGHT))
        opened.requestFocus()
        settle()
        val apps = home.findViewById<AppTilesView>(R.id.home_apps)
        assertTrue(body().gridOpen)
        assertSame(apps, opened.parent)
        assertEquals(0, apps.top)
        assertEquals(body().height, apps.height)
        assertEquals(View.INVISIBLE, header().visibility)
        assertEquals(View.INVISIBLE, home.findViewById<View>(R.id.home_content_rows).visibility)
        assertFalse(header().requestFocus())
        assertFalse(first.requestFocus())
        assertNull(apps.aboveGrid?.invoke(apps.getChildAt(0)))
        assertNull(apps.belowGrid?.invoke(apps.getChildAt(apps.childCount - 1)))
        assertSame(gear, apps.getChildAt(0).focusSearch(View.FOCUS_UP))
        assertSame(apps.getChildAt(apps.childCount - 1), apps.getChildAt(apps.childCount - 1).focusSearch(View.FOCUS_DOWN))
        home.onBackPressed()
        settle()
        assertFalse(body().gridOpen)
        assertSame(lastTile, home.window.decorView.findFocus())
        assertEquals(View.VISIBLE, header().visibility)
        assertEquals(originalBar, bounds(bar))
    }

    private fun anotherFeatured(): ContentProgram {
        val next = program(101, source, WatchNextType.NEW)
        content.catalog = content.catalog.copy(watchNext = listOf(featured, next))
        artwork.images[checkNotNull(next.posterUri)] = bitmap()
        return next
    }

    private fun focusHeaderFrom(tile: View) {
        assertTrue(tile.requestFocusFromTouch())
        assertSame(header(), tile.focusSearch(View.FOCUS_UP))
        assertTrue(header().requestFocus())
        assertSame(header(), home.window.decorView.findFocus())
    }

    @Test
    fun `manual featured selections update the shown program and activation without leaving the header`() {
        val next = anotherFeatured()
        ready()
        focusHeaderFrom(grid().getChildAt(0))
        for ((key, expected) in listOf(KeyEvent.KEYCODE_DPAD_RIGHT to next, KeyEvent.KEYCODE_DPAD_LEFT to featured)) {
            assertTrue(header().dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key)))
            assertTrue(header().dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key)))
            step(JobPriority.FEATURED_ARTWORK)
            step(JobPriority.FEATURED_ARTWORK)
            assertEquals(expected, header().program)
            assertEquals("Movies, ${expected.title}", header().contentDescription)
            assertSame(header(), home.window.decorView.findFocus())
            assertTrue(header().performClick())
        }
        assertEquals(listOf(next, featured), launcher.opened)
    }

    @Test
    fun `focus pauses automatic rotation and returning to the grid starts a full ten seconds`() {
        val next = anotherFeatured()
        ready()
        settle()
        // Initial layout needs frames; pause only once the real activity is laid out.
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(10))
        val departed = grid().getChildAt(0)
        focusHeaderFrom(departed)
        val requests = artwork.requests.size
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(30))
        assertEquals(featured, header().program)
        assertEquals(requests, artwork.requests.size)
        assertEquals(0, jobs.pending)
        assertSame(header(), home.window.decorView.findFocus())

        assertSame(departed, header().focusSearch(View.FOCUS_DOWN))
        assertTrue(departed.requestFocus())
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(9_999))
        assertEquals(featured, header().program)
        assertEquals(0, jobs.pending)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1))
        step(JobPriority.FEATURED_ARTWORK)
        step(JobPriority.FEATURED_ARTWORK)
        assertEquals(next, header().program)
        assertSame(departed, home.window.decorView.findFocus())
    }

    @Test
    fun `refreshing apps while the header is focused keeps its focus and departed app`() {
        ready()
        val departed = grid().getChildAt(1) as AppTileView
        focusHeaderFrom(departed)
        installed.apps = installed.apps + app("another")
        settle()
        assertSame(header(), home.window.decorView.findFocus())
        assertEquals(featured, header().program)
        val returned = header().focusSearch(View.FOCUS_DOWN) as AppTileView
        assertEquals(departed.app.launchable, returned.app.launchable)
        assertTrue(returned.requestFocus())
        assertEquals(0, body().scrollY)
    }

    @Test
    fun `filtering a focused header returns to the departed tile even when content rows do not change`() {
        keepRowsIndependentOfFeatured()
        ready()
        val departed = grid().getChildAt(1)
        val row = rows().single()
        focusHeaderFrom(departed)
        settings.save(enabled.copy(watchNextTypes = WatchNextType.entries.toSet() - WatchNextType.NEW))
        assertSame(departed, home.window.decorView.findFocus())
        assertSame(row, rows().single())
        idle()
        assertNoHeaderSpace()
        settle()
        assertSame(departed, home.window.decorView.findFocus())
        assertEquals(0, body().scrollY)
    }

    @Test
    fun `filtering a focused header after its departed app was removed returns to a remaining grid tile`() {
        ready()
        val departed = grid().getChildAt(1) as AppTileView
        focusHeaderFrom(departed)
        installed.apps = installed.apps.filterNot { it.launchable == departed.app.launchable }
        settle()
        assertSame(header(), home.window.decorView.findFocus())
        settings.save(enabled.copy(disabledWatchNextSources = setOf(source)))
        idle()
        assertNoHeaderSpace()
        val focused = home.window.decorView.findFocus() as AppTileView
        assertSame(grid(), focused.parent)
        assertTrue(focused.app.launchable != departed.app.launchable)
        assertEquals(0, body().scrollY)
    }
}
