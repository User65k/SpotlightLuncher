package com.luncher.launcher.home

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import com.luncher.domain.content.ContentArtwork
import com.luncher.domain.content.ContentProgram
import com.luncher.domain.content.ContentSourceImages
import com.luncher.domain.content.FakeContentArtwork
import com.luncher.domain.content.FakeContentLauncher
import com.luncher.domain.content.FakeContentSourceImages
import com.luncher.domain.content.WatchNextType
import com.luncher.domain.jobs.JobPriority
import com.luncher.domain.jobs.ManualJobs
import com.luncher.launcher.testing.TV_1080P
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.shadows.ShadowToast
import java.time.Duration
import kotlin.math.abs

/** Image work and result delivery are separate steps; no installed apps, network or real waits. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-rUS-$TV_1080P")
class HomeFeaturedTest {
    private lateinit var fixture: Fixture

    @Before
    fun setUp() {
        // Pausing the Looper alone does not stop Choreographer advancing the clock as it drains
        // a fade. Jobs and result delivery must not silently spend the next rotation's time.
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(10))
        fixture = Fixture()
    }

    @After
    fun tearDown() {
        fixture.close()
    }

    private fun program(id: Long, owner: String = "tv.movies") = ContentProgram(id, owner, "Film $id", "movies://play/$id",
        posterUri = "content://posters/$id", watchNextType = WatchNextType.NEW)

    @Test
    fun `start waits for fresh access checked candidates and an actual viewport`() {
        val f = fixture
        val first = f.poster(program(1))
        f.resize(0, 0)
        f.controller.show(listOf(first), emptyMap())
        f.controller.start()
        f.controller.layout()
        assertEquals(0, f.jobs.pending)
        f.controller.show(listOf(first), emptyMap())
        assertEquals(View.INVISIBLE, f.view.visibility)
        assertEquals(0, f.jobs.pending)
        f.resize(1920, 900)
        assertEquals(listOf(JobPriority.FEATURED_ARTWORK), f.jobs.pendingPriorities())
        f.complete()
        assertEquals(first, f.view.program)
        f.controller.stop()
        f.controller.start()
        f.controller.layout()
        f.advance(60_000)
        assertEquals(0, f.jobs.pending)
        assertEquals(View.GONE, f.view.visibility)
        f.controller.show(listOf(first), emptyMap())
        assertEquals(1, f.jobs.pending)
        f.complete()
        assertEquals(first, f.view.program)
    }

    @Test
    fun `slideshow selection visibility filtering and stopping never own shared cache retention`() {
        val f = fixture
        val first = f.poster(program(1))
        f.start(listOf(first))
        f.complete()
        f.controller.show(emptyList(), emptyMap())
        f.controller.layout()
        f.complete()
        f.controller.stop()
        f.jobs.runAll()
        f.idle()
        assertTrue("only HomeContent has the complete eligible catalog", f.artwork.retained.isEmpty())
        assertTrue("fake fixtures remain reusable after the consumer closes", f.artwork.images.containsKey(checkNotNull(first.posterUri)))
    }

    @Test
    fun `initial poster and source logo must both finish and be delivered before anything appears`() {
        val f = fixture
        val first = f.poster(program(1))
        val logo = f.bitmap()
        f.sources.images[first.packageName] = logo
        f.start(listOf(first), mapOf(first.packageName to "Movies"))
        assertEquals(View.INVISIBLE, f.view.visibility)
        assertNull(f.view.program)
        assertTrue(f.jobs.runNext())
        assertEquals(View.INVISIBLE, f.view.visibility)
        assertEquals(0, f.jobs.pending)
        f.idle()
        assertEquals(View.INVISIBLE, f.view.visibility)
        assertEquals(listOf(JobPriority.FEATURED_ARTWORK), f.jobs.pendingPriorities())
        assertTrue(f.jobs.runNext())
        assertEquals(View.INVISIBLE, f.view.visibility)
        f.idle()
        assertEquals(View.VISIBLE, f.view.visibility)
        assertEquals(first, f.view.program)
        assertSame(logo, f.shownLogo())
        assertEquals("Movies", f.shownText(R.id.home_featured_source))
        assertEquals(1, f.artwork.requests.size)
        assertEquals(1, f.sources.requests.size)
        assertTrue(f.sources.requests.single().size in 1..512)
        assertEquals(f.view.resources.getDimensionPixelSize(R.dimen.home_featured_logo_size).coerceIn(1, 512), f.sources.requests.single().size)
    }

    @Test
    fun `root artwork uses eighty percent of the screen for loading without enlarging the body caption or grid`() {
        val f = fixture
        val artwork = FeaturedArtworkView(f.context)
        artwork.measure(View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY))
        artwork.layout(0, 0, 1920, 1080)
        f.view.placeArtworkIn(artwork)
        val first = f.poster(program(1))
        f.start(listOf(first))
        assertEquals(View.INVISIBLE, artwork.visibility)
        f.complete()
        f.resize(1920, 900)
        assertEquals(900, f.view.measuredHeight)
        assertEquals(360, f.view.headerHeight)
        assertEquals(864, f.view.artworkHeight)
        val request = f.artwork.requests.single()
        assertTrue(abs(request.width.toDouble() / request.height - f.view.artworkWidth.toDouble() / 864) < .01)
        assertEquals(View.VISIBLE, artwork.visibility)
        f.controller.stop()
        assertEquals(View.INVISIBLE, artwork.visibility)
        assertNull(f.view.program)
        f.controller.start()
        f.controller.layout()
        assertEquals("No root poster returns before access is checked again", View.INVISIBLE, artwork.visibility)
        assertEquals(0, f.jobs.pending)
    }

    @Test
    fun `poster precedes thumbnail and every fallback and branding image is a separate low priority job`() {
        val f = fixture
        val first = program(1).copy(thumbnailUri = "https://pictures.example/thumb.png", logoUri = "android.resource://tv.movies/logo")
        f.artwork.images[first.thumbnailUri!!] = f.bitmap()
        val logo = f.bitmap()
        f.artwork.images[first.logoUri!!] = logo
        f.start(listOf(first))
        f.step()
        assertEquals(listOf(first.posterUri), f.artwork.requests.map { it.uri })
        assertEquals(listOf(JobPriority.FEATURED_ARTWORK), f.jobs.pendingPriorities())
        assertEquals(View.INVISIBLE, f.view.visibility)
        f.step()
        assertEquals(listOf(first.posterUri, first.thumbnailUri), f.artwork.requests.map { it.uri })
        assertEquals(View.INVISIBLE, f.view.visibility)
        assertEquals(listOf(JobPriority.FEATURED_ARTWORK), f.jobs.pendingPriorities())
        f.step()
        assertEquals(listOf(first.posterUri, first.thumbnailUri, first.logoUri), f.artwork.requests.map { it.uri })
        assertTrue(f.sources.requests.isEmpty())
        assertSame(logo, f.shownLogo())
        val logoRequest = f.artwork.requests.last()
        assertEquals(logoRequest.width, logoRequest.height)
        assertTrue(logoRequest.width in 1..512)
    }

    @Test
    fun `a refused published logo falls back to the source app and a missing logo still names its source`() {
        val f = fixture
        val first = f.poster(program(1).copy(logoUri = "content://branding/missing"))
        val logo = f.bitmap()
        f.sources.images[first.packageName] = logo
        f.start(listOf(first), mapOf(first.packageName to "Movies"))
        f.step()
        f.step()
        assertEquals(View.INVISIBLE, f.view.visibility)
        assertEquals(1, f.jobs.pending)
        f.step()
        assertSame(logo, f.shownLogo())
        assertEquals(1, f.sources.requests.size)
        f.controller.stop()
        f.sources.images.clear()
        f.start(listOf(first), emptyMap())
        f.complete()
        assertEquals(View.VISIBLE, f.view.visibility)
        assertNull(f.shownLogo())
        assertEquals(first.packageName, f.shownText(R.id.home_featured_source))
    }

    @Test
    fun `unsupported and duplicate URIs never cause file access or duplicate poster jobs`() {
        val f = fixture
        val unsupported = program(1).copy(posterUri = "file:///private/poster", thumbnailUri = "ftp://pictures.example/poster")
        val first = program(2).copy(posterUri = "file:///private/other", thumbnailUri = "http://pictures.example/thumb",
            logoUri = "file:///private/logo")
        f.artwork.images[first.thumbnailUri!!] = f.bitmap()
        f.start(listOf(unsupported, first))
        f.complete()
        assertEquals(listOf(first.thumbnailUri), f.artwork.requests.map { it.uri })
        assertEquals(first, f.view.program)
        assertEquals(1, f.sources.requests.size)
        f.controller.stop()
        val duplicate = program(3).copy(thumbnailUri = program(3).posterUri)
        f.start(listOf(duplicate))
        f.complete()
        assertEquals(1, f.artwork.requests.count { it.uri == duplicate.posterUri })
        assertEquals(View.GONE, f.view.visibility)
    }

    @Test
    fun `broken candidates are skipped once and a lone surviving slide has no rotation timer`() {
        val f = fixture
        val broken = program(1).copy(thumbnailUri = "https://pictures.example/broken")
        val survivor = f.poster(program(2))
        f.start(listOf(broken, survivor))
        f.complete()
        assertEquals(survivor, f.view.program)
        assertEquals(listOf(broken.posterUri, broken.thumbnailUri, survivor.posterUri), f.artwork.requests.map { it.uri })
        val requests = f.artwork.requests.size
        f.advance(80_000)
        assertEquals(0, f.jobs.pending)
        f.controller.show(listOf(broken.copy(), survivor.copy()), emptyMap())
        repeat(5) { f.controller.layout() }
        f.complete()
        assertEquals(requests, f.artwork.requests.size)
        assertFalse(f.hasPendingCallbacks())
    }

    @Test
    fun `all failed posters stay gone without retries until input size or session changes`() {
        val f = fixture
        val first = program(1)
        f.start(listOf(first))
        f.complete()
        assertEquals(View.GONE, f.view.visibility)
        assertTrue(f.sources.requests.isEmpty())
        repeat(4) {
            f.controller.show(listOf(first.copy()), emptyMap())
            f.controller.layout()
        }
        f.advance(80_000)
        assertEquals(0, f.jobs.pending)
        assertEquals(1, f.artwork.requests.size)
        f.resize(1280, 700)
        f.complete()
        assertEquals(2, f.artwork.requests.size)
        f.controller.show(listOf(first.copy(title = "Changed")), emptyMap())
        f.complete()
        assertEquals(3, f.artwork.requests.size)
        f.controller.stop()
        f.start(listOf(first))
        f.complete()
        assertEquals(4, f.artwork.requests.size)
    }

    @Test
    fun `rotation waits ten seconds and keeps the valid complete slide during late artwork and logo`() {
        val f = fixture
        val first = f.poster(program(1))
        val second = f.poster(program(2))
        f.start(listOf(first, second))
        f.complete()
        f.advance(9_999)
        assertEquals(0, f.jobs.pending)
        f.advance(1)
        assertEquals(listOf(JobPriority.FEATURED_ARTWORK), f.jobs.pendingPriorities())
        f.advance(30_000)
        assertEquals(1, f.jobs.pending)
        assertEquals(first, f.view.program)
        f.step()
        assertEquals(first, f.view.program)
        assertEquals(1, f.jobs.pending)
        val readyAt = SystemClock.uptimeMillis()
        f.step()
        assertEquals(second, f.view.program)
        assertEquals("Delivering a complete slide must not advance the clock", readyAt, SystemClock.uptimeMillis())
        f.advance(9_999)
        assertEquals(0, f.jobs.pending)
        f.advance(1)
        assertEquals(1, f.jobs.pending)
        f.complete()
        assertEquals(first, f.view.program)
    }

    @Test
    fun `Watch Next and channel programs with the same package and row id both rotate and navigate`() {
        val f = fixture
        val watchNext = f.poster(program(1))
        val channel = f.poster(watchNext.copy(watchNextType = null, title = "Channel film", intentUri = "movies://channel/1",
            posterUri = "content://channel-posters/1"))
        f.start(listOf(watchNext, channel))
        f.complete()
        assertEquals(watchNext, f.view.program)
        f.advance(10_000)
        assertEquals(1, f.jobs.pending)
        f.complete()
        assertEquals(channel, f.view.program)
        f.advance(10_000)
        f.complete()
        assertEquals(watchNext, f.view.program)
        f.focus()
        for ((direction, expected) in listOf(1 to channel, -1 to watchNext)) {
            f.navigate(direction)
            assertEquals(1, f.jobs.pending)
            f.complete()
            assertEquals(expected, f.view.program)
            f.activate()
        }
        assertEquals(listOf(channel, watchNext), f.launcher.opened)
        assertFalse(f.hasPendingCallbacks())
    }

    @Test
    fun `removing a Watch Next slide clears it even when a channel has the same package and row id`() {
        val f = fixture
        val watchNext = f.poster(program(1))
        val channel = f.poster(watchNext.copy(watchNextType = null, title = "Channel film", intentUri = "movies://channel/1",
            posterUri = "content://channel-posters/1"))
        f.start(listOf(watchNext, channel))
        f.complete()
        f.focus()
        f.controller.show(listOf(channel), emptyMap())
        assertNull(f.view.program)
        assertEquals(View.INVISIBLE, f.view.visibility)
        assertFalse(f.view.hasFocus())
        f.complete()
        assertEquals(channel, f.view.program)
        assertEquals(1, f.visibleSlides())
    }

    @Test
    fun `a Watch Next type update keeps the same focused slide without reloading its images`() {
        val f = fixture
        val first = f.poster(program(1))
        f.start(listOf(first))
        f.complete()
        f.focus()
        val updated = first.copy(watchNextType = WatchNextType.NEXT)
        f.controller.show(listOf(updated), emptyMap())
        assertEquals(updated, f.view.program)
        assertTrue(f.view.hasFocus())
        assertEquals(1, f.visibleSlides())
        assertEquals(1, f.artwork.requests.size)
        assertEquals(1, f.sources.requests.size)
        assertEquals(0, f.jobs.pending)
        assertFalse(f.hasPendingCallbacks())
    }

    @Test
    fun `a broken rotation target is not retried and stops rotation once only the current slide survives`() {
        val f = fixture
        val first = f.poster(program(1))
        val broken = program(2)
        f.start(listOf(first, broken))
        f.complete()
        f.advance(10_000)
        f.complete()
        assertEquals(first, f.view.program)
        assertEquals(1, f.artwork.requests.count { it.uri == broken.posterUri })
        f.advance(80_000)
        assertEquals(0, f.jobs.pending)
        assertFalse(f.hasPendingCallbacks())
    }

    @Test
    fun `equal catalog names and layout notifications neither reload nor postpone rotation`() {
        val f = fixture
        val first = f.poster(program(1))
        val second = f.poster(program(2))
        val names = mapOf(first.packageName to "Movies")
        f.start(listOf(first, second), names)
        repeat(4) { f.controller.show(listOf(first.copy(), second.copy()), names.toMap()); f.controller.layout() }
        assertEquals(1, f.jobs.pending)
        f.complete()
        val requests = f.artwork.requests.size
        f.advance(5_000)
        repeat(4) { f.controller.show(listOf(first.copy(), second.copy()), names.toMap()); f.controller.layout() }
        assertEquals(requests, f.artwork.requests.size)
        f.advance(5_000)
        assertEquals(1, f.jobs.pending)
        f.complete()
        assertEquals(second, f.view.program)
    }

    @Test
    fun `resize cancels old posted results and requests ratio preserving bounded measured artwork`() {
        val f = fixture
        val first = f.poster(program(1))
        f.resize(7680, 4320)
        f.start(listOf(first))
        assertTrue(f.jobs.runNext())
        val large = f.artwork.requests.single()
        assertTrue(large.width in 1..1280)
        assertTrue(large.height in 1..720)
        assertTrue(large.width.toLong() * large.height <= 1_000_000)
        val expectedRatio = f.view.artworkWidth.toDouble() / f.view.artworkHeight
        assertTrue(abs(large.width.toDouble() / large.height - expectedRatio) < .1)
        f.resize(1280, 700)
        f.idle()
        assertEquals(View.INVISIBLE, f.view.visibility)
        assertEquals(1, f.jobs.pending)
        f.complete()
        assertEquals(first, f.view.program)
        val resized = f.artwork.requests.last()
        assertTrue(resized.height < large.height)
        assertEquals(f.view.artworkWidth, resized.width)
        assertEquals(f.view.artworkHeight, resized.height)
        assertEquals(1, f.sources.requests.size)
        assertEquals(2, f.artwork.requests.size)
    }

    @Test
    fun `resize during a running decode marks it stopped before queuing the new geometry`() {
        val f = fixture
        val first = f.poster(program(1))
        f.start(listOf(first))
        f.duringArtwork = { _, stopped ->
            assertFalse(stopped())
            f.resize(1280, 700)
            assertTrue(stopped())
        }
        assertTrue(f.jobs.runNext())
        f.duringArtwork = null
        assertFalse(f.hasPendingCallbacks())
        assertEquals(1, f.jobs.pending)
        f.complete()
        assertEquals(first, f.view.program)
        assertEquals(2, f.artwork.requests.size)
        assertEquals(f.view.artworkWidth, f.artwork.requests.last().width)
        assertEquals(1, f.sources.requests.size)
    }

    @Test
    fun `resize keeps the old ready header until its newly sized replacement is complete`() {
        val f = fixture
        val first = f.poster(program(1))
        f.start(listOf(first))
        f.complete()
        f.resize(1280, 700)
        assertEquals(View.VISIBLE, f.view.visibility)
        assertEquals(first, f.view.program)
        f.step()
        assertEquals(first, f.view.program)
        f.step()
        assertEquals(first, f.view.program)
        assertEquals(2, f.artwork.requests.size)
    }

    @Test
    fun `filtering a shown program removes it at once while an allowed replacement loads`() {
        val f = fixture
        val first = f.poster(program(1))
        val second = f.poster(program(2))
        f.start(listOf(first, second))
        f.complete()
        f.advance(10_000)
        assertTrue(f.jobs.runNext()) // the next poster has posted a result but is not delivered
        f.controller.show(listOf(second), emptyMap())
        assertEquals(View.INVISIBLE, f.view.visibility)
        assertNull(f.view.program)
        f.idle()
        assertEquals(1, f.jobs.pending)
        f.complete()
        assertEquals(second, f.view.program)
    }

    @Test
    fun `removing an outgoing slide during a crossfade drops forbidden image references immediately`() {
        val f = fixture
        val first = f.poster(program(1))
        val second = f.poster(program(2))
        f.start(listOf(first, second))
        f.complete()
        f.advance(10_000)
        f.complete()
        assertEquals(2, f.visibleSlides())
        f.advance(10) // The first frame establishes ValueAnimator's start time.
        f.advance(300)
        assertEquals(2, f.visibleSlides())
        assertTrue("Filter while both posters actually contribute", f.slide().alpha in .1f.. .9f)
        f.controller.show(listOf(second), emptyMap())
        assertEquals(second, f.view.program)
        assertEquals(View.VISIBLE, f.view.visibility)
        assertEquals(1, f.visibleSlides())
        assertEquals(0, f.jobs.pending)
        assertEquals(1f, f.slide().alpha)
        f.advance(1_000)
        assertEquals(second, f.view.program)
        assertEquals(1, f.visibleSlides())
        assertFalse(f.hasPendingCallbacks())
    }

    @Test
    fun `empty filtered input cancels queued work and clears a ready slide without a stale restart`() {
        val f = fixture
        val first = f.poster(program(1))
        val second = f.poster(program(2))
        f.start(listOf(first, second))
        f.complete()
        f.advance(10_000)
        assertEquals(1, f.jobs.pending)
        f.controller.show(emptyList(), emptyMap())
        assertEquals(0, f.jobs.pending)
        assertEquals(View.GONE, f.view.visibility)
        assertNull(f.shownLogo())
        f.controller.layout()
        f.advance(80_000)
        assertEquals(0, f.jobs.pending)
        f.controller.show(listOf(first), emptyMap())
        f.complete()
        assertEquals(first, f.view.program)
    }

    @Test
    fun `filtering during a running noncooperative decode marks it stopped and discards its result`() {
        val f = fixture
        val first = f.poster(program(1))
        val second = f.poster(program(2))
        f.start(listOf(first))
        f.duringArtwork = { _, stopped ->
            assertFalse(stopped())
            f.controller.show(listOf(second), emptyMap())
            assertTrue(stopped())
        }
        assertTrue(f.jobs.runNext())
        f.duringArtwork = null
        f.idle()
        assertNull(f.view.program)
        assertEquals(1, f.jobs.pending)
        f.complete()
        assertEquals(second, f.view.program)
        assertEquals(1, f.sources.requests.size)
    }

    @Test
    fun `scrolling away cancels work and timers but keeps a ready header and its measured space`() {
        val f = fixture
        val first = f.poster(program(1))
        val second = f.poster(program(2))
        f.start(listOf(first, second))
        f.complete()
        val height = f.view.measuredHeight
        f.advance(10_000)
        assertTrue(f.jobs.runNext())
        f.scroll(1)
        f.idle()
        f.advance(80_000)
        assertEquals(0, f.jobs.pending)
        assertEquals(first, f.view.program)
        assertEquals(View.VISIBLE, f.view.visibility)
        assertEquals(height, f.view.measuredHeight)
        f.controller.show(listOf(first.copy(), second.copy()), emptyMap())
        f.controller.layout()
        assertEquals(0, f.jobs.pending)
        f.scroll(0)
        assertEquals(1, f.jobs.pending)
        f.complete()
        assertEquals(second, f.view.program)
    }

    @Test
    fun `a result arriving before the scroll listener still cannot start more offscreen work`() {
        val f = fixture
        val first = f.poster(program(1))
        f.start(listOf(first))
        assertTrue(f.jobs.runNext())
        f.body.scrollTo(0, 20) // tree listener has not delivered controller.layout yet
        f.idle()
        assertEquals(0, f.jobs.pending)
        assertFalse(f.hasPendingCallbacks())
        assertTrue(f.sources.requests.isEmpty())
        assertEquals(View.INVISIBLE, f.view.visibility)
        f.scroll(0)
        f.complete()
        assertEquals(first, f.view.program)
    }

    @Test
    fun `scrolling before a first load pauses it until the viewport returns while keeping caption space`() {
        val f = fixture
        val first = f.poster(program(1))
        f.scroll(10)
        f.start(listOf(first))
        f.advance(80_000)
        assertEquals(0, f.jobs.pending)
        assertEquals(View.INVISIBLE, f.view.visibility)
        f.scroll(0)
        assertEquals(1, f.jobs.pending)
        f.complete()
        assertEquals(first, f.view.program)
    }

    @Test
    fun `filter changes while scrolled clear a forbidden header but start no replacement work`() {
        val f = fixture
        val first = f.poster(program(1))
        val second = f.poster(program(2))
        f.start(listOf(first, second))
        f.complete()
        f.scroll(100)
        f.controller.show(listOf(second), emptyMap())
        assertEquals(View.INVISIBLE, f.view.visibility)
        assertEquals(0, f.jobs.pending)
        f.advance(80_000)
        f.scroll(0)
        f.complete()
        assertEquals(second, f.view.program)
    }

    @Test
    fun `stop cancels queued work and timer and ignores catalog and layout notifications`() {
        val f = fixture
        val first = f.poster(program(1))
        val second = f.poster(program(2))
        f.start(listOf(first, second))
        f.complete()
        f.advance(10_000)
        f.controller.stop()
        assertEquals(0, f.jobs.pending)
        assertEquals(View.GONE, f.view.visibility)
        f.controller.show(listOf(first, second), emptyMap())
        f.controller.layout()
        f.advance(80_000)
        assertEquals(0, f.jobs.pending)
        assertEquals(1, f.artwork.requests.size)
        assertFalse(f.hasPendingCallbacks())
    }

    @Test
    fun `stop during a running poster or logo marks it stopped and prevents even posting its result`() {
        val f = fixture
        val first = f.poster(program(1))
        f.start(listOf(first))
        f.duringArtwork = { _, stopped ->
            f.controller.stop()
            assertTrue(stopped())
        }
        assertTrue(f.jobs.runNext())
        f.duringArtwork = null
        assertFalse(f.hasPendingCallbacks())
        f.idle()
        assertEquals(View.GONE, f.view.visibility)
        assertEquals(0, f.jobs.pending)
        f.start(listOf(first))
        f.step()
        f.duringSource = { stopped ->
            f.controller.stop()
            assertTrue(stopped())
        }
        assertTrue(f.jobs.runNext())
        f.duringSource = null
        assertFalse(f.hasPendingCallbacks())
        f.idle()
        assertEquals(View.GONE, f.view.visibility)
        assertNull(f.view.program)
    }

    @Test
    fun `stop removes already posted logo results before the main queue runs`() {
        val f = fixture
        val first = f.poster(program(1))
        f.sources.images[first.packageName] = f.bitmap()
        f.start(listOf(first))
        f.step()
        assertTrue(f.jobs.runNext())
        assertTrue(f.hasPendingCallbacks())
        f.controller.stop()
        assertFalse(f.hasPendingCallbacks())
        f.idle()
        assertEquals(View.GONE, f.view.visibility)
        assertNull(f.view.program)
        assertNull(f.shownLogo())
    }

    @Test
    fun `manual previous and next wrap while focused without starting automatic rotation`() {
        val f = fixture
        val first = f.poster(program(1))
        val second = f.poster(program(2))
        val third = f.poster(program(3))
        f.start(listOf(first, second, third))
        f.complete()
        f.focus()
        for ((direction, expected) in listOf(-7 to third, 4 to first, 1 to second, -1 to first)) {
            f.navigate(direction)
            assertEquals(1, f.jobs.pending)
            f.complete()
            assertEquals(expected, f.view.program)
        }
        f.advance(100_000)
        assertEquals(0, f.jobs.pending)
        assertFalse(f.hasPendingCallbacks())
    }

    @Test
    fun `zero direction and manual navigation of a lone slide leave no work or timer`() {
        val f = fixture
        val first = f.poster(program(1))
        f.navigate(1)
        f.start(listOf(first))
        f.complete()
        f.focus()
        f.navigate(0)
        f.navigate(-1)
        f.navigate(1)
        f.complete()
        assertEquals(first, f.view.program)
        assertEquals(1, f.artwork.requests.size)
        assertFalse(f.hasPendingCallbacks())
    }

    @Test
    fun `previous skips unsupported and broken targets in the same direction without retrying them`() {
        val f = fixture
        val first = f.poster(program(1))
        val second = f.poster(program(2))
        val broken = program(3).copy(thumbnailUri = "content://thumbnails/broken")
        val unsupported = program(4).copy(posterUri = "file:///private/poster")
        f.start(listOf(first, second, broken, unsupported))
        f.complete()
        f.focus()
        f.navigate(-1)
        f.complete()
        assertEquals(second, f.view.program)
        assertEquals(listOf(first.posterUri, broken.posterUri, broken.thumbnailUri, second.posterUri),
            f.artwork.requests.map { it.uri })
        f.navigate(-1)
        f.complete()
        assertEquals(first, f.view.program)
        f.navigate(-1)
        f.complete()
        assertEquals(second, f.view.program)
        assertEquals(1, f.artwork.requests.count { it.uri == broken.posterUri })
        assertEquals(1, f.artwork.requests.count { it.uri == broken.thumbnailUri })
        assertFalse(f.hasPendingCallbacks())
    }

    @Test
    fun `manual previous replaces an automatic target using the shown slide rather than the pending one`() {
        val f = fixture
        val first = f.poster(program(1))
        val second = f.poster(program(2))
        val third = f.poster(program(3))
        f.start(listOf(first, second, third))
        f.complete()
        f.advance(10_000)
        assertTrue(f.jobs.runNext())
        f.navigate(-1)
        f.idle()
        assertEquals(first, f.view.program)
        assertEquals(1, f.jobs.pending)
        f.complete()
        assertEquals(third, f.view.program)
        assertEquals(listOf(first.posterUri, second.posterUri, third.posterUri), f.artwork.requests.map { it.uri })
        assertEquals(2, f.sources.requests.size)
    }

    @Test
    fun `rapid navigation steps from the pending manual target and drops queued and posted old work`() {
        val f = fixture
        val first = f.poster(program(1))
        val second = f.poster(program(2))
        val third = f.poster(program(3))
        f.start(listOf(first, second, third))
        f.complete()
        f.focus()
        f.navigate(1) // second is queued
        f.navigate(1) // third replaces second before its job runs
        assertEquals(1, f.jobs.pending)
        assertTrue(f.jobs.runNext()) // third's poster has posted a result
        f.navigate(-1) // second replaces that posted result
        f.idle()
        assertEquals(first, f.view.program)
        assertEquals(1, f.jobs.pending)
        f.complete()
        assertEquals(second, f.view.program)
        assertEquals(listOf(first.posterUri, third.posterUri, second.posterUri), f.artwork.requests.map { it.uri })
        assertEquals(2, f.sources.requests.size)
        f.navigate(1)
        f.navigate(-1) // returning to the shown slide needs no reload
        assertEquals(0, f.jobs.pending)
        assertEquals(second, f.view.program)
        assertFalse(f.hasPendingCallbacks())
    }

    @Test
    fun `rapid navigation around to the shown slide cancels the pending selection`() {
        val f = fixture
        val first = f.poster(program(1))
        val second = f.poster(program(2))
        f.start(listOf(first, second))
        f.complete()
        f.focus()
        f.navigate(1)
        f.navigate(1)
        f.complete()
        assertEquals(first, f.view.program)
        assertEquals(1, f.artwork.requests.size)
        assertFalse(f.hasPendingCallbacks())
    }

    @Test
    fun `a newer manual selection stops a running noncooperative decode and ignores its result`() {
        val f = fixture
        val first = f.poster(program(1))
        val second = f.poster(program(2))
        val third = f.poster(program(3))
        f.start(listOf(first, second, third))
        f.complete()
        f.focus()
        f.navigate(1)
        f.duringArtwork = { _, stopped ->
            assertFalse(stopped())
            f.navigate(1)
            assertTrue(stopped())
        }
        assertTrue(f.jobs.runNext())
        f.duringArtwork = null
        assertFalse(f.hasPendingCallbacks())
        assertEquals(1, f.jobs.pending)
        f.complete()
        assertEquals(third, f.view.program)
        assertEquals(listOf(first.posterUri, second.posterUri, third.posterUri), f.artwork.requests.map { it.uri })
        assertEquals(2, f.sources.requests.size)
    }

    @Test
    fun `focus pauses rotation and blur starts a full ten seconds rather than the time left`() {
        val f = fixture
        val first = f.poster(program(1))
        val second = f.poster(program(2))
        f.start(listOf(first, second))
        f.complete()
        f.advance(6_000)
        f.focus()
        repeat(4) { f.controller.layout() }
        f.advance(100_000)
        assertEquals(first, f.view.program)
        assertEquals(0, f.jobs.pending)
        assertFalse(f.hasPendingCallbacks())
        f.blur()
        f.advance(9_999)
        assertEquals(0, f.jobs.pending)
        f.advance(1)
        assertEquals(1, f.jobs.pending)
        f.complete()
        assertEquals(second, f.view.program)
    }

    @Test
    fun `focus cancels an already queued automatic target instead of resuming it immediately on blur`() {
        val f = fixture
        val first = f.poster(program(1))
        val second = f.poster(program(2))
        f.start(listOf(first, second))
        f.complete()
        f.advance(10_000)
        assertEquals(1, f.jobs.pending)
        f.focus()
        assertEquals(0, f.jobs.pending)
        f.controller.layout()
        f.complete()
        assertEquals(first, f.view.program)
        f.blur()
        f.advance(9_999)
        assertEquals(0, f.jobs.pending)
        f.advance(1)
        f.complete()
        assertEquals(second, f.view.program)
    }

    @Test
    fun `focus removes an already posted automatic logo result before it can switch the slide`() {
        val f = fixture
        val first = f.poster(program(1))
        val second = f.poster(program(2))
        f.start(listOf(first, second))
        f.complete()
        f.advance(10_000)
        f.step()
        assertTrue(f.jobs.runNext())
        assertTrue(f.hasPendingCallbacks())
        f.focus()
        assertFalse(f.hasPendingCallbacks())
        f.idle()
        f.advance(100_000)
        assertEquals(first, f.view.program)
        assertEquals(0, f.jobs.pending)
        f.blur()
        f.advance(9_999)
        assertEquals(0, f.jobs.pending)
        f.advance(1)
        f.complete()
        assertEquals(second, f.view.program)
    }

    @Test
    fun `focus stops running automatic poster and logo jobs before their late results can post`() {
        val f = fixture
        val first = f.poster(program(1))
        val second = f.poster(program(2))
        f.start(listOf(first, second))
        f.complete()
        f.advance(10_000)
        f.duringArtwork = { _, stopped ->
            assertFalse(stopped())
            f.focus()
            assertTrue(stopped())
        }
        assertTrue(f.jobs.runNext())
        f.duringArtwork = null
        assertFalse(f.hasPendingCallbacks())
        f.complete()
        assertEquals(first, f.view.program)
        assertEquals(1, f.sources.requests.size)
        f.blur()
        f.advance(10_000)
        f.step()
        f.duringSource = { stopped ->
            assertFalse(stopped())
            f.focus()
            assertTrue(stopped())
        }
        assertTrue(f.jobs.runNext())
        f.duringSource = null
        f.complete()
        assertEquals(first, f.view.program)
        assertEquals(0, f.jobs.pending)
        assertFalse(f.hasPendingCallbacks())
    }

    @Test
    fun `blur preserves a manual load and its completion starts a full ten second interval`() {
        val f = fixture
        val first = f.poster(program(1))
        val second = f.poster(program(2))
        f.start(listOf(first, second))
        f.complete()
        f.focus()
        f.navigate(-1)
        f.step()
        f.blur()
        assertEquals(1, f.jobs.pending)
        f.advance(30_000)
        assertEquals(first, f.view.program)
        assertEquals(1, f.jobs.pending)
        f.complete()
        assertEquals(second, f.view.program)
        f.advance(9_999)
        assertEquals(0, f.jobs.pending)
        f.advance(1)
        assertEquals(1, f.jobs.pending)
        f.complete()
        assertEquals(first, f.view.program)
    }

    @Test
    fun `focus preserves a manual result already posted before focus arrived`() {
        val f = fixture
        val first = f.poster(program(1))
        val second = f.poster(program(2))
        f.start(listOf(first, second))
        f.complete()
        f.navigate(1)
        assertTrue(f.jobs.runNext())
        f.focus()
        f.complete()
        assertEquals(second, f.view.program)
        f.advance(100_000)
        assertEquals(0, f.jobs.pending)
        assertFalse(f.hasPendingCallbacks())
    }

    @Test
    fun `scrolling away and back preserves a manual previous requests fallback direction`() {
        val f = fixture
        val first = f.poster(program(1))
        val second = f.poster(program(2))
        val broken = program(3)
        f.start(listOf(first, second, broken))
        f.complete()
        f.navigate(-1)
        f.scroll(20)
        assertEquals(0, f.jobs.pending)
        f.scroll(0)
        f.complete()
        assertEquals(second, f.view.program)
        assertEquals(listOf(first.posterUri, broken.posterUri, second.posterUri), f.artwork.requests.map { it.uri })
    }

    @Test
    fun `activation opens only the shown program and uses the existing unavailable toast on refusal`() {
        val f = fixture
        val first = f.poster(program(1))
        val second = f.poster(program(2))
        f.activate()
        f.start(listOf(first, second))
        f.activate()
        assertTrue(f.launcher.opened.isEmpty())
        f.complete()
        f.focus()
        f.navigate(1)
        f.activate()
        assertEquals(listOf(first), f.launcher.opened)
        f.complete()
        f.activate()
        assertEquals(listOf(first, second), f.launcher.opened)
        f.launcher.available = false
        f.activate()
        assertEquals(listOf(first, second, second), f.launcher.opened)
        assertEquals(f.context.getString(R.string.home_content_unavailable), ShadowToast.getTextOfLatestToast())
        assertNull(shadowOf(f.context).nextStartedActivity)
        f.controller.stop()
        f.navigate(1)
        f.activate()
        f.controller.layout()
        assertEquals(3, f.launcher.opened.size)
        assertEquals(0, f.jobs.pending)
        assertFalse(f.hasPendingCallbacks())
    }

    @Test
    fun `focused caption updates keep the same program and images without a fade or reload`() {
        val f = fixture
        val first = f.poster(program(1))
        val second = f.poster(program(2))
        val logo = f.bitmap()
        f.sources.images[first.packageName] = logo
        f.start(listOf(first, second))
        f.complete()
        f.focus()
        val updated = first.copy(title = "Updated title", description = "Updated description", episodeTitle = "Updated episode")
        f.controller.show(listOf(updated, second), mapOf(first.packageName to "Renamed source"))
        assertTrue(f.view.hasFocus())
        assertEquals(updated, f.view.program)
        assertEquals("Updated title", f.shownText(R.id.home_featured_title))
        assertEquals("Renamed source", f.shownText(R.id.home_featured_source))
        assertSame(logo, f.shownLogo())
        assertEquals(1, f.visibleSlides())
        assertEquals(1, f.artwork.requests.size)
        assertEquals(1, f.sources.requests.size)
        assertEquals(0, f.jobs.pending)
        f.activate()
        assertEquals(listOf(updated), f.launcher.opened)
        f.advance(100_000)
        assertFalse(f.hasPendingCallbacks())
    }

    @Test
    fun `focused artwork URI changes refresh the current program without losing focus or fading old slides`() {
        val f = fixture
        val first = f.poster(program(1))
        f.start(listOf(first))
        f.complete()
        f.focus()
        val poster = first.copy(posterUri = "content://posters/revised")
        val thumbnail = poster.copy(thumbnailUri = "content://thumbnails/revised")
        val logo = thumbnail.copy(logoUri = "content://logos/revised")
        f.artwork.images[checkNotNull(logo.logoUri)] = f.bitmap()
        for (replacement in listOf(poster, thumbnail, logo)) {
            f.poster(replacement)
            val requests = f.artwork.requests.size
            f.controller.show(listOf(replacement), emptyMap())
            assertTrue(f.view.hasFocus())
            assertEquals(replacement, f.view.program)
            assertEquals(1, f.visibleSlides())
            assertEquals(1, f.jobs.pending)
            // Another metadata notification must not mark the still-old artwork as refreshed.
            val updated = replacement.copy(title = "Revised ${replacement.posterUri} ${replacement.logoUri}")
            f.controller.show(listOf(updated), emptyMap())
            assertTrue(f.view.hasFocus())
            assertEquals(1, f.jobs.pending)
            f.step()
            assertTrue(f.view.hasFocus())
            f.complete()
            assertEquals(updated, f.view.program)
            assertTrue(f.artwork.requests.size > requests)
            assertEquals(1, f.visibleSlides())
            assertTrue(f.view.hasFocus())
            assertFalse(f.hasPendingCallbacks())
        }
        assertSame(f.artwork.images[checkNotNull(logo.logoUri)], f.shownLogo())
    }

    @Test
    fun `filtering another candidate drops its outgoing slide while the allowed current program stays focused`() {
        val f = fixture
        val first = f.poster(program(1))
        val second = f.poster(program(2))
        f.start(listOf(first, second))
        f.complete()
        f.focus()
        f.navigate(1)
        f.complete()
        assertEquals(2, f.visibleSlides())
        f.controller.show(listOf(second), emptyMap())
        assertTrue(f.view.hasFocus())
        assertEquals(second, f.view.program)
        assertEquals(1, f.visibleSlides())
        assertEquals(1f, f.slide().alpha)
        assertEquals(0, f.jobs.pending)
        f.advance(100_000)
        assertFalse(f.hasPendingCallbacks())
    }

    @Test
    fun `a matching id from a different package is a true removal and clears the focused program`() {
        val f = fixture
        val first = f.poster(program(1))
        val other = f.poster(program(1, "tv.other"))
        f.start(listOf(first, other))
        f.complete()
        f.focus()
        f.controller.show(listOf(other), emptyMap())
        assertNull(f.view.program)
        assertEquals(View.INVISIBLE, f.view.visibility)
        assertFalse(f.view.hasFocus())
        f.complete()
        assertEquals(other, f.view.program)
        assertEquals(1, f.visibleSlides())
    }

    @Test
    fun `catalog and source name updates restart the latest manual target and preserve previous fallback direction`() {
        val f = fixture
        val first = f.poster(program(1))
        val second = f.poster(program(2))
        val broken = program(3)
        val extra = f.poster(program(4))
        f.start(listOf(first, second, broken))
        f.complete()
        f.focus()
        f.navigate(-1)
        assertTrue(f.jobs.runNext()) // an old failure is posted but not delivered
        val updated = broken.copy(title = "Updated target", posterUri = "content://posters/revised-broken")
        f.controller.show(listOf(first, second, updated, extra), mapOf(first.packageName to "Renamed source"))
        assertTrue(f.view.hasFocus())
        assertEquals(first, f.view.program)
        assertEquals(1, f.jobs.pending)
        f.complete()
        assertEquals(second, f.view.program)
        assertTrue(f.view.hasFocus())
        assertEquals("Renamed source", f.shownText(R.id.home_featured_source))
        assertEquals(listOf(first.posterUri, broken.posterUri, updated.posterUri, second.posterUri), f.artwork.requests.map { it.uri })
    }

    @Test
    fun `a source name update alone restarts a pending manual selection while focused`() {
        val f = fixture
        val first = f.poster(program(1))
        val second = f.poster(program(2))
        f.start(listOf(first, second))
        f.complete()
        f.focus()
        f.navigate(1)
        f.controller.show(listOf(first, second), mapOf(first.packageName to "Renamed source"))
        assertEquals(1, f.jobs.pending)
        f.complete()
        assertEquals(second, f.view.program)
        assertEquals("Renamed source", f.shownText(R.id.home_featured_source))
        assertTrue(f.view.hasFocus())
    }

    @Test
    fun `resize restarts a pending manual previous request at the new geometry and keeps its fallback direction`() {
        val f = fixture
        val first = f.poster(program(1))
        val second = f.poster(program(2))
        val broken = program(3)
        f.start(listOf(first, second, broken))
        f.complete()
        f.focus()
        f.navigate(-1)
        assertTrue(f.jobs.runNext())
        f.resize(1280, 700)
        assertTrue(f.view.hasFocus())
        assertEquals(first, f.view.program)
        assertEquals(1, f.jobs.pending)
        f.complete()
        assertEquals(second, f.view.program)
        assertTrue(f.view.hasFocus())
        assertEquals(listOf(first.posterUri, broken.posterUri, broken.posterUri, second.posterUri), f.artwork.requests.map { it.uri })
        assertEquals(f.view.artworkWidth, f.artwork.requests.last().width)
        assertEquals(f.view.artworkHeight, f.artwork.requests.last().height)
    }

    @Test
    fun `a scrolled out manual previous selection survives catalog names and geometry changes until returning`() {
        val f = fixture
        val first = f.poster(program(1))
        val second = f.poster(program(2))
        val broken = program(3)
        f.start(listOf(first, second, broken))
        f.complete()
        f.focus()
        f.navigate(-1)
        f.scroll(20)
        val updated = broken.copy(posterUri = "content://posters/updated-broken")
        f.controller.show(listOf(first, second, updated), mapOf(first.packageName to "Renamed source"))
        f.resize(1280, 700)
        assertEquals(0, f.jobs.pending)
        f.scroll(0)
        assertEquals(1, f.jobs.pending)
        f.complete()
        assertEquals(second, f.view.program)
        assertTrue(f.view.hasFocus())
        assertEquals(listOf(first.posterUri, updated.posterUri, second.posterUri), f.artwork.requests.map { it.uri })
        assertEquals(f.view.artworkWidth, f.artwork.requests.last().width)
        assertEquals(f.view.artworkHeight, f.artwork.requests.last().height)
    }

    @Test
    fun `removed manual targets and optout discard pending selections instead of bringing them back`() {
        val f = fixture
        val first = f.poster(program(1))
        val second = f.poster(program(2))
        val third = f.poster(program(3))
        f.start(listOf(first, second, third))
        f.complete()
        f.focus()
        f.navigate(1)
        f.controller.show(listOf(first, third), emptyMap())
        assertTrue(f.view.hasFocus())
        assertEquals(first, f.view.program)
        assertEquals(0, f.jobs.pending)
        f.navigate(1)
        assertTrue(f.jobs.runNext())
        f.controller.show(emptyList(), emptyMap())
        f.resize(1280, 700)
        f.idle()
        assertNull(f.view.program)
        assertEquals(0, f.jobs.pending)
        assertFalse(f.view.hasFocus())
        assertFalse(f.hasPendingCallbacks())
        f.controller.show(listOf(first, second, third), emptyMap())
        f.complete()
        assertEquals(first, f.view.program)
    }

    @Test
    fun `updates and resize after focus entry never restore a cancelled automatic selection`() {
        val f = fixture
        val first = f.poster(program(1))
        val second = f.poster(program(2))
        f.start(listOf(first, second))
        f.complete()
        f.advance(10_000)
        assertTrue(f.jobs.runNext())
        f.focus()
        f.controller.show(listOf(first, second), mapOf(first.packageName to "Renamed source"))
        assertEquals(0, f.jobs.pending)
        f.resize(1280, 700)
        f.complete()
        assertEquals(first, f.view.program)
        assertTrue(f.view.hasFocus())
        assertEquals(listOf(first.posterUri, second.posterUri, first.posterUri), f.artwork.requests.map { it.uri })
        f.advance(100_000)
        assertEquals(0, f.jobs.pending)
        f.blur()
        f.advance(9_999)
        assertEquals(0, f.jobs.pending)
        f.advance(1)
        f.complete()
        assertEquals(second, f.view.program)
    }

    @Test
    fun `a failed refresh while focused still rotates to a usable alternative ten seconds after blur`() {
        val f = fixture
        val first = f.poster(program(1))
        val second = f.poster(program(2))
        f.start(listOf(first, second))
        f.complete()
        f.focus()
        val updated = first.copy(posterUri = "content://posters/broken-replacement")
        f.controller.show(listOf(updated, second), emptyMap())
        f.complete()
        assertEquals(updated, f.view.program)
        assertTrue(f.view.hasFocus())
        assertFalse(f.hasPendingCallbacks())
        f.blur()
        f.advance(9_999)
        assertEquals(0, f.jobs.pending)
        f.advance(1)
        assertEquals(1, f.jobs.pending)
        f.complete()
        assertEquals(second, f.view.program)
        f.advance(80_000)
        assertEquals(0, f.jobs.pending)
        assertFalse(f.hasPendingCallbacks())
    }

    private class Fixture {
        val context = RuntimeEnvironment.getApplication()
        val jobs = ManualJobs()
        val artwork = FakeContentArtwork<Bitmap>()
        val sources = FakeContentSourceImages<Bitmap>()
        val launcher = FakeContentLauncher()
        var duringArtwork: ((FakeContentArtwork.Request, () -> Boolean) -> Unit)? = null
        var duringSource: ((() -> Boolean) -> Unit)? = null
        private val bitmaps = ArrayList<Bitmap>()
        val view = FeaturedContentView(context)
        val body = FrameLayout(context).apply {
            addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        private val graph = object : TestHomeGraph(context) {
            override val jobs = this@Fixture.jobs
            override val contentLauncher = launcher
            override val contentArtwork = object : ContentArtwork<Bitmap> {
                override fun load(uri: String, width: Int, height: Int, stopped: () -> Boolean): Bitmap? {
                    assertTrue("Each decode runs only in its own job", jobs.running)
                    val result = artwork.load(uri, width, height, stopped)
                    duringArtwork?.invoke(artwork.requests.last(), stopped)
                    return result // a deliberately noncooperative decode may still return an old bitmap
                }
                override fun retain(uris: Set<String>, stopped: () -> Boolean) {
                    assertTrue("Cache retention runs only in a job", jobs.running)
                    artwork.retain(uris, stopped)
                }
            }
            override val contentSourceImages = object : ContentSourceImages<Bitmap> {
                override fun load(packageName: String, size: Int, stopped: () -> Boolean): Bitmap? {
                    assertTrue("App logos run only in their own job", jobs.running)
                    val result = sources.load(packageName, size, stopped)
                    duringSource?.invoke(stopped)
                    return result
                }
            }
        }
        private val handler = Handler(Looper.getMainLooper())
        val controller = HomeFeatured(view, body, graph, handler)

        init {
            resize(1920, 900)
        }

        fun bitmap() = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).also { bitmaps.add(it) }
        fun poster(program: ContentProgram) = program.also { artwork.images[checkNotNull(it.posterUri)] = bitmap() }
        fun start(programs: List<ContentProgram>, names: Map<String, String> = emptyMap()) {
            controller.start()
            controller.show(programs, names)
        }
        fun idle() = looper().idle()
        fun looper() = shadowOf(Looper.getMainLooper())
        // Both result deliveries and rotation are posted Runnables (message code 0). Check this
        // controller's Handler only, not the view animator's separate frame callbacks.
        fun hasPendingCallbacks() = handler.hasMessages(0)
        fun advance(millis: Long) {
            val end = SystemClock.uptimeMillis() + millis
            while (SystemClock.uptimeMillis() < end) {
                val now = SystemClock.uptimeMillis()
                val frame = Duration.ofNanos(ShadowChoreographer.getNextVsyncTimeNanos()).toMillis()
                val next = if (frame > now) minOf(frame, end) else end
                looper().idleFor(Duration.ofMillis(next - now))
            }
        }
        fun step() {
            assertEquals(listOf(JobPriority.FEATURED_ARTWORK), jobs.pendingPriorities())
            assertTrue(jobs.runNext())
            idle()
        }
        fun complete() {
            repeat(40) {
                idle()
                if (jobs.pending == 0) return
                step()
            }
            throw AssertionError("Featured image attempts did not terminate")
        }
        fun resize(width: Int, height: Int) {
            body.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
            body.layout(0, 0, width, height)
            controller.layout()
        }
        fun focus() {
            resize(body.width, body.height)
            // This isolated tree has no ViewRootImpl to leave touch mode on requestFocusFromTouch.
            view.isFocusableInTouchMode = true
            assertTrue(view.requestFocusFromTouch())
            assertTrue(view.hasFocus())
        }
        fun blur() {
            body.isFocusableInTouchMode = true
            assertTrue(body.requestFocus())
            assertFalse(view.hasFocus())
        }
        fun navigate(direction: Int) = checkNotNull(view.navigate).invoke(direction)
        fun activate() = checkNotNull(view.activated).invoke()
        fun scroll(y: Int) {
            body.scrollTo(0, y)
            controller.layout()
        }
        fun slide() = view.getChildAt(view.childCount - 1) as ViewGroup
        fun visibleSlides() = (0 until view.childCount).count { view.getChildAt(it).visibility == View.VISIBLE }
        fun shownLogo(): Bitmap? = (slide().findViewById<ImageView>(R.id.home_featured_logo).drawable as? BitmapDrawable)?.bitmap
        fun shownText(id: Int) = slide().findViewById<TextView>(id).text.toString()
        fun close() {
            controller.stop()
            for (bitmap in bitmaps) bitmap.recycle()
        }
    }
}
