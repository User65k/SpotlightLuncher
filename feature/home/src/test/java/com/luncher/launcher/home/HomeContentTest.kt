package com.luncher.launcher.home

import android.graphics.Rect
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.luncher.domain.apps.AppImages
import com.luncher.domain.apps.Banner
import com.luncher.domain.apps.FakeAppArrangements
import com.luncher.domain.apps.FakeInstalledApps
import com.luncher.domain.apps.FakeInstalledApps.Companion.app
import com.luncher.domain.apps.HomeApp
import com.luncher.domain.content.ChannelId
import com.luncher.domain.content.ContentAccess
import com.luncher.domain.content.ContentArtwork
import com.luncher.domain.content.ContentCatalog
import com.luncher.domain.content.ContentChannel
import com.luncher.domain.content.ContentLauncher
import com.luncher.domain.content.ContentPreferences
import com.luncher.domain.content.ContentProgram
import com.luncher.domain.content.FakeContentArtwork
import com.luncher.domain.content.FakeContentSettings
import com.luncher.domain.content.FakeTvContent
import com.luncher.domain.content.TvContent
import com.luncher.domain.content.WatchNextType
import com.luncher.domain.content.dismissal
import com.luncher.domain.jobs.JobPriority
import com.luncher.domain.jobs.ManualJobs
import com.luncher.launcher.apps.BannerImages
import com.luncher.launcher.testing.TV_1080P
import com.luncher.launcher.testing.focusFrontWindow
import com.luncher.launcher.ui.MenuDialog
import com.luncher.launcher.ui.R as UiR
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowToast
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.util.ReflectionHelpers
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = TV_1080P)
class HomeContentTest {
    private val settings = FakeContentSettings()
    private val content = FakeTvContent()
    private val jobs = ManualJobs()
    private val installed = FakeInstalledApps((1..12).map { app("app%02d".format(it)) } + app("movies"))
    private val arrangements = FakeAppArrangements()
    private val source = app("movies").launchable.packageName
    private var catalog = ContentCatalog(
        watchNext = listOf(program(1), program(2), program(3)),
        channels = listOf(ContentChannel(1, source, "Films", listOf(program(4), program(5)))),
    )
    private var access = ContentAccess.AVAILABLE
    private var reads = 0
    private var providerRefreshes = 0
    private var postRefreshNotification = false
    private var accessAfterRefresh: ContentAccess? = null
    private val listeners = mutableListOf<() -> Unit>()
    private val loaded = mutableListOf<String>()
    private val artwork = mutableMapOf<String, Bitmap>()
    private val artworkCache = FakeContentArtwork(artwork)
    private var duringRetention: ((() -> Boolean) -> Unit)? = null
    private var duringRead: ((() -> Boolean) -> Unit)? = null
    private var duringArtwork: ((() -> Boolean) -> Unit)? = null
    private var opened: ContentProgram? = null
    private var opens = true
    private val placeholders = mutableListOf<Triple<String, Int, Int>>()
    private var gridDraws = 0
    private lateinit var home: HomeActivity

    private fun program(id: Long) = ContentProgram(id, source, "Program $id", "intent:$id",
        watchNextType = WatchNextType.CONTINUE)

    @Before
    fun usePorts() {
        val application = RuntimeEnvironment.getApplication() as HomeTestApplication
        application.graph = object : TestHomeGraph(application) {
            override val installedApps = installed
            override val appArrangements = arrangements
            override val jobs = this@HomeContentTest.jobs
            override val contentSettings = settings
            // Decorate the shared fake to check the job boundary and observe lifecycle registration.
            override val tvContent = object : TvContent by content {
                override fun access() = access
                override fun refresh() {
                    assertSame("access refreshes run on main", Looper.getMainLooper(), Looper.myLooper())
                    assertFalse("access refreshes are not catalog jobs", jobs.running)
                    assertTrue("subscribe before checking access", listeners.isNotEmpty())
                    providerRefreshes++
                    accessAfterRefresh?.let { access = it }
                    if (postRefreshNotification) Handler(Looper.getMainLooper()).post { notifyContent() }
                    else notifyContent()
                }
                override fun read(stopped: () -> Boolean): ContentCatalog {
                    assertTrue("provider reads must be jobs", jobs.running)
                    reads++
                    duringRead?.invoke(stopped)
                    return catalog
                }
                override fun addListener(listener: () -> Unit) {
                    listeners += listener
                    content.addListener(listener)
                }
                override fun removeListener(listener: () -> Unit) {
                    listeners -= listener
                    content.removeListener(listener)
                }
            }
            override val contentArtwork = object : ContentArtwork<Bitmap> {
                override fun load(uri: String, width: Int, height: Int, stopped: () -> Boolean): Bitmap? {
                    assertTrue("decodes must be jobs", jobs.running)
                    assertTrue(width in 1..2_048 && height in 1..2_048 && width.toLong() * height <= 1_048_576)
                    loaded += uri
                    duringArtwork?.invoke(stopped)
                    return artwork[uri]
                }
                override fun retain(uris: Set<String>, stopped: () -> Boolean) {
                    assertTrue("cache retention must be a job", jobs.running)
                    duringRetention?.invoke(stopped)
                    artworkCache.retain(uris, stopped)
                }
            }
            override val contentLauncher = object : ContentLauncher {
                override fun open(program: ContentProgram): Boolean {
                    opened = program
                    return opens
                }
            }
            override val appImages = object : AppImages<Bitmap> {
                private val images = BannerImages(application)
                override fun render(app: HomeApp, banner: Banner.Own, width: Int, height: Int): Bitmap {
                    gridDraws++
                    return images.render(app, banner, width, height)
                }
            }
            override val appBanners = object : AppImages<Bitmap> {
                private val images = BannerImages(application)
                override fun render(app: HomeApp, banner: Banner.Own, width: Int, height: Int): Bitmap {
                    placeholders += Triple(app.launchable.packageName, width, height)
                    return images.render(app, banner, width, height)
                }
            }
        }
    }

    @After
    fun resumeFrames() {
        ShadowChoreographer.setPaused(false)
    }

    private fun pauseFrames() {
        // Otherwise idle drains Choreographer's future frames and finishes the whole slide.
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
    }

