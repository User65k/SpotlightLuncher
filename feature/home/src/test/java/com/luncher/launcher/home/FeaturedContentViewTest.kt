package com.luncher.launcher.home

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.net.Uri
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import com.luncher.domain.apps.FakeAppImages
import com.luncher.domain.apps.AppArrangement
import com.luncher.domain.apps.FakeAppArrangements
import com.luncher.domain.apps.FakeInstalledApps
import com.luncher.domain.apps.FakeInstalledApps.Companion.app
import com.luncher.domain.content.ContentCatalog
import com.luncher.domain.content.ContentPreferences
import com.luncher.domain.content.ContentProgram
import com.luncher.domain.content.FakeContentArtwork
import com.luncher.domain.content.FakeContentSettings
import com.luncher.domain.content.FakeTvContent
import com.luncher.domain.content.WatchNextType
import com.luncher.launcher.content.UriContentArtwork
import com.luncher.launcher.outside.OutsideCalls
import com.luncher.launcher.testing.TV_1080P
import com.luncher.launcher.testing.TV_SCREENS_IN_EVERY_LANGUAGE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.time.Duration
import java.lang.management.ManagementFactory
import com.luncher.launcher.ui.R as UiR

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33, Config.TARGET_SDK], qualifiers = "en-rUS-$TV_1080P")
class FeaturedContentViewTest {
    @Before
    fun setUp() {
        // A paused Looper still has an unpaused Choreographer by default: idle() would advance
        // the clock for every requested frame and finish the fade before we could inspect it.
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(10))
    }

    private fun advance(millis: Long) {
        val looper = shadowOf(Looper.getMainLooper())
        var remaining = millis
        while (remaining > 0) {
            val step = minOf(remaining, 10L)
            looper.idleFor(Duration.ofMillis(step))
            remaining -= step
        }
    }

    private fun view() = FeaturedContentView(RuntimeEnvironment.getApplication())

    private fun solid(color: Int) = Bitmap.createBitmap(64, 32, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }

    private fun render(view: View, background: Int = Color.TRANSPARENT): Bitmap =
        Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also {
            it.eraseColor(background)
            view.draw(Canvas(it))
        }

    private fun currentSlide(view: FeaturedContentView) = view.getChildAt(view.childCount - 1) as ViewGroup

    @Test
    fun `loading reserves invisible caption space without a poster logo caption or focus stop`() {
        val view = view()
        view.reserveSpace()
        FeaturedSamples.layout(view)
        assertEquals(View.INVISIBLE, view.visibility)
        assertTrue(view.headerHeight > 0)
        assertNull(view.program)
        assertFalse(view.isFocusable)
        assertEquals(ViewGroup.FOCUS_BLOCK_DESCENDANTS, view.descendantFocusability)
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS, view.importantForAccessibility)
        val focusables = ArrayList<View>()
        view.addFocusables(focusables, View.FOCUS_DOWN)
        assertTrue(focusables.isEmpty())
        val image = render(view)
        try {
            val pixels = IntArray(image.width * image.height)
            image.getPixels(pixels, 0, image.width, 0, 0, image.width, image.height)
            assertTrue("Nothing, including text or a fallback icon, may show while loading", pixels.all { it == Color.TRANSPARENT })
        } finally {
            image.recycle()
        }
    }

    @Test
    fun `a gone header can be premeasured for bounded full width artwork`() {
        val view = view()
        val density = view.resources.displayMetrics.density
        for (viewportDp in listOf(100, 360, 540, 1080)) {
            val viewport = (viewportDp * density).toInt()
            FeaturedSamples.layout(view, viewport = viewport)
            assertEquals(1920, view.measuredWidth)
            assertEquals(minOf((220 * density).toInt(), (viewport * .4f).toInt()), view.headerHeight)
            assertEquals(viewport, view.measuredHeight)
            assertEquals((1920 * .7f).toInt(), view.artworkWidth)
            assertEquals((view.measuredHeight * .8f).toInt(), view.artworkHeight)
            assertEquals(View.GONE, view.visibility)
        }
    }

    @Test
    fun `show reveals the supplied source logo and all available metadata together`() {
        val view = view()
        val poster = FeaturedSamples.poster()
        val logo = FeaturedSamples.logo()
        try {
            view.show(FeaturedSamples.program, "Orbit TV", poster, logo)
            FeaturedSamples.layout(view)
            assertEquals(View.VISIBLE, view.visibility)
            assertEquals(FeaturedSamples.program, view.program)
            val slide = currentSlide(view)
            assertEquals(1f, slide.alpha)
            val appLogo = slide.findViewById<ImageView>(R.id.home_featured_logo)
            assertEquals(View.VISIBLE, appLogo.visibility)
            assertNotNull(appLogo.drawable)
            assertFalse(appLogo.isFocusable)
            assertEquals("Orbit TV", slide.findViewById<TextView>(R.id.home_featured_source).text.toString())
            assertEquals("Beyond the Blue", slide.findViewById<TextView>(R.id.home_featured_title).text.toString())
            assertEquals("A new horizon", slide.findViewById<TextView>(R.id.home_featured_episode).text.toString())
            val details = slide.findViewById<TextView>(R.id.home_featured_details)
            assertEquals(View.VISIBLE, details.visibility)
            assertTrue(details.text.contains("Season"))
            assertTrue(details.text.contains("Episode"))
            assertTrue(details.text.contains("2026"))
            assertTrue(details.text.contains("45 min"))
            val description = slide.findViewById<TextView>(R.id.home_featured_description)
            assertEquals(View.VISIBLE, description.visibility)
            assertEquals(FeaturedSamples.program.description, description.text.toString())
            val renderedLogo = render(appLogo)
            try {
                val center = renderedLogo.getPixel(renderedLogo.width / 2, renderedLogo.height / 2)
                assertTrue("The provided cyan app logo must actually draw", Color.green(center) > 180 && Color.blue(center) > 180)
            } finally {
                renderedLogo.recycle()
            }
            assertCaptionsFit(view)
            assertTrue(view.hasFocusable())
            assertTrue(view.isClickable)
            assertEquals("Orbit TV, Beyond the Blue, A new horizon", view.contentDescription)
        } finally {
            view.clear()
            poster.recycle()
            logo.recycle()
        }
    }

    @Test
    fun `missing optional metadata and logo leave no blank placeholder rows`() {
        val view = view()
        val poster = solid(Color.BLUE)
        try {
            view.show(ContentProgram(1, "tv.movies", "Film", "movies://play"), "Movies", poster, null)
            FeaturedSamples.layout(view)
            val slide = currentSlide(view)
            for (id in listOf(R.id.home_featured_logo, R.id.home_featured_episode,
                R.id.home_featured_details, R.id.home_featured_description)) {
                assertEquals(View.GONE, slide.findViewById<View>(id).visibility)
            }
            assertEquals(View.VISIBLE, slide.findViewById<View>(R.id.home_featured_source).visibility)
            assertCaptionsFit(view)
        } finally {
            view.clear()
            poster.recycle()
        }
    }

    @Test
    fun `wide artwork keeps its right edge flush with the screen instead of cropping it away`() {
        val view = view()
        val poster = Bitmap.createBitmap(400, 100, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.BLUE)
            Canvas(this).drawRect(380f, 0f, 400f, 100f, android.graphics.Paint().apply { color = Color.RED })
        }
        try {
            view.show(ContentProgram(1, "tv.movies", "", "movies://play"), "", poster, null)
            FeaturedSamples.layout(view)
            val image = render(view)
            try {
                assertEquals("the publisher's right edge must reach the screen edge", Color.RED,
                    image.getPixel(view.width - 4, view.artworkHeight / 4))
                assertEquals("below 80 percent of the screen only wallpaper remains", Color.TRANSPARENT,
                    image.getPixel(view.width - 4, view.height * 85 / 100))
            } finally {
                image.recycle()
            }
        } finally {
            view.clear()
            poster.recycle()
        }
    }

    @Test
    fun `left and bottom feather remove alpha instead of painting a solid background`() {
        val view = view()
        val poster = solid(Color.WHITE)
        try {
            // No text at the pixels sampled here: this checks the actual artwork's spatial mask.
            view.show(ContentProgram(1, "tv.movies", "", "movies://play"), "", poster, null)
            FeaturedSamples.layout(view)
            val transparent = render(view)
            val overWallpaper = render(view, Color.MAGENTA)
            try {
                val y = view.height / 4
                val x = view.width - 4
                assertEquals(0, Color.alpha(transparent.getPixel(view.width / 4, y)))
                val left = Color.alpha(transparent.getPixel(view.width * 35 / 100, y))
                val middle = Color.alpha(transparent.getPixel(view.width * 55 / 100, y))
                val right = Color.alpha(transparent.getPixel(x, y))
                assertTrue("The left edge must feather continuously: $left, $middle, $right", left in 1..100 && middle in (left + 1)..254 && right == 255)
                val margin = view.resources.getDimensionPixelSize(R.dimen.home_padding_vertical)
                val bottom = view.artworkHeight - margin
                val upper = Color.alpha(transparent.getPixel(x, bottom * 65 / 100))
                val lower = Color.alpha(transparent.getPixel(x, bottom * 85 / 100))
                assertTrue("The bottom edge must feather visibly before overscan: $upper, $lower", lower in 1 until upper && upper < 255)
                for (line in bottom until view.height) {
                    assertEquals("The fade must finish before overscan at $line", 0, Color.alpha(transparent.getPixel(x, line)))
                    assertEquals(Color.MAGENTA, overWallpaper.getPixel(x, line))
                }
                assertEquals(Color.MAGENTA, overWallpaper.getPixel(view.width / 4, y))
                val blended = overWallpaper.getPixel(view.width * 55 / 100, y)
                assertEquals(255, Color.red(blended))
                assertEquals(255, Color.blue(blended))
                assertTrue("The wallpaper, not a black scrim, must remain under the feather", Color.green(blended) in 1..254)
            } finally {
                transparent.recycle()
                overWallpaper.recycle()
            }
        } finally {
            view.clear()
            poster.recycle()
        }
    }

    @Test
    fun `focus frame hugs only the title source and logo including with optional rows and RTL text`() {
        val poster = solid(Color.BLUE)
        val logo = FeaturedSamples.logo()
        try {
            for (appLogo in listOf(logo, null)) for (title in listOf("Short film", "فيلم جديد")) {
                val view = view()
                try {
                    view.show(FeaturedSamples.program.copy(title = title), "Orbit TV", poster, appLogo)
                    FeaturedSamples.layout(view)
                    view.accent = Color.GREEN
                    view.isFocusableInTouchMode = true
                    assertTrue(view.requestFocusFromTouch())
                    val frame = Rect()
                    view.getFocusedRect(frame)
                    val slide = currentSlide(view)
                    val source = slide.findViewById<TextView>(R.id.home_featured_source)
                    val heading = slide.findViewById<TextView>(R.id.home_featured_title)
                    assertTrue(frame.top < source.top)
                    assertTrue(frame.bottom > heading.bottom)
                    assertTrue("$title: the frame $frame must hug text, not its half-screen text view", frame.right < view.width / 3)
                    assertTrue("The frame must not surround the header's blank height", frame.height() < view.headerHeight / 2)
                    for (id in listOf(R.id.home_featured_episode, R.id.home_featured_details, R.id.home_featured_description)) {
                        val optional = slide.findViewById<View>(id)
                        assertEquals(View.VISIBLE, optional.visibility)
                        assertTrue("Optional rows stay below the focus frame", optional.top > frame.bottom)
                    }
                    if (appLogo != null) {
                        val image = slide.findViewById<View>(R.id.home_featured_logo)
                        assertTrue(frame.contains(image.left, image.top, image.right, image.bottom))
                    }
                    val image = render(view)
                    try {
                        val x = frame.centerX()
                        assertEquals("The focused identity's bottom edge must actually draw", Color.GREEN, image.getPixel(x, frame.bottom))
                        assertEquals("There must be no frame at the old wide header edge", Color.BLUE,
                            image.getPixel(view.width - source.left, view.headerHeight / 2))
                    } finally {
                        image.recycle()
                    }
                } finally {
                    view.clear()
                }
            }
        } finally {
            poster.recycle()
            logo.recycle()
        }
    }

    @Test
    fun `drawing separate root artwork allocates nothing even during a crossfade`() {
        val view = view()
        val root = FeaturedArtworkView(view.context)
        val width = View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY)
        val height = View.MeasureSpec.makeMeasureSpec(270, View.MeasureSpec.EXACTLY)
        root.measure(width, height)
        root.layout(0, 0, 480, 270)
        view.placeArtworkIn(root)
        val poster = solid(Color.WHITE)
        val image = Bitmap.createBitmap(480, 270, Bitmap.Config.ARGB_8888)
        try {
            view.show(FeaturedSamples.program, "Orbit TV", poster, null)
            FeaturedSamples.layout(view, 480, 220)
            view.show(FeaturedSamples.program.copy(id = 5), "Other", poster, null)
            advance(310)
            val canvas = Canvas(image)
            val threads = ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
            fun draw(): Long {
                val start = threads.currentThreadAllocatedBytes
                root.draw(canvas)
                return threads.currentThreadAllocatedBytes - start
            }
            repeat(1_000) { draw() }
            val perDraw = (0 until 500).sumOf { draw() }.toDouble() / 500
            assertTrue("$perDraw bytes per artwork draw", perDraw < 16)
        } finally {
            view.clear()
            poster.recycle()
            image.recycle()
        }
    }

    @Test
    fun `arrows request previous and next and OK activates once on release`() {
        val view = view()
        val poster = solid(Color.BLUE)
        val moves = ArrayList<Int>()
        var opened = 0
        view.navigate = { moves.add(it) }
        view.activated = { opened++ }
        try {
            view.show(FeaturedSamples.program, "Orbit TV", poster, null)
            FeaturedSamples.layout(view)
            view.isFocusableInTouchMode = true
            assertTrue(view.requestFocusFromTouch())
            for (key in listOf(KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT)) {
                assertTrue(view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key)))
                assertTrue(view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key)))
            }
            assertEquals(listOf(-1, 1), moves)
            assertEquals(view, view.focusSearch(View.FOCUS_LEFT))
            assertEquals(view, view.focusSearch(View.FOCUS_RIGHT))
            assertTrue(view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)))
            assertEquals(0, opened)
            assertTrue(view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER)))
            assertEquals(1, opened)
        } finally {
            view.clear()
            poster.recycle()
        }
    }

    @Test
    fun `real decoded artwork fills from screen top and feathers behind the scrolling grid`() {
        // The real activity needs Choreographer to deliver its first layout.
        ShadowChoreographer.setPaused(false)
        val application = RuntimeEnvironment.getApplication() as HomeTestApplication
        // The real loader must not add transparent letterboxing before Featured crops:
        // it left a top gap and an abrupt bottom edge on the TV despite correct view bounds.
        val original = solid(Color.WHITE)
        val bytes = try {
            ByteArrayOutputStream().use { output ->
                assertTrue(original.compress(Bitmap.CompressFormat.PNG, 100, output))
                output.toByteArray()
            }
        } finally { original.recycle() }
        val uri = Uri.parse("android.resource://com.example.artwork/42")
        shadowOf(application.contentResolver).registerInputStream(uri, ByteArrayInputStream(bytes))
        val adapter = UriContentArtwork(application, OutsideCalls())
        val decode = FutureTask { adapter.load(uri.toString(), 896, 720) { false } }
        Thread(decode, "content-artwork-test").start()
        val poster = checkNotNull(decode.get(5, TimeUnit.SECONDS))
        val program = FeaturedSamples.program.copy(posterUri = "content://sample/poster", watchNextType = WatchNextType.NEW)
        val graph = object : TestHomeGraph(application) {
            override val installedApps = FakeInstalledApps((1..30).map { app("app%02d".format(it)) })
            override val appArrangements = FakeAppArrangements(AppArrangement(
                order = null, hidden = emptyList(),
                favorites = (1..5).map { app("app%02d".format(it)).launchable },
                secondFavorites = (6..10).map { app("app%02d".format(it)).launchable },
            ))
            override val contentSettings = FakeContentSettings(ContentPreferences(watchNextEnabled = true))
            override val tvContent = FakeTvContent(ContentCatalog(watchNext = listOf(program)))
            override val contentArtwork = FakeContentArtwork(mutableMapOf(checkNotNull(program.posterUri) to poster))
            override val appImages = FakeAppImages<Bitmap> { _, _, width, height ->
                Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) }
            }
        }
        application.graph = graph
        val controller = Robolectric.buildActivity(HomeActivity::class.java).setup()
        try {
            repeat(5) { graph.jobs.runAll(); shadowOf(Looper.getMainLooper()).idle() }
            val home = controller.get()
            val body = home.findViewById<HomeBody>(R.id.home_body)
            val grid = home.findViewById<AppTilesView>(R.id.home_favorites)
            val header = home.findViewById<FeaturedContentView>(R.id.home_featured)
            grid.getChildAt(0).requestFocusFromTouch()
            advance(1_000)
            grid.computeScroll()
            body.computeScroll()
            home.findViewById<View>(R.id.home_settings).requestFocus()
            assertEquals(0, grid.scrollY)
            assertEquals(0, body.scrollY)
            assertEquals(body.height, header.height)
            assertEquals(header.headerHeight, grid.top)
            val rootArtwork = home.findViewById<FeaturedArtworkView>(R.id.home_featured_artwork)
            val root = rootArtwork.parent as ViewGroup
            assertEquals(0, rootArtwork.top)
            assertEquals(0, rootArtwork.left)
            assertEquals(root.height, rootArtwork.height)
            assertEquals((root.height * .8f).toInt(), header.artworkHeight)
            assertTrue("Artwork is drawn before the top bar and body", root.indexOfChild(rootArtwork) < root.indexOfChild(body.parent as View))
            val before = render(root, Color.MAGENTA)
            grid.scrollTo(120, 0)
            val after = render(root, Color.MAGENTA)
            try {
                val x = root.width - 4 // Clear of tiles and text, including the top bar's gear.
                assertEquals("The poster starts at screen pixel zero, behind the fixed bar", Color.WHITE, before.getPixel(x, 0))
                val bottom = header.artworkHeight - home.resources.getDimensionPixelSize(R.dimen.home_padding_vertical)
                val y = bottom * 85 / 100
                assertTrue(y > body.top + grid.top)
                val feather = before.getPixel(x, y)
                assertEquals(255, Color.red(feather))
                assertEquals(255, Color.blue(feather))
                assertTrue("The poster must still contribute below the grid's top", Color.green(feather) in 1..254)
                for (line in bottom until root.height) {
                    assertEquals("Wallpaper must be fully visible before bottom overscan at $line", Color.MAGENTA, before.getPixel(x, line))
                }
                for (line in body.top + grid.top until root.height) {
                    assertEquals("Scrolling tiles must not move or clip the feather at $line",
                        before.getPixel(x, line), after.getPixel(x, line))
                }
                val tile = grid.getChildAt(0)
                assertEquals("The grid must be drawn above the featured artwork", Color.BLUE,
                    before.getPixel(body.left + grid.left + tile.left + tile.width / 2, body.top + grid.top + tile.top + tile.height / 2))
                body.scrollTo(0, 120)
                assertEquals(-120f, rootArtwork.translationY)
                body.scrollTo(0, 0)
                graph.contentSettings.save(ContentPreferences())
                shadowOf(Looper.getMainLooper()).idle()
                assertEquals(View.INVISIBLE, rootArtwork.visibility)
                assertEquals(0, grid.top)
                assertEquals(body.height, grid.height)
                val cleared = render(root, Color.MAGENTA)
                try {
                    assertEquals("Clearing a slide clears its root artwork too", Color.MAGENTA, cleared.getPixel(x, 0))
                } finally {
                    cleared.recycle()
                }
            } finally {
                before.recycle()
                after.recycle()
            }
        } finally {
            controller.pause().stop().destroy()
            poster.recycle()
        }
    }

    @Test
    fun `subsequent posters crossfade whole slides for six hundred milliseconds`() {
        val view = view()
        val first = solid(Color.RED)
        val second = solid(Color.BLUE)
        try {
            view.show(FeaturedSamples.program, "First app", first, null)
            FeaturedSamples.layout(view)
            val old = currentSlide(view)
            view.show(FeaturedSamples.program.copy(id = 5, title = "Second film"), "Second app", second, null)
            FeaturedSamples.layout(view)
            val next = currentSlide(view)
            assertTrue(next !== old)
            assertEquals(1f, old.alpha)
            assertEquals(0f, next.alpha)
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals("Delivering queued work must not advance animation time", 0f, next.alpha)
            advance(10) // ValueAnimator establishes its start time on the first frame.
            advance(300)
            assertEquals(View.VISIBLE, old.visibility)
            assertEquals(View.VISIBLE, next.visibility)
            assertTrue("Both full slides must contribute halfway through", next.alpha in .1f.. .9f)
            assertEquals(1f, old.alpha + next.alpha, .001f)
            assertEquals("First app", old.findViewById<TextView>(R.id.home_featured_source).text.toString())
            assertEquals("Second app", next.findViewById<TextView>(R.id.home_featured_source).text.toString())
            val image = render(view)
            try {
                val pixel = image.getPixel(view.width - 4, view.height / 4)
                assertTrue("The rendered poster must contain both frames", Color.red(pixel) > 20 && Color.blue(pixel) > 20)
            } finally {
                image.recycle()
            }
            advance(299)
            assertEquals("The outgoing slide must survive until the full fade duration", View.VISIBLE, old.visibility)
            advance(1)
            assertEquals(View.GONE, old.visibility)
            assertEquals(1f, next.alpha)
            assertEquals("", old.findViewById<TextView>(R.id.home_featured_source).text.toString())
        } finally {
            view.clear()
            first.recycle()
            second.recycle()
        }
    }

    @Test
    fun `clear during a crossfade releases both slides and cannot reveal them later`() {
        val view = view()
        val poster = FeaturedSamples.poster()
        val logo = FeaturedSamples.logo()
        try {
            view.show(FeaturedSamples.program, "Orbit TV", poster, logo)
            FeaturedSamples.layout(view)
            view.show(FeaturedSamples.program.copy(id = 5), "Other", poster, logo)
            advance(200)
            assertEquals(View.VISIBLE, view.getChildAt(0).visibility)
            assertEquals(View.VISIBLE, view.getChildAt(1).visibility)
            assertTrue(currentSlide(view).alpha in .1f.. .9f)
            view.clear()
            advance(1_000)
            assertEquals(View.GONE, view.visibility)
            assertNull(view.program)
            for (index in 0 until view.childCount) {
                val slide = view.getChildAt(index) as ViewGroup
                assertEquals(View.GONE, slide.visibility)
                assertNull(slide.findViewById<ImageView>(R.id.home_featured_logo).drawable)
                for (id in captionIds) assertEquals("", slide.findViewById<TextView>(id).text.toString())
            }
            val image = render(view)
            try {
                assertEquals(Color.TRANSPARENT, image.getPixel(view.width - 4, view.height / 4))
            } finally {
                image.recycle()
            }
            assertFalse("Caller-owned bitmaps may also be used by a content card", poster.isRecycled)
            assertFalse(logo.isRecycled)
            view.show(FeaturedSamples.program, "Orbit TV", poster, logo)
            assertEquals(1f, currentSlide(view).alpha)
            assertEquals(View.VISIBLE, view.visibility)
        } finally {
            view.clear()
            poster.recycle()
            logo.recycle()
        }
    }

    @Test
    fun `short TVs and large fonts omit optional rows rather than clipping text in every language`() {
        val poster = FeaturedSamples.poster()
        val logo = FeaturedSamples.logo()
        try {
            for (screen in TV_SCREENS_IN_EVERY_LANGUAGE) {
                RuntimeEnvironment.setQualifiers(screen.qualifiers)
                RuntimeEnvironment.setFontScale(screen.fontScale)
                val view = view()
                try {
                    val metrics = view.resources.displayMetrics
                    val configuration = view.resources.configuration
                    view.show(FeaturedSamples.program.copy(
                        title = "A title too long for a single line ".repeat(4),
                        episodeTitle = "An episode title too long for its row ".repeat(4),
                        description = FeaturedSamples.program.description!!.repeat(6)), "Orbit TV", poster, logo)
                    FeaturedSamples.layout(view, (configuration.screenWidthDp * metrics.density).toInt(),
                        ((configuration.screenHeightDp - 100) * metrics.density).toInt())
                    assertCaptionsFit(view)
                    assertEquals("The title must remain on $screen", View.VISIBLE,
                        currentSlide(view).findViewById<View>(R.id.home_featured_title).visibility)
                } finally {
                    view.clear()
                }
            }
        } finally {
            RuntimeEnvironment.setQualifiers("en-rUS-$TV_1080P")
            RuntimeEnvironment.setFontScale(1f)
            poster.recycle()
            logo.recycle()
        }
    }

    /** Horizontal ellipsis is deliberate; no glyph's line may be cut vertically or leave overscan. */
    private fun assertCaptionsFit(view: FeaturedContentView) {
        val slide = currentSlide(view)
        val side = view.resources.getDimensionPixelSize(UiR.dimen.screen_padding_horizontal)
        var previousBottom = 0
        for (id in captionIds) {
            val text = slide.findViewById<TextView>(id)
            if (text.visibility != View.VISIBLE) continue
            assertTrue("${text.text}: caption outside side margins", text.left >= side && text.right <= view.width - side)
            assertTrue("${text.text}: caption above/below header", text.top >= 0 && text.bottom <= view.headerHeight)
            assertTrue("${text.text}: caption overlaps previous line", text.top >= previousBottom)
            previousBottom = text.bottom
            val layout = text.layout
            val room = text.height - text.compoundPaddingTop - text.compoundPaddingBottom
            assertTrue("${text.text}: text layout taller than row ($room)", layout.height <= room)
            assertTrue("${text.text}: more lines than fit", layout.lineCount <= text.maxLines)
            val width = text.width - text.compoundPaddingLeft - text.compoundPaddingRight
            for (line in 0 until layout.lineCount) {
                assertTrue("${text.text}: line wider than its caption", layout.getLineMax(line) <= width + .5f)
            }
        }
    }

    private val captionIds = intArrayOf(R.id.home_featured_source, R.id.home_featured_title,
        R.id.home_featured_episode, R.id.home_featured_details, R.id.home_featured_description)
}