    private fun advanceSlide(frames: Int) {
        repeat(frames) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
            home.body().computeScroll()
        }
    }

    private fun layoutContentSlide() {
        // Paused frames need the layout phase before the pre-draw that starts the row slide.
        val body = home.body()
        body.measure(View.MeasureSpec.makeMeasureSpec(body.width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(body.height, View.MeasureSpec.EXACTLY))
        body.layout(body.left, body.top, body.right, body.bottom)
        body.viewTreeObserver.dispatchOnPreDraw()
    }

    private fun start(): org.robolectric.android.controller.ActivityController<HomeActivity> {
        val favorites = installed.apps.sortedBy { it.label }.map { it.launchable }
        arrangements.arrangement = arrangements.read().copy(favorites = favorites.take(5), secondFavorites = favorites.drop(5))
        val controller = Robolectric.buildActivity(HomeActivity::class.java).setup()
        home = controller.get()
        // The existing wallpaper and tile stores each queue their first-start cleanup. Drain
        // only those higher priorities, leaving every content read for the test to run itself.
        repeat(jobs.pending) {
            if (jobs.pendingPriorities().any { priority -> priority > JobPriority.CONTENT }) jobs.runNext()
        }
        return controller
    }
    private fun enable() = settings.save(ContentPreferences(watchNextEnabled = true, channelsEnabled = true))
    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
    private fun scrollFrame() {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        // Robolectric advances time, but doesn't draw the frame that applies a Scroller's offset.
        home.body().computeScroll()
        home.grid().computeScroll()
        // ViewRootImpl normally delivers the tree's scroll notification during that traversal.
        ReflectionHelpers.callInstanceMethod<Unit>(home.body().viewTreeObserver, "dispatchOnScrollChanged")
        idle()
    }
    private fun settle() {
        repeat(4) {
            scrollFrame()
            jobs.runAll()
            idle()
        }
    }
    private fun HomeActivity.rows(): List<ContentRowView> {
        val rows = findViewById<LinearLayout>(R.id.home_content_rows)
        return (0 until rows.childCount).map { rows.getChildAt(it) as ContentRowView }
    }
    private fun HomeActivity.grid() = findViewById<AppTilesView>(R.id.home_favorites)
    private fun HomeActivity.body() = findViewById<HomeBody>(R.id.home_body)
    private fun ContentCardView.bitmap(): Bitmap? = (findViewById<ImageView>(R.id.home_content_artwork).drawable as? BitmapDrawable)?.bitmap
    private fun notifyContent() = listeners.toList().forEach { it() }
    private fun useManyRows() {
        catalog = ContentCatalog(
            watchNext = (1L..20L).map(::program),
            channels = (1L..3L).map { ContentChannel(it, source, "Channel $it", listOf(program(20 + it))) },
        )
    }

    private fun removeAction(menu: MenuDialog): View = menu.findViewById<ViewGroup>(UiR.id.dialog_entries).getChildAt(0)

    private fun press(keyCode: Int) {
        home.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        home.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
        idle()
    }

    @Test
    fun `first enabled start waits for the delivered catalog before queuing any cache cleanup`() {
        val uri = "content://posters/current"
        catalog = ContentCatalog(watchNext = listOf(program(1).copy(posterUri = uri)))
        enable()
        val controller = start()
        assertEquals(listOf(JobPriority.CONTENT), jobs.pendingPriorities())
        assertTrue(artworkCache.retained.isEmpty())
        assertTrue(jobs.runNext())
        assertTrue("a read not yet delivered is not a current catalog", artworkCache.retained.isEmpty())
        assertEquals(0, jobs.pending)
        idle()
        assertTrue("delivery only queues the disk work", artworkCache.retained.isEmpty())
        assertEquals(listOf(JobPriority.CONTENT), jobs.pendingPriorities())
        assertTrue(jobs.runNext())
        idle()
        assertEquals(listOf(setOf(uri)), artworkCache.retained)
        controller.pause().stop().destroy()
    }

    @Test
    fun `restart never prunes against retained metadata before the fresh read completes`() {
        val previous = "content://posters/previous"
        val current = "content://posters/current"
        catalog = ContentCatalog(watchNext = listOf(program(1).copy(posterUri = previous)))
        enable()
        val controller = start()
        settle()
        assertEquals(listOf(setOf(previous)), artworkCache.retained)
        controller.pause().stop()
        catalog = ContentCatalog(watchNext = listOf(program(2).copy(posterUri = current)))
        settings.save(settings.read().copy(watchNextTypes = setOf(WatchNextType.CONTINUE)))
        assertEquals(0, jobs.pending)
        controller.restart().start().resume()
        assertEquals(listOf(JobPriority.CONTENT), jobs.pendingPriorities())
        assertEquals(listOf(setOf(previous)), artworkCache.retained)
        assertTrue(jobs.runNext())
        assertEquals(listOf(setOf(previous)), artworkCache.retained)
        idle()
        assertEquals(listOf(setOf(previous)), artworkCache.retained)
        assertTrue(jobs.runNext())
        idle()
        assertEquals(listOf(setOf(previous), setOf(current)), artworkCache.retained)
        controller.pause().stop().restart().start().resume()
        settle()
        assertEquals("an unchanged fresh catalog needs no repeated sweep", listOf(setOf(previous), setOf(current)), artworkCache.retained)
        controller.pause().stop().destroy()
    }

    @Test
    fun `disabling both feeds while stopped cleans the cache on return even without a loaded catalog`() {
        enable()
        val controller = start()
        controller.pause().stop()
        settings.save(ContentPreferences())
        idle()
        assertTrue(artworkCache.retained.isEmpty())
        assertEquals(0, jobs.pending)
        assertEquals(0, reads)
        controller.restart().start().resume()
        assertEquals(listOf(JobPriority.CONTENT), jobs.pendingPriorities())
        assertEquals(0, reads)
        assertTrue(listeners.isEmpty())
        jobs.runAll()
        idle()
        assertEquals(listOf(emptySet<String>()), artworkCache.retained)
        assertEquals(0, reads)
        controller.pause().stop().destroy()
    }

    @Test
    fun `fresh empty listings and provider disappearance each remove obsolete cached artwork`() {
        val uri = "content://posters/current"
        catalog = ContentCatalog(watchNext = listOf(program(1).copy(posterUri = uri)))
        enable()
        val controller = start()
        settle()
        catalog = ContentCatalog()
        notifyContent()
        settle()
        assertEquals(listOf(setOf(uri), emptySet<String>()), artworkCache.retained)
        catalog = ContentCatalog(watchNext = listOf(program(1).copy(posterUri = uri)))
        notifyContent()
        settle()
        val previousReads = reads
        access = ContentAccess.UNAVAILABLE
        notifyContent()
        assertEquals(previousReads, reads)
        assertEquals(setOf(uri), artworkCache.retained.last())
        assertEquals(listOf(JobPriority.CONTENT), jobs.pendingPriorities())
        jobs.runAll()
        idle()
        assertEquals(listOf(setOf(uri), emptySet<String>(), setOf(uri), emptySet<String>()), artworkCache.retained)
        assertEquals(previousReads, reads)
        controller.pause().stop().destroy()
    }

    @Test
    fun `provider recovery cancels a queued empty cleanup until its new catalog is current`() {
        val uri = "content://posters/current"
        val next = "content://posters/new"
        catalog = ContentCatalog(watchNext = listOf(program(1).copy(posterUri = uri)))
        enable()
        val controller = start()
        settle()
        access = ContentAccess.UNAVAILABLE
        notifyContent()
        assertEquals(listOf(JobPriority.CONTENT), jobs.pendingPriorities())
        access = ContentAccess.AVAILABLE
        catalog = catalog.copy(watchNext = catalog.watchNext + program(2).copy(posterUri = next))
        notifyContent()
        assertEquals(listOf(JobPriority.CONTENT), jobs.pendingPriorities())
        assertEquals(listOf(setOf(uri)), artworkCache.retained)
        settle()
        assertEquals(listOf(setOf(uri), setOf(uri, next)), artworkCache.retained)
        controller.pause().stop().destroy()
    }

    @Test
    fun `filters prune before the next provider read and keep artwork shared by another enabled channel`() {
        val shared = "content://posters/shared"
        val watch = program(1).copy(posterUri = shared, thumbnailUri = "content://thumbnails/watch", logoUri = "content://logos/watch")
        val first = program(2).copy(watchNextType = null, posterUri = shared, thumbnailUri = "content://thumbnails/first")
        val second = program(3).copy(watchNextType = null, posterUri = shared, logoUri = "content://logos/second")
        catalog = ContentCatalog(listOf(watch), listOf(ContentChannel(1, source, "First", listOf(first)),
            ContentChannel(2, source, "Second", listOf(second))))
        enable()
        val controller = start()
        settle()
        assertEquals(setOf(shared, watch.thumbnailUri, watch.logoUri, first.thumbnailUri, second.logoUri), artworkCache.retained.single())
        val previousReads = reads
        settings.save(settings.read().copy(watchNextEnabled = false, channelOverrides = mapOf(ChannelId(source, 1) to false)))
        assertEquals(previousReads, reads)
        assertEquals(1, artworkCache.retained.size)
        assertTrue(jobs.runNext())
        assertEquals("cleanup goes before the queued provider read", previousReads, reads)
        assertEquals(setOf(shared, second.logoUri), artworkCache.retained.last())
        settle()
        val retained = artworkCache.retained.toList()
        settings.save(settings.read().copy(channelOrder = listOf(ChannelId(source, 2), ChannelId(source, 1))))
        settle()
        assertEquals("row ordering does not change retained artwork", retained, artworkCache.retained)
        settings.save(settings.read().copy(dismissedPrograms = setOf(second.dismissal())))
        assertTrue(jobs.runNext())
        assertEquals(emptySet<String>(), artworkCache.retained.last())
        settle()
        controller.pause().stop().destroy()
    }

    @Test
    fun `retention covers every eligible poster thumbnail and logo beyond row card and Featured limits`() {
        val watch = (1L..25L).map { program(it).copy(posterUri = "content://watch/$it", thumbnailUri = "content://thumb/$it") }
        val channels = (1L..15L).map { channel ->
            ContentChannel(channel, source, "Channel $channel", (1L..25L).map { index ->
                program(channel * 100 + index).copy(watchNextType = null,
                    posterUri = "content://channel/$channel/$index", logoUri = "content://logos/$channel")
            })
        }
        catalog = ContentCatalog(watch, channels)
        enable()
        val controller = start()
        assertTrue(jobs.runNext())
        idle()
        assertTrue(jobs.runNext())
        idle()
        val expected = watch.flatMap { listOf(it.posterUri!!, it.thumbnailUri!!) }.toSet() +
            channels.flatMap { it.programs.flatMap { program -> listOf(program.posterUri!!, program.logoUri!!) } }.toSet()
        assertEquals(expected, artworkCache.retained.single())
        assertTrue(home.rows().size < channels.size)
        assertTrue(home.rows().all { it.cards.size < 25 })
        assertTrue("cache retention itself never prefetches", loaded.isEmpty())
        controller.pause().stop().destroy()
    }

    @Test
    fun `offscreen cards grid transitions layouts and stopping do not prune eligible artwork`() {
        val uri = "content://posters/current"
        catalog = ContentCatalog(watchNext = listOf(program(1).copy(posterUri = uri)))
        enable()
        val controller = start()
        settle()
        val retained = artworkCache.retained.toList()
        home.rows().first().cards.first().requestFocusFromTouch()
        settle()
        home.grid().getChildAt(0).requestFocus()
        settle()
        home.body().openGrid(home.grid().getChildAt(0), View.FOCUS_RIGHT)
        settle()
        home.body().closeGrid()
        settle()
        installed.apps += app("new")
        settle()
        repeat(3) { home.body().requestLayout(); scrollFrame() }
        assertEquals(retained, artworkCache.retained)
        assertTrue(jobs.pendingPriorities().none { it == JobPriority.CONTENT })
        controller.pause().stop()
        jobs.runAll()
        idle()
        assertEquals(retained, artworkCache.retained)
        assertEquals(0, jobs.pending)
        controller.destroy()
    }

    @Test
    fun `hiding a publisher prunes from the current catalog without another provider read`() {
        val uri = "content://posters/current"
        catalog = ContentCatalog(watchNext = listOf(program(1).copy(posterUri = uri)))
        enable()
        val controller = start()
        settle()
        val previousReads = reads
        arrangements.save(arrangements.read().copy(hidden = listOf(app("movies").launchable)))
        assertEquals(setOf(uri), artworkCache.retained.last())
        settle()
        assertEquals(previousReads, reads)
        assertEquals(emptySet<String>(), artworkCache.retained.last())
        controller.pause().stop().destroy()
    }

    @Test
    fun `re-enabling feeds cancels a queued empty cleanup before its first catalog loads`() {
        val uri = "content://posters/current"
        catalog = ContentCatalog(watchNext = listOf(program(1).copy(posterUri = uri)))
        val controller = start()
        assertEquals(listOf(JobPriority.CONTENT), jobs.pendingPriorities())
        enable()
        assertEquals(listOf(JobPriority.CONTENT), jobs.pendingPriorities())
        assertTrue(artworkCache.retained.isEmpty())
        settle()
        assertEquals(listOf(setOf(uri)), artworkCache.retained)
        settings.save(ContentPreferences())
        enable()
        settle()
        assertEquals(listOf(setOf(uri), setOf(uri)), artworkCache.retained)
        controller.pause().stop().destroy()
    }

    @Test
    fun `stopping cancels queued cache cleanup and retries it only after a fresh catalog on return`() {
        val uri = "content://posters/current"
        catalog = ContentCatalog(watchNext = listOf(program(1).copy(posterUri = uri)))
        enable()
        val controller = start()
        assertTrue(jobs.runNext())
        idle()
        assertEquals(listOf(JobPriority.CONTENT), jobs.pendingPriorities())
        controller.pause().stop()
        jobs.runAll()
        idle()
        assertTrue(artworkCache.retained.isEmpty())
        controller.restart().start().resume()
        assertEquals(listOf(JobPriority.CONTENT), jobs.pendingPriorities())
        assertTrue(artworkCache.retained.isEmpty())
        settle()
        assertEquals(listOf(setOf(uri)), artworkCache.retained)
        controller.pause().stop().destroy()
    }

    @Test
    fun `a running cache cleanup sees stop and cannot clear artwork after the screen closes`() {
        val uri = "content://posters/current"
        catalog = ContentCatalog(watchNext = listOf(program(1).copy(posterUri = uri)))
        enable()
        val controller = start()
        assertTrue(jobs.runNext())
        idle()
        duringRetention = { stopped ->
            assertFalse(stopped())
            controller.pause().stop()
            assertTrue(stopped())
        }
        assertTrue(jobs.runNext())
        idle()
        assertTrue(artworkCache.retained.isEmpty())
        assertEquals(0, jobs.pending)
        duringRetention = null
        controller.restart().start().resume()
        settle()
        assertEquals(listOf(setOf(uri)), artworkCache.retained)
        controller.pause().stop().destroy()
    }

    @Test
    fun `channel moves persist skip unshown rows and keep the held first card across refreshes`() {
        useManyRows()
        enable()
        val absent = ChannelId(source, 99)
        val channels = (1L..3L).map { ChannelId(source, it) }
        settings.save(settings.read().copy(channelOrder = listOf(channels[0], absent, channels[1], channels[2])))
        val controller = start()
        settle()
        home.rows()[1].cards.first().requestFocusFromTouch()
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        assertTrue(home.rows()[1].reordering)
        val saves = settings.saves
        press(KeyEvent.KEYCODE_DPAD_UP)
        assertEquals(saves, settings.saves)
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals(listOf(channels[1], absent, channels[0], channels[2]), settings.read().channelOrder)
        assertEquals(listOf(null, channels[1], channels[0], channels[2]), home.rows().map { it.row.channel })
        assertTrue(home.rows()[2].reordering)
        assertTrue(home.rows()[2].cards.first().isFocused)
        catalog = catalog.copy(channels = catalog.channels.map {
            it.copy(title = "Updated ${it.title}", programs = if (it.id == 1L)
                listOf(program(99).copy(weight = 100)) + it.programs else it.programs)
        })
        notifyContent()
        settle()
        assertTrue(home.rows()[2].reordering)
        assertEquals(99L, home.rows()[2].cards.first().program.id)
        assertTrue(home.rows()[2].cards.first().isFocused)
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertTrue(home.rows().none { it.reordering })
        assertTrue(home.rows()[2].cards.first().isFocused)
        assertNull(opened)
        controller.pause().stop().destroy()
    }

    @Test
    fun `title focus changes preserve the normal smooth scroll into between and out of content rows`() {
        useManyRows()
        enable()
        val controller = start()
        settle()
        focusFrontWindow()
        val body = home.body()
        val first = home.rows()[0].cards.first()
        val second = home.rows()[2].cards.first()
        val favorite = home.grid().getChildAt(0)
        pauseFrames()
        for (next in listOf(first, second, first, favorite)) {
            val from = body.scrollY
            next.requestFocusFromTouch()
            if (next is ContentCardView) {
                assertTrue("exercise the focused-window marquee", next.findViewById<TextView>(R.id.home_content_title).isSelected)
            }
            assertFalse("changing title mode must not request the body's layout", body.isLayoutRequested)
            idle()
            layoutContentSlide()
            assertEquals("focus must not jump to the scroll target", from, body.scrollY)
            advanceSlide(6)
            val middle = body.scrollY
            settle()
            val to = body.scrollY
            assertTrue("scroll must have advanced partway from $from to $to, was $middle",
                middle in (minOf(from, to) + 1) until maxOf(from, to))
        }
        controller.pause().stop().destroy()
    }

    @Test
    fun `channel reordering slides the existing rows without replacing their cards or artwork`() {
        useManyRows()
        catalog = catalog.copy(
            // Its Watch Next copy excludes this poster from Featured's larger image requests.
            watchNext = catalog.watchNext.map { if (it.id == 1L) it.copy(contentId = "held") else it },
            channels = catalog.channels.map {
                if (it.id == 1L) it.copy(programs = it.programs.map { program ->
                    program.copy(description = "Details", posterUri = "content://posters/held", contentId = "held")
                }) else it
            },
        )
        artwork["content://posters/held"] = Bitmap.createBitmap(19, 13, Bitmap.Config.ARGB_8888)
        enable()
        val controller = start()
        settle()
        val before = home.rows()
        val held = before[1]
        val neighbor = before[2]
        val card = held.cards.first()
        card.requestFocusFromTouch()
        settle()
        // Leave a real poster job pending while its differently sized placeholder is shown.
        val image = Bitmap.createBitmap(card.artworkWidth, card.artworkHeight, Bitmap.Config.ARGB_8888)
        card.clearArtwork()
        card.showArtwork(image)
        idle()
        pauseFrames()
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        val heldTop = held.top
        val neighborTop = neighbor.top
        val scroll = home.body().scrollY

        press(KeyEvent.KEYCODE_DPAD_DOWN)
        layoutContentSlide()

        assertSame(held, home.rows()[2])
        assertSame(neighbor, home.rows()[1])
        assertSame(before[0], home.rows()[0])
        assertSame(before[3], home.rows()[3])
        assertTrue(card.isFocused)
        assertSame(image, card.bitmap())
        assertEquals(heldTop.toFloat(), held.y, 0.01f)
        assertEquals(neighborTop.toFloat(), neighbor.y, 0.01f)
        assertTrue(held.translationY < 0f)
        assertTrue(neighbor.translationY > 0f)
        assertEquals("the viewport must not jump ahead of the rows", scroll, home.body().scrollY)
        val offset = held.translationY
        val screenTop = held.y - home.body().scrollY
        advanceSlide(6)
        assertTrue("the slide must be between $offset and zero, was ${held.translationY}",
            held.translationY > offset && held.translationY < 0f)
        assertEquals("the focused row and viewport must use the same progress", screenTop,
            held.y - home.body().scrollY, 1f)
        val middleScroll = home.body().scrollY
        val middleTop = held.y
        // A newly delivered poster requests layout while rows and viewport are still sliding.
        assertTrue("the moving card stays on screen", card.isOnScreen())
        jobs.runAll()
        idle()
        home.body().requestLayout()
        layoutContentSlide()
        assertSame("the pending poster was delivered", artwork["content://posters/held"], card.bitmap())
        assertEquals(middleScroll, home.body().scrollY)
        assertEquals(middleTop, held.y, 0.01f)
        advanceSlide(2)
        assertEquals(screenTop, held.y - home.body().scrollY, 1f)
        settle()
        assertTrue(home.rows().all { it.translationY == 0f })
        assertEquals(heldTop + neighbor.height, held.top)
        assertEquals(heldTop, neighbor.top)
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertSame(neighbor.cards.first(), card.focusSearch(View.FOCUS_UP))
        assertSame(before[3].cards.first(), card.focusSearch(View.FOCUS_DOWN))
        assertSame(card, neighbor.cards.first().focusSearch(View.FOCUS_DOWN))
        controller.pause().stop().destroy()
    }

    @Test
    fun `a rapid channel move continues from the displayed positions and stopping clears the slide`() {
        useManyRows()
        enable()
        val controller = start()
        settle()
        val held = home.rows()[1]
        held.cards.first().requestFocusFromTouch()
        settle()
        pauseFrames()
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        layoutContentSlide()
        advanceSlide(5)
        val positions = home.rows().associateWith { it.y }
        val scroll = home.body().scrollY

        press(KeyEvent.KEYCODE_DPAD_UP)
        layoutContentSlide()

        assertSame(held, home.rows()[1])
        assertTrue(held.cards.first().isFocused)
        for ((row, top) in positions) assertEquals(top, row.y, 0.01f)
        assertEquals(scroll, home.body().scrollY)
        controller.pause().stop()
        assertTrue(home.rows().all { it.translationY == 0f })
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        assertTrue(home.rows().all { it.translationY == 0f })
        controller.destroy()
    }

    @Test
    fun `entering with a held Left does not hide until the next press and hiding focuses the next row`() {
        useManyRows()
        enable()
        val controller = start()
        settle()
        home.rows()[1].cards.first().requestFocusFromTouch()
        val saves = settings.saves
        home.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT))
        home.dispatchKeyEvent(KeyEvent(0, 0, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, 1))
        assertTrue(home.rows()[1].reordering)
        assertEquals(saves, settings.saves)
        home.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_LEFT))
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        assertEquals(mapOf(ChannelId(source, 1) to false), settings.read().channelOverrides)
        assertEquals(listOf("watch_next", "channel:$source:2", "channel:$source:3"), home.rows().map { it.row.id })
        assertTrue(home.rows()[1].cards.first().isFocused)
        assertTrue(home.rows().none { it.reordering })
        assertNull(opened)
        controller.pause().stop().destroy()
    }

    @Test
    fun `OK Back Home and stopping end channel editing without launching or hiding content`() {
        useManyRows()
        enable()
        val controller = start()
        settle()
        home.rows()[1].cards.first().requestFocusFromTouch()
        for (exit in listOf(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ENTER)) {
            press(KeyEvent.KEYCODE_DPAD_LEFT)
            assertTrue(home.rows()[1].reordering)
            press(exit)
            assertTrue(home.rows().none { it.reordering })
            assertTrue(home.rows()[1].cards.first().isFocused)
            assertNull(opened)
        }
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        controller.newIntent(android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_HOME))
        assertTrue(home.rows().none { it.reordering })
        settle()
        assertTrue(home.grid().getChildAt(0).isFocused)
        assertEquals(0, home.body().scrollY)
        home.rows()[1].cards.first().requestFocusFromTouch()
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        assertTrue(home.rows()[1].reordering)
        controller.pause().stop()
        assertTrue(home.rows().none { it.reordering })
        controller.start().resume()
        settle()
        assertTrue(home.rows().none { it.reordering })
        assertTrue(settings.read().channelOrder.isEmpty())
        assertTrue(settings.read().channelOverrides.isEmpty())
        assertNull(opened)
        controller.pause().stop().destroy()
    }

    @Test
    fun `a channel that disappears while edited cannot leave keys in reorder mode`() {
        useManyRows()
        enable()
        val controller = start()
        settle()
        home.rows()[2].cards.first().requestFocusFromTouch()
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        assertTrue(home.rows()[2].reordering)
        catalog = catalog.copy(channels = catalog.channels.filter { it.id != 2L })
        notifyContent()
        settle()
        assertEquals(listOf("watch_next", "channel:$source:1", "channel:$source:3"), home.rows().map { it.row.id })
        assertTrue(home.rows()[2].cards.first().isFocused)
        assertTrue(home.rows().none { it.reordering })
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(home.rows()[2].cards.first().program, opened)
        assertTrue(settings.read().channelOverrides.isEmpty())
        controller.pause().stop().destroy()
    }

    @Test
    fun `holding OK on content opens one removal menu and its release never launches the program`() {
        enable()
        val controller = start()
        settle()
        val card = home.rows().first().cards.first()
        card.requestFocusFromTouch()
        val before = settings.saves
        card.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(360))
        val menu = ShadowDialog.getLatestDialog() as MenuDialog
        assertTrue(menu.isShowing)
        card.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        assertEquals(1, ShadowDialog.getShownDialogs().size)
        assertNull(opened)
        assertEquals(before, settings.saves)
        menu.cancel()
        assertTrue(settings.read().dismissedPrograms.isEmpty())
        controller.pause().stop().destroy()
    }

    @Test
    @Config(sdk = [33, 36], qualifiers = "en-rUS-w640dp-h360dp-land-television-xhdpi-notouch-dpad")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `a long provider title leaves the removal action visible on a short screen`() {
        catalog = catalog.copy(watchNext = listOf(program(1).copy(title = "A very long program title\n".repeat(300))))
        enable()
        val controller = start()
        settle()
        home.rows().first().cards.first().performLongClick()
        idle()
        val menu = ShadowDialog.getLatestDialog() as MenuDialog
        val title = menu.findViewById<TextView>(UiR.id.dialog_title)
        assertEquals(2, title.maxLines)
        val action = removeAction(menu)
        val visible = Rect()
        assertTrue(action.getGlobalVisibleRect(visible))
        assertEquals(action.height, visible.height())
        assertTrue(visible.bottom <= home.resources.displayMetrics.heightPixels)
        menu.cancel()
        controller.pause().stop().destroy()
    }

    @Test
    fun `removing a watch next item updates its row immediately and survives a changed provider row id`() {
        catalog = catalog.copy(watchNext = catalog.watchNext.map { if (it.id == 1L) it.copy(contentId = "movie:one") else it })
        enable()
        val controller = start()
        settle()
        val card = home.rows().first().cards.first()
        card.requestFocusFromTouch()
        assertTrue(card.performLongClick())
        val menu = ShadowDialog.getLatestDialog() as MenuDialog
        val before = reads
        removeAction(menu).performClick()
        idle()
        assertFalse(menu.isShowing)
        assertEquals(setOf(card.program.dismissal()), settings.read().dismissedPrograms)
        assertEquals(listOf(2L, 3L), home.rows().first().cards.map { it.program.id })
        assertEquals(before, reads)
        assertNull(opened)
        assertTrue(home.rows().first().cards.first().hasFocus())
        catalog = catalog.copy(watchNext = catalog.watchNext.map { if (it.id == 1L) it.copy(id = 100L) else it })
        notifyContent()
        settle()
        assertEquals(listOf(2L, 3L), home.rows().first().cards.map { it.program.id })
        controller.pause().stop().destroy()
    }

    @Test
    fun `a channel removal leaves watch next copies and the next channel card available`() {
        val channel = catalog.channels.single()
        catalog = catalog.copy(channels = listOf(channel.copy(programs = listOf(program(1), program(4)).map { it.copy(watchNextType = null) })))
        enable()
        val controller = start()
        settle()
        val card = home.rows()[1].cards.first()
        card.requestFocusFromTouch()
        assertTrue(card.performLongClick())
        val menu = ShadowDialog.getLatestDialog() as MenuDialog
        removeAction(menu).performClick()
        idle()
        assertEquals(listOf(1L, 2L, 3L), home.rows().first().cards.map { it.program.id })
        assertEquals(listOf(4L), home.rows()[1].cards.map { it.program.id })
        assertTrue(home.rows()[1].cards.single().hasFocus())
        assertNull(opened)
        controller.pause().stop().destroy()
    }

    @Test
    fun `a removal uses the latest settings and stopping home closes its content menu`() {
        enable()
        val controller = start()
        settle()
        val card = home.rows().first().cards.first()
        card.requestFocusFromTouch()
        card.performLongClick()
        val menu = ShadowDialog.getLatestDialog() as MenuDialog
        settings.save(settings.read().copy(disabledChannelSources = setOf("tv.other")))
        removeAction(menu).performClick()
        idle()
        assertEquals(setOf("tv.other"), settings.read().disabledChannelSources)
        assertEquals(setOf(card.program.dismissal()), settings.read().dismissedPrograms)
        home.rows().first().cards.first().performLongClick()
        val next = ShadowDialog.getLatestDialog() as MenuDialog
        assertTrue(next.isShowing)
        controller.pause().stop()
        assertFalse(next.isShowing)
        controller.destroy()
    }

    @Test
    fun `both defaults off leave all grid tiles, height and bottom edge unchanged without a provider job`() {
        val activity = start().get()
        assertEquals(13, activity.grid().childCount)
        assertEquals(activity.body().height, activity.grid().height)
        assertTrue(activity.rows().isEmpty())
        assertEquals(0, reads)
        assertEquals(0, providerRefreshes)
        assertEquals("only obsolete cache cleanup, not a provider read", listOf(JobPriority.CONTENT), jobs.pendingPriorities())
        assertTrue(artworkCache.retained.isEmpty())
        jobs.runAll()
        idle()
        assertEquals(listOf(emptySet<String>()), artworkCache.retained)
        assertEquals(0, jobs.pending)
        assertTrue(listeners.isEmpty())
        val last = activity.grid().getChildAt(12)
        assertSame(last, last.focusSearch(View.FOCUS_DOWN))
    }

    @Test
    fun `a synchronous refresh notification starts the single initial content read`() {
        enable()
        val controller = start()
        assertEquals(1, providerRefreshes) // setup includes the first onResume too
        assertEquals(0, reads)
        assertEquals(listOf(JobPriority.CONTENT), jobs.pendingPriorities())
        settle()
        assertEquals(1, reads)
        controller.pause().stop()
        assertTrue(listeners.isEmpty())
        controller.restart().start().resume()
        assertEquals(2, providerRefreshes)
        assertEquals(listOf(JobPriority.CONTENT), jobs.pendingPriorities())
    }

    @Test
    fun `a posted refresh notification starts one initial read without cancelling an earlier read`() {
        enable()
        postRefreshNotification = true
        // Don't attach the window: the test, not a visibility traversal, delivers the main queue.
        val controller = Robolectric.buildActivity(HomeActivity::class.java).create().start().resume()
        repeat(jobs.pending) {
            if (jobs.pendingPriorities().any { priority -> priority > JobPriority.CONTENT }) jobs.runNext()
        }
        assertEquals(1, providerRefreshes)
        assertEquals("no catalog read before the required refresh notification", 0, jobs.pending)
        assertEquals(0, reads)
        var stopped: (() -> Boolean)? = null
        duringRead = {
            stopped = it
            assertFalse(it())
        }
        idle()
        assertEquals(listOf(JobPriority.CONTENT), jobs.pendingPriorities())
        assertTrue(jobs.runNext())
        val readStopped = checkNotNull(stopped)
        assertFalse(readStopped())
        idle()
        assertEquals(1, reads)
        assertFalse("the initial read must not be superseded by a duplicate startup load", readStopped())
        assertEquals(listOf(JobPriority.CONTENT), jobs.pendingPriorities())
        assertTrue(artworkCache.retained.isEmpty())
        jobs.runAll()
        idle()
        assertEquals(listOf(emptySet<String>()), artworkCache.retained)
        assertEquals(0, jobs.pending)
        assertEquals(2, controller.get().rows().size)
        controller.pause().stop()
    }

    @Test
    fun `resuming behind a panel refreshes and reads once, while disabled content does neither`() {
        enable()
        val controller = start()
        settle()
        assertEquals(1, reads)
        controller.pause().resume()
        assertEquals(2, providerRefreshes)
        assertEquals(1, reads)
        assertEquals(listOf(JobPriority.CONTENT), jobs.pendingPriorities())
        settle()
        assertEquals(2, reads)
        assertEquals(0, jobs.pending)
        settings.save(ContentPreferences())
        controller.pause().resume()
        assertEquals("no access checks with both opt-ins off", 2, providerRefreshes)
        assertEquals(listOf(JobPriority.CONTENT), jobs.pendingPriorities())
        jobs.runAll()
        idle()
        assertEquals(emptySet<String>(), artworkCache.retained.last())
        assertEquals(0, jobs.pending)
    }

    @Test
    fun `a resume refresh removes cards after grant revocation and reloads them after provider recovery`() {
        enable()
        val controller = start()
        settle()
        accessAfterRefresh = ContentAccess.PERMISSION_REQUIRED
        controller.pause().resume()
        idle()
        assertTrue(controller.get().rows().isEmpty())
        assertEquals(1, reads)
        assertEquals(listOf(JobPriority.CONTENT), jobs.pendingPriorities())
        jobs.runAll()
        idle()
        assertEquals(emptySet<String>(), artworkCache.retained.last())
        assertEquals(0, jobs.pending)
        assertNull(shadowOf(controller.get()).nextStartedActivity)
        accessAfterRefresh = ContentAccess.UNAVAILABLE
        controller.pause().resume()
        idle()
        assertEquals(0, jobs.pending)
        accessAfterRefresh = ContentAccess.AVAILABLE
        controller.pause().resume()
        assertEquals(listOf(JobPriority.CONTENT), jobs.pendingPriorities())
        settle()
        assertEquals(2, reads)
        assertEquals(2, controller.get().rows().size)
    }

    @Test
    fun `enabling a master opt-in checks access once and disabling it removes the listener`() {
        val controller = start()
        assertEquals(0, providerRefreshes)
        enable()
        assertEquals(1, providerRefreshes)
        assertEquals(listOf(JobPriority.CONTENT), jobs.pendingPriorities())
        settings.save(ContentPreferences())
        assertTrue(listeners.isEmpty())
        assertEquals(listOf(JobPriority.CONTENT), jobs.pendingPriorities())
        controller.pause().stop()
        assertEquals("stopping cancels even the queued empty-cache sweep", 0, jobs.pending)
        assertEquals(1, providerRefreshes)
    }

    @Test
    fun `empty and unavailable content do not change the grid or ask for permission`() {
        enable()
        access = ContentAccess.PERMISSION_REQUIRED
        val activity = start().get()
        settle()
        assertTrue(activity.rows().isEmpty())
        assertEquals(0, reads)
        assertNull(shadowOf(activity).nextStartedActivity)

        access = ContentAccess.AVAILABLE
        catalog = ContentCatalog()
        notifyContent()
        settle()
        assertTrue(activity.rows().isEmpty())
        assertEquals(0, activity.body().scrollY)
        assertEquals(activity.body().height, activity.grid().height)
    }

    @Test
    fun `reads asynchronously and uses domain rows below every existing favorite tile`() {
        enable()
        val activity = start().get()
        assertEquals(0, reads)
        assertEquals(listOf(JobPriority.CONTENT), jobs.pendingPriorities())
        val tiles = (0 until activity.grid().childCount).map { activity.grid().getChildAt(it) }
        val places = tiles.map { listOf(it.left, it.top, it.width, it.height) }
        settle()
        assertEquals(listOf("watch_next", "channel:$source:1"), activity.rows().map { it.row.id })
        assertEquals(listOf(1L, 2L, 3L), activity.rows()[0].cards.map { it.program.id })
        assertEquals(13, activity.grid().childCount)
        assertEquals(places, tiles.map { listOf(it.left, it.top, it.width, it.height) })
        assertTrue("below the viewport-height grid", activity.findViewById<View>(R.id.home_content_rows).top >= activity.grid().bottom)
        assertTrue("no off-screen artwork jobs", loaded.isEmpty())
    }

    @Test
    fun `Down leaves only the second favorites line, Up returns to the same tile, carousel ends stay put`() {
        enable()
        val activity = start().get()
        settle()
        val grid = activity.grid()
        val firstTile = grid.getChildAt(0)
        assertTrue(firstTile.focusSearch(View.FOCUS_DOWN) is AppTileView)
        val lastTile = grid.getChildAt(grid.childCount - 1)
        lastTile.requestFocus()
        settle()
        val first = activity.rows()[0].cards.first()
        assertSame(first, lastTile.focusSearch(View.FOCUS_DOWN))
        first.requestFocus()
        settle()
        assertTrue(activity.body().scrollY > 0)
        assertSame(lastTile, first.focusSearch(View.FOCUS_UP))
        assertSame(first, first.focusSearch(View.FOCUS_LEFT))
        val last = activity.rows()[0].cards.last()
        assertSame(last, last.focusSearch(View.FOCUS_RIGHT))
        assertSame(activity.rows()[1].cards.last(), last.focusSearch(View.FOCUS_DOWN))
        assertSame(activity.rows()[1].cards.last(), activity.rows()[1].cards.last().focusSearch(View.FOCUS_DOWN))
        first.focusSearch(View.FOCUS_UP)!!.requestFocus()
        settle()
        assertEquals(0, activity.body().scrollY)
    }

    @Test
    fun `Down then Up before the body scrolls does not leave a scroll running away from the focused grid`() {
        enable()
        val activity = start().get()
        settle()
        val tile = activity.grid().getChildAt(12)
        tile.requestFocus()
        settle()
        val card = checkNotNull(tile.focusSearch(View.FOCUS_DOWN))
        card.requestFocus()
        checkNotNull(card.focusSearch(View.FOCUS_UP)).requestFocus()
        settle()
        assertTrue(tile.isFocused)
        assertEquals(0, activity.body().scrollY)
    }

    @Test
    fun `a held app cannot leave the grid for content`() {
        enable()
        val activity = start().get()
        settle()
        val last = activity.grid().getChildAt(12) as AppTileView
        last.held = true
        assertSame(last, last.focusSearch(View.FOCUS_DOWN))
    }

    @Test
    fun `content remains reachable through Apps without favorites and returns to that entry`() {
        enable()
        installed.apps = emptyList()
        val activity = start().get()
        settle()
        val gear = activity.findViewById<View>(R.id.home_settings)
        val apps = activity.findViewById<View>(R.id.home_apps_entry)
        val first = activity.rows()[0].cards.first()
        gear.requestFocus()
        assertSame(apps, gear.focusSearch(View.FOCUS_DOWN))
        checkNotNull(gear.focusSearch(View.FOCUS_DOWN)).requestFocus()
        assertSame(first, apps.focusSearch(View.FOCUS_DOWN))
        checkNotNull(apps.focusSearch(View.FOCUS_DOWN)).requestFocus()
        settle()
        assertTrue(first.isFocused)
        assertEquals(View.GONE, activity.findViewById<View>(R.id.home_empty).visibility)
        assertSame(apps, first.focusSearch(View.FOCUS_UP))
        checkNotNull(first.focusSearch(View.FOCUS_UP)).requestFocus()
        settle()
        assertTrue(apps.isFocused)
        checkNotNull(apps.focusSearch(View.FOCUS_DOWN)).requestFocus()
        settle()
        assertTrue("Down returns to the first card, not the nearest card across", first.isFocused)
        settings.save(ContentPreferences())
        idle()
        assertTrue(apps.isFocused)
        assertEquals(0, activity.body().scrollY)
        assertEquals(View.GONE, activity.findViewById<View>(R.id.home_empty).visibility)
        activity.openGridForTest()
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.home_empty).visibility)
        assertTrue(gear.isFocused)
    }

    @Test
    fun `top bar Down cannot skip the grid for a card after the body scrolled to content`() {
        enable()
        useManyRows()
        val activity = start().get()
        settle()
        activity.rows().last().cards.first().requestFocus()
        settle()
        assertTrue(activity.body().scrollY > activity.body().height)
        val gear = activity.findViewById<View>(R.id.home_settings)
        gear.requestFocus()
        val next = checkNotNull(gear.focusSearch(View.FOCUS_DOWN))
        assertTrue("content may be nearest on screen, but the grid comes first", next.parent === activity.grid())
        next.requestFocus()
        settle()
        assertTrue(activity.grid().hasFocus())
        assertEquals(0, activity.body().scrollY)
    }

    @Test
    fun `row targets stay in body content coordinates after scrolling up from a lower row`() {
        enable()
        useManyRows()
        val activity = start().get()
        settle()
        val rows = activity.rows()
        val column = activity.findViewById<LinearLayout>(R.id.home_content_rows)
        rows.last().cards.first().requestFocus()
        settle()
        assertEquals(column.height, activity.body().scrollY)
        val first = rows.first()
        first.cards.first().requestFocus()
        settle()
        val top = column.top + first.top
        assertEquals("Up shows the first row at its content-coordinate top", top, activity.body().scrollY)
        for (card in listOf(first.cards.last(), first.cards[1], first.cards.first())) {
            card.requestFocus()
            settle()
            assertEquals("horizontal focus must not subtract body scroll a second time", top, activity.body().scrollY)
            activity.body().requestLayout()
            idle()
            assertEquals("nor may the next layout move the row again", top, activity.body().scrollY)
        }
    }

    @Test
    fun `a stop and start keep the focused program and Up restores the entry favorite and its horizontal scroll`() {
        enable()
        installed.apps = (1..35).map { app("app%02d".format(it)) } + app("movies")
        val controller = start()
        val activity = controller.get()
        settle()
        val tile = activity.grid().getChildAt(35) as AppTileView
        tile.requestFocus()
        settle()
        val gridScroll = activity.grid().scrollX
        assertTrue(gridScroll > 0)
        checkNotNull(tile.focusSearch(View.FOCUS_DOWN)).requestFocus()
        activity.rows()[0].cards[2].requestFocus()
        settle()
        controller.pause().stop().restart().start().resume()
        settle()
        val card = activity.rows()[0].cards[2]
        assertTrue(card.isFocused)
        val up = checkNotNull(card.focusSearch(View.FOCUS_UP)) as AppTileView
        assertEquals(tile.app.launchable, up.app.launchable)
        up.requestFocus()
        settle()
        assertEquals(0, activity.body().scrollY)
        assertEquals(gridScroll, activity.grid().scrollX)
    }

    @Test
    fun `hiding the source removes its cards at once and disabling rows restores the bottom grid edge`() {
        enable()
        val activity = start().get()
        settle()
        arrangements.save(arrangements.read().copy(hidden = listOf(app("movies").launchable)))
        idle()
        assertTrue(activity.rows().isEmpty())
        assertEquals(0, activity.body().scrollY)
        arrangements.save(arrangements.read().copy(hidden = emptyList()))
        settle()
        assertEquals(2, activity.rows().size)
        settings.save(ContentPreferences())
        idle()
        assertTrue(activity.rows().isEmpty())
        assertTrue(listeners.isEmpty())
        assertEquals(listOf(JobPriority.CONTENT), jobs.pendingPriorities())
        jobs.runAll()
        idle()
        assertEquals(emptySet<String>(), artworkCache.retained.last())
        assertEquals(0, jobs.pending)
        val last = activity.grid().getChildAt(activity.grid().childCount - 1)
        assertSame(last, last.focusSearch(View.FOCUS_DOWN))
    }

    @Test
    fun `a provider refresh keeps focus on the same program and app changes do not steal it`() {
        enable()
        val activity = start().get()
        settle()
        activity.rows()[0].cards[1].requestFocus()
        settle()
        installed.apps += app("new")
        settle()
        assertTrue(activity.rows()[0].cards[1].isFocused)
        catalog = catalog.copy(watchNext = listOf(program(2).copy(title = "New title"), program(3)))
        notifyContent()
        settle()
        assertTrue(activity.rows()[0].cards[0].isFocused)
        assertEquals("New title", (activity.window.decorView.findFocus() as ContentCardView).program.title)
    }

    @Test
    fun `Up remembers the app identity when an update replaces the tile that content was entered from`() {
        enable()
        val activity = start().get()
        settle()
        val tile = activity.grid().getChildAt(10) as AppTileView
        tile.requestFocus()
        settle()
        checkNotNull(tile.focusSearch(View.FOCUS_DOWN)).requestFocus()
        settle()
        installed.apps = installed.apps.map {
            if (it.launchable == tile.app.launchable) it.copy(updated = it.updated + 1) else it
        }
        settle()
        val up = activity.rows()[0].cards[0].focusSearch(View.FOCUS_UP) as AppTileView
        assertFalse("the old tile was replaced", tile === up)
        assertEquals(tile.app.launchable, up.app.launchable)
    }

    @Test
    fun `OK uses the content launcher and reports a refused action without opening another activity`() {
        enable()
        val activity = start().get()
        settle()
        val card = activity.rows()[0].cards[0]
        card.performClick()
        assertEquals(card.program, opened)
        opens = false
        card.performClick()
        assertEquals(activity.getString(R.string.home_content_unavailable), ShadowToast.getTextOfLatestToast())
        assertNull(shadowOf(activity).nextStartedActivity)
    }

    @Test
    fun `visible cards share a source placeholder and keep local artwork after a failed remote poster`() {
        enable()
        val local = "content://source/thumbnail"
        val remote = "https://example.invalid/poster"
        catalog = catalog.copy(watchNext = listOf(program(1).copy(thumbnailUri = local, posterUri = remote), program(2)))
        val thumbnail = Bitmap.createBitmap(32, 18, Bitmap.Config.ARGB_8888)
        artwork[local] = thumbnail
        val activity = start().get()
        settle()
        placeholders.clear()
        val gridDrawsBeforeContent = gridDraws
        val card = activity.rows()[0].cards[0]
        card.requestFocus()
        settle()
        assertEquals(listOf(local, remote), loaded)
        assertSame(thumbnail, card.bitmap())
        val rendered = placeholders.filter { it.first == source }
        assertEquals("one per source and card size, not per card", 1, rendered.size)
        assertEquals("placeholder sizes must never be rendered through the grid's cached port", gridDrawsBeforeContent, gridDraws)
        assertNotNull(activity.rows()[0].cards[1].bitmap())
        activity.grid().getChildAt(0).requestFocus()
        settle()
        assertNull("off-screen bitmaps are released", card.bitmap())
    }

    @Test
    fun `a successful poster replaces the local thumbnail`() {
        enable()
        val local = "content://source/thumbnail"
        val remote = "https://example.invalid/poster"
        catalog = ContentCatalog(watchNext = listOf(program(1).copy(thumbnailUri = local, posterUri = remote)))
        val thumbnail = Bitmap.createBitmap(16, 9, Bitmap.Config.ARGB_8888)
        val poster = Bitmap.createBitmap(32, 18, Bitmap.Config.ARGB_8888)
        artwork[local] = thumbnail
        artwork[remote] = poster
        val activity = start().get()
        settle()
        activity.rows()[0].cards[0].requestFocus()
        settle()
        assertEquals(listOf(local, remote), loaded)
        assertSame(poster, activity.rows()[0].cards[0].bitmap())
    }

    @Test
    fun `local thumbnail and poster are separate jobs and the local image shows while the poster waits`() {
        enable()
        val local = "content://source/thumbnail"
        val remote = "https://example.invalid/poster"
        catalog = ContentCatalog(watchNext = listOf(program(1).copy(thumbnailUri = local, posterUri = remote)))
        val thumbnail = Bitmap.createBitmap(16, 9, Bitmap.Config.ARGB_8888)
        artwork[local] = thumbnail
        val activity = start().get()
        settle()
        val card = activity.rows()[0].cards[0]
        card.requestFocus()
        scrollFrame()
        assertTrue(jobs.runNext())
        assertEquals(listOf(local), loaded)
        idle()
        assertSame(thumbnail, card.bitmap())
        assertEquals(listOf(JobPriority.CONTENT_ARTWORK), jobs.pendingPriorities())
        assertTrue(jobs.runNext())
        idle()
        assertEquals(listOf(local, remote), loaded)
        assertSame(thumbnail, card.bitmap())
    }

    @Test
    fun `a successful poster is not replaced by a remote thumbnail`() {
        enable()
        val poster = "https://example.invalid/poster"
        val thumbnail = "https://example.invalid/thumbnail"
        catalog = ContentCatalog(watchNext = listOf(program(1).copy(posterUri = poster, thumbnailUri = thumbnail)))
        val bitmap = Bitmap.createBitmap(32, 18, Bitmap.Config.ARGB_8888)
        artwork[poster] = bitmap
        val activity = start().get()
        settle()
        activity.rows()[0].cards[0].requestFocus()
        settle()
        assertEquals(listOf(poster), loaded)
        assertSame(bitmap, activity.rows()[0].cards[0].bitmap())
    }

    @Test
    fun `a remote thumbnail is tried only after the poster fails, in a separate job`() {
        enable()
        val poster = "https://example.invalid/poster"
        val thumbnail = "https://example.invalid/thumbnail"
        catalog = ContentCatalog(watchNext = listOf(program(1).copy(posterUri = poster, thumbnailUri = thumbnail)))
        val bitmap = Bitmap.createBitmap(32, 18, Bitmap.Config.ARGB_8888)
        artwork[thumbnail] = bitmap
        val activity = start().get()
        settle()
        val card = activity.rows()[0].cards[0]
        card.requestFocus()
        scrollFrame()
        val placeholder = card.bitmap()
        assertNotNull(placeholder)
        assertTrue(jobs.runNext())
        idle()
        assertEquals(listOf(poster), loaded)
        assertSame(placeholder, card.bitmap())
        assertEquals(listOf(JobPriority.CONTENT_ARTWORK), jobs.pendingPriorities())
        assertTrue(jobs.runNext())
        idle()
        assertEquals(listOf(poster, thumbnail), loaded)
        assertSame(bitmap, card.bitmap())
        assertEquals(0, jobs.pending)
    }

    @Test
    fun `failed local thumbnail and poster keep the source placeholder without retrying the thumbnail`() {
        enable()
        val local = "content://source/thumbnail"
        val poster = "https://example.invalid/poster"
        catalog = ContentCatalog(watchNext = listOf(program(1).copy(thumbnailUri = local, posterUri = poster)))
        val activity = start().get()
        settle()
        val card = activity.rows()[0].cards[0]
        card.requestFocus()
        settle()
        assertEquals(listOf(local, poster), loaded)
        assertNotNull(card.bitmap())
        assertEquals(0, jobs.pending)
    }

    @Test
    fun `android resource thumbnails precede posters and a shared local thumbnail and poster decode once`() {
        enable()
        val local = "android.resource://$source/drawable/thumbnail"
        val poster = "https://example.invalid/poster"
        val shared = "content://source/shared"
        catalog = ContentCatalog(watchNext = listOf(
            program(1).copy(thumbnailUri = local, posterUri = poster),
            program(2).copy(thumbnailUri = shared, posterUri = shared),
        ))
        val bitmap = Bitmap.createBitmap(16, 9, Bitmap.Config.ARGB_8888)
        artwork[local] = bitmap
        artwork[shared] = bitmap
        val activity = start().get()
        settle()
        activity.rows()[0].cards[0].requestFocus()
        settle()
        assertEquals(1, loaded.count { it == local })
        assertEquals(1, loaded.count { it == shared })
        assertEquals(1, loaded.count { it == poster })
        assertTrue(loaded.indexOf(local) < loaded.indexOf(poster))
        assertSame(bitmap, activity.rows()[0].cards[0].bitmap())
        assertSame(bitmap, activity.rows()[0].cards[1].bitmap())
    }

    @Test
    fun `file URIs are neither local thumbnails nor poster or thumbnail fallback jobs`() {
        enable()
        val file = "file:///not-readable/image.jpg"
        val poster = "https://example.invalid/poster"
        val thumbnail = "https://example.invalid/thumbnail"
        catalog = ContentCatalog(watchNext = listOf(
            program(1).copy(thumbnailUri = file, posterUri = poster),
            program(2).copy(thumbnailUri = thumbnail, posterUri = file),
            program(3).copy(thumbnailUri = file, posterUri = file),
        ))
        val activity = start().get()
        settle()
        activity.rows()[0].cards[0].requestFocus()
        settle()
        assertEquals(listOf(poster, thumbnail), loaded)
        for (card in activity.rows()[0].cards) assertNotNull(card.bitmap())
        assertEquals(0, jobs.pending)
    }

    @Test
    fun `scrolling and horizontal focus reuse already visible images without new source draws or artwork jobs`() {
        enable()
        val poster = "https://example.invalid/poster"
        catalog = ContentCatalog(watchNext = (1L..3L).map { program(it).copy(posterUri = poster) })
        artwork[poster] = Bitmap.createBitmap(16, 9, Bitmap.Config.ARGB_8888)
        val activity = start().get()
        settle()
        val cards = activity.rows()[0].cards
        cards[0].requestFocus()
        settle()
        val drawn = placeholders.toList()
        val requests = loaded.toList()
        val drawables = cards.map { it.findViewById<ImageView>(R.id.home_content_artwork).drawable }
        cards[1].requestFocus()
        settle()
        activity.body().scrollTo(0, activity.body().scrollY + 1)
        settle()
        cards[0].requestFocus()
        settle()
        assertEquals(drawn, placeholders)
        assertEquals(requests, loaded)
        assertEquals(0, jobs.pending)
        for (i in cards.indices) assertSame(drawables[i], cards[i].findViewById<ImageView>(R.id.home_content_artwork).drawable)
    }

    @Test
    fun `stopping cancels queued reads, unregisters observers and ignores a result already posted`() {
        enable()
        val controller = start()
        assertEquals(1, jobs.pending)
        controller.pause().stop()
        assertEquals(0, jobs.pending)
        assertTrue(listeners.isEmpty())
        controller.restart().start().resume()
        jobs.runAll() // result posted, not delivered
        controller.pause().stop()
        idle()
        assertTrue(controller.get().rows().isEmpty())
        settings.save(ContentPreferences())
        assertEquals(0, jobs.pending)
    }

    @Test
    fun `a running content read sees cancellation and cannot deliver stale content`() {
        enable()
        val controller = start()
        duringRead = { stopped ->
            assertFalse(stopped())
            controller.pause().stop()
            assertTrue(stopped())
        }
        jobs.runAll()
        idle()
        assertTrue(controller.get().rows().isEmpty())
        assertTrue(listeners.isEmpty())
    }

    @Test
    fun `a newer provider event drops an older posted read`() {
        enable()
        val activity = start().get()
        jobs.runAll()
        catalog = ContentCatalog(watchNext = listOf(program(9)))
        notifyContent()
        idle()
        assertTrue(activity.rows().isEmpty())
        settle()
        assertEquals(listOf(9L), activity.rows()[0].cards.map { it.program.id })
    }

    @Test
    fun `a running artwork job sees cancellation and its late bitmap is not delivered`() {
        enable()
        val uri = "content://source/thumbnail"
        catalog = ContentCatalog(watchNext = listOf(program(1).copy(thumbnailUri = uri)))
        artwork[uri] = Bitmap.createBitmap(16, 9, Bitmap.Config.ARGB_8888)
        val controller = start()
        settle()
        val card = controller.get().rows()[0].cards[0]
        card.requestFocus()
        scrollFrame()
        duringArtwork = { stopped ->
            assertFalse(stopped())
            controller.pause().stop()
            assertTrue(stopped())
        }
        assertEquals(listOf(JobPriority.CONTENT_ARTWORK), jobs.pendingPriorities())
        jobs.runAll()
        idle()
        assertNull(card.bitmap())
        assertTrue(listeners.isEmpty())
        assertEquals(0, jobs.pending)
    }

    @Test
    fun `disabling content cancels queued artwork and returns focus to the grid`() {
        enable()
        catalog = ContentCatalog(watchNext = listOf(program(1).copy(posterUri = "https://example.invalid/poster")))
        val activity = start().get()
        settle()
        val card = activity.rows()[0].cards[0]
        card.requestFocus()
        scrollFrame()
        assertEquals(listOf(JobPriority.CONTENT_ARTWORK), jobs.pendingPriorities())
        settings.save(ContentPreferences())
        idle()
        assertEquals(listOf(JobPriority.CONTENT), jobs.pendingPriorities())
        jobs.runAll()
        idle()
        assertEquals(emptySet<String>(), artworkCache.retained.last())
        assertEquals(0, jobs.pending)
        assertNull(card.bitmap())
        assertTrue(activity.grid().hasFocus())
        assertEquals(0, activity.body().scrollY)
    }

    @Test
    fun `move mode still consumes the actual Down key before content focus search`() {
        enable()
        val activity = start().get()
        settle()
        val tile = activity.grid().getChildAt(12) as AppTileView
        tile.startMoving()
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN))
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_DOWN))
        assertTrue(activity.grid().hasFocus())
        assertEquals(0, activity.body().scrollY)
    }
}
