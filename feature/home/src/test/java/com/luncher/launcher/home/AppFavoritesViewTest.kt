package com.luncher.launcher.home

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import com.luncher.domain.apps.AppArrangement
import com.luncher.domain.apps.FakeAppArrangements
import com.luncher.domain.apps.FakeAppImages
import com.luncher.domain.apps.FakeInstalledApps.Companion.app
import com.luncher.domain.apps.homeApps
import com.luncher.domain.layout.Direction
import com.luncher.domain.layout.TileLayouts
import com.luncher.launcher.testing.TV_1080P
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer
import java.time.Duration
import java.util.Locale
import kotlin.math.roundToInt
import com.luncher.launcher.ui.R as UiR

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-rUS-$TV_1080P")
class AppFavoritesViewTest {
    private lateinit var controller: ActivityController<Activity>
    private lateinit var tiles: AppTilesView
    private val installed = listOf("a", "b", "c", "d").map { app(it) }
    private val arranged = homeApps(installed, "launcher", AppArrangement(
        order = null, hidden = emptyList(),
        favorites = installed.take(2).map { it.launchable },
        secondFavorites = installed.drop(2).map { it.launchable },
    ), emptyMap(), Locale.US)
    private val images = FakeAppImages<Bitmap> { _, _, width, height ->
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    }

    @Before
    fun setUp() {
        controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        activity.setTheme(UiR.style.Theme_Luncher)
        tiles = AppTilesView(activity, null).apply {
            tileGeometry = topLeftTiles
            // Keep the focused tile's zoom clear of the indicator probes at the screen's edge.
            setPadding(dp(48), dp(24), dp(24), dp(24))
            clipChildren = false
            clipToPadding = false
        }
        activity.setContentView(tiles)
        setFavoriteRows(2, 2)
    }

    @After
    fun tearDown() { controller.pause().stop().destroy() }

    private fun measureAndLayout() {
        tiles.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY))
        tiles.layout(0, 0, 1080, 800)
    }

    private fun dp(value: Int) = (value * controller.get().resources.displayMetrics.density).roundToInt()

    private fun setFavoriteRows(first: Int, second: Int) {
        val activity = controller.get()
        val graph = TestHomeGraph(activity)
        val apps = arranged.favorites + arranged.secondFavorites
        tiles.removeAllViews()
        tiles.favoriteRows = first to second
        repeat(first + second) { index ->
            tiles.addView(AppTileView(activity, apps[index], images, graph.preparedTileImages, tiles.paints))
        }
        measureAndLayout()
    }

    private fun advance(millis: Long = 200) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis))
        tiles.computeScroll()
    }

    private fun <T> drawn(check: (Bitmap) -> T): T {
        val bitmap = Bitmap.createBitmap(tiles.width, tiles.height, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap)
            // Match the scroll translation a parent applies before drawing this view.
            canvas.translate(-tiles.scrollX.toFloat(), -tiles.scrollY.toFloat())
            tiles.draw(canvas)
            return check(bitmap)
        } finally {
            bitmap.recycle()
        }
    }

    // A quarter of the tile's height is clear of the centered icon and the rounded ends.
    private fun edgeY(tile: View) = tile.top - tiles.scrollY + tile.height / 4

    private fun rightEdge(bitmap: Bitmap, y: Int) =
        (0 until dp(26)).lastOrNull { Color.alpha(bitmap.getPixel(it, y)) != 0 } ?: -1

    private fun assertPillWidth(bitmap: Bitmap, tile: View, widthDp: Int) {
        assertEquals("pill beside child ${tiles.indexOfChild(tile)}", dp(widthDp).toFloat(),
            rightEdge(bitmap, edgeY(tile)) + 1f, 1f)
    }

    @Test
    fun `populated lines draw tile high dark pills with a light contour and grid icon without taking focus`() {
        for (index in listOf(0, 2)) {
            assertTrue(tiles.getChildAt(index).requestFocusFromTouch())
            advance()
            drawn { bitmap ->
                val tile = tiles.getChildAt(index)
                val y = edgeY(tile)
                val fill = bitmap.getPixel(dp(2), y)
                assertPillWidth(bitmap, tile, 22)
                assertTrue(Color.alpha(bitmap.getPixel(0, y)) > 0)
                assertEquals("translucent fill at 80% opacity", 143, Color.alpha(fill))
                assertTrue(Color.red(fill) < 128 && Color.green(fill) < 128 && Color.blue(fill) < 128)
                val contour = (dp(19)..dp(22)).map { bitmap.getPixel(it, y) }.maxBy { Color.red(it) }
                assertTrue(Color.red(contour) > Color.red(fill))
                assertTrue(Color.alpha(contour) in 1..254)
                assertEquals(0, bitmap.getPixel(dp(2), tile.top - 1))
                assertTrue(Color.alpha(bitmap.getPixel(dp(2), tile.top + dp(2))) > 0)
                assertTrue(Color.alpha(bitmap.getPixel(dp(2), tile.bottom - dp(2))) > 0)
                assertEquals(0, bitmap.getPixel(dp(2), tile.bottom + 1))
                assertEquals("rounded upper right corner", 0, bitmap.getPixel(dp(21), tile.top))
                assertEquals("rounded lower right corner", 0, bitmap.getPixel(dp(21), tile.bottom - 1))
                val centerY = tile.top + tile.height / 2
                val iconPixels = (centerY - dp(8) until centerY + dp(8)).flatMap { iconY ->
                    (dp(3) until dp(19)).map { x -> bitmap.getPixel(x, iconY) }
                }
                assertTrue("white grid inside the pill", iconPixels.any { Color.red(it) > 220 })
                assertEquals("the whole pill has 80% opacity", 204, iconPixels.maxOf { Color.alpha(it) })
                assertEquals("the other line's pill is hidden", -1,
                    rightEdge(bitmap, edgeY(tiles.getChildAt(if (index == 0) 2 else 0))))
            }
        }
        val focusables = ArrayList<View>()
        tiles.addFocusables(focusables, View.FOCUS_FORWARD)
        assertEquals(4, tiles.childCount)
        assertEquals(4, focusables.size)
        assertTrue(focusables.all { it is AppTileView })
    }

    @Test
    fun `only the focused line shows its pill and column one expands it`() {
        setFavoriteRows(1, 3)
        for ((index, width) in listOf(0 to 22, 2 to 10, 1 to 22, 3 to 10, 0 to 22)) {
            assertTrue(tiles.getChildAt(index).requestFocusFromTouch())
            drawn { bitmap ->
                val otherLine = tiles.getChildAt(if (index == 0) 1 else 0)
                assertEquals("unfocused line hides without waiting for the slide", -1, rightEdge(bitmap, edgeY(otherLine)))
            }
            advance()
            drawn { bitmap ->
                for (first in listOf(0, 1)) {
                    val rowFocused = (index == 0) == (first == 0)
                    if (rowFocused) assertPillWidth(bitmap, tiles.getChildAt(first), width)
                    else assertEquals(-1, rightEdge(bitmap, edgeY(tiles.getChildAt(first))))
                }
            }
        }
        val outside = View(controller.get()).apply { isFocusableInTouchMode = true }
        (tiles.parent as ViewGroup).addView(outside, 1, 1)
        assertTrue(outside.requestFocusFromTouch())
        assertFalse(tiles.hasFocus())
        drawn { bitmap ->
            for (first in listOf(0, 1)) assertEquals(-1, rightEdge(bitmap, edgeY(tiles.getChildAt(first))))
        }
        advance()
        drawn { bitmap ->
            for (first in listOf(0, 1)) assertEquals(-1, rightEdge(bitmap, edgeY(tiles.getChildAt(first))))
        }
    }

    @Test
    fun `pills retract over time without fading their fill`() {
        tiles.getChildAt(0).requestFocusFromTouch()
        advance()
        val tile = tiles.getChildAt(0)
        val opacity = drawn { Color.alpha(it.getPixel(dp(2), edgeY(tile))) }
        assertTrue(opacity in 1..254)
        // Otherwise Choreographer drains the focus zoom and advances past the intermediate frame.
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        try {
            tiles.getChildAt(1).requestFocusFromTouch()
            drawn { assertPillWidth(it, tile, 22) }
            advance(40)
            val extent = drawn { bitmap ->
                val width = rightEdge(bitmap, edgeY(tile)) + 1
                assertTrue("partway through the 12 dp slide: $width px", width > dp(10) && width < dp(22))
                assertEquals(opacity, Color.alpha(bitmap.getPixel(dp(2), edgeY(tile))))
                assertEquals(-1, rightEdge(bitmap, edgeY(tiles.getChildAt(2))))
                rightEdge(bitmap, edgeY(tile))
            }
            tiles.requestLayout()
            measureAndLayout()
            drawn { assertEquals("a layout does not snap the slide", extent, rightEdge(it, edgeY(tile))) }
            advance(160)
            drawn { bitmap ->
                assertPillWidth(bitmap, tile, 10)
                assertEquals(opacity, Color.alpha(bitmap.getPixel(dp(2), edgeY(tile))))
                assertEquals(-1, rightEdge(bitmap, edgeY(tiles.getChildAt(2))))
            }
        } finally {
            ShadowChoreographer.setPaused(false)
        }
    }

    @Test
    fun `editing hides both pills and ending editing restores them`() {
        tiles.getChildAt(0).requestFocusFromTouch()
        advance()
        for (editing in listOf(true, false)) {
            tiles.editingFavorites = editing
            measureAndLayout()
            advance()
            drawn { bitmap ->
                for (first in listOf(0, 2)) {
                    val tile = tiles.getChildAt(first)
                    if (editing || first != 0) assertEquals(-1, rightEdge(bitmap, edgeY(tile)))
                    else assertPillWidth(bitmap, tile, 22)
                }
            }
        }
    }

    @Test
    fun `empty lines have no pill and a lone second line uses the first visual row`() {
        for ((first, second) in listOf(4 to 0, 0 to 4)) {
            setFavoriteRows(first, second)
            tiles.getChildAt(0).requestFocusFromTouch()
            advance()
            val tile = tiles.getChildAt(0)
            assertEquals(tiles.paddingTop, tile.top)
            drawn { bitmap ->
                assertPillWidth(bitmap, tile, 22)
                for (y in 0 until tiles.height) {
                    if (y !in tile.top until tile.bottom) assertEquals("no empty line pill at $y", -1, rightEdge(bitmap, y))
                }
            }
        }
        setFavoriteRows(0, 0)
        advance()
        drawn { bitmap ->
            for (y in 0 until tiles.height) assertEquals(-1, rightEdge(bitmap, y))
        }
    }

    @Test
    fun `the ordinary app grid draws no All Apps pills`() {
        tiles.favoriteRows = null
        measureAndLayout()
        tiles.getChildAt(0).requestFocusFromTouch()
        advance()
        drawn { bitmap ->
            for (y in 0 until tiles.height) assertEquals(-1, rightEdge(bitmap, y))
        }
    }

    @Test
    fun `horizontal scrolling leaves pills at the edge while vertical scrolling follows their rows`() {
        for ((index, width) in listOf(0 to 22, 1 to 10)) {
            tiles.getChildAt(index).requestFocusFromTouch()
            advance()
            tiles.scrollTo(0, 0)
            val opacity = drawn { Color.alpha(it.getPixel(dp(2), edgeY(tiles.getChildAt(0)))) }
            tiles.scrollTo(dp(8), dp(6))
            drawn { bitmap ->
                assertEquals(-1, rightEdge(bitmap, edgeY(tiles.getChildAt(2))))
                val tile = tiles.getChildAt(0)
                assertPillWidth(bitmap, tile, width)
                assertEquals(opacity, Color.alpha(bitmap.getPixel(dp(2), edgeY(tile))))
                val top = tile.top - tiles.scrollY
                val bottom = tile.bottom - tiles.scrollY
                assertEquals(0, bitmap.getPixel(dp(2), top - 1))
                assertTrue(Color.alpha(bitmap.getPixel(dp(2), top + dp(2))) > 0)
                assertTrue(Color.alpha(bitmap.getPixel(dp(2), bottom - dp(2))) > 0)
                assertEquals(0, bitmap.getPixel(dp(2), bottom + 1))
            }
        }
    }

    @Test
    fun `only the horizontal ends of each favorite line activate the side exit`() {
        val exit = View(controller.get())
        val calls = mutableListOf<Pair<View, Int>>()
        tiles.sideExit = { from, direction -> calls.add(from to direction); exit }
        for (index in listOf(0, 2)) assertSame(exit, tiles.focusSearch(tiles.getChildAt(index), View.FOCUS_LEFT))
        for (index in listOf(1, 3)) assertSame(exit, tiles.focusSearch(tiles.getChildAt(index), View.FOCUS_RIGHT))
        assertEquals(4, calls.size)
        assertSame(tiles.getChildAt(1), tiles.focusSearch(tiles.getChildAt(0), View.FOCUS_RIGHT))
        assertSame(tiles.getChildAt(3), tiles.focusSearch(tiles.getChildAt(1), View.FOCUS_DOWN))
        assertEquals(4, calls.size)
    }

    @Test
    fun `a held favorite and an unhandled edge stay inside their line`() {
        val first = tiles.getChildAt(0) as AppTileView
        tiles.sideExit = { _, _ -> error("Held tiles must not open the grid") }
        first.held = true
        assertSame(first, tiles.focusSearch(first, View.FOCUS_LEFT))
        first.held = false
        tiles.sideExit = { _, _ -> null }
        assertSame(first, tiles.focusSearch(first, View.FOCUS_LEFT))
    }

    @Test
    fun `changed counts cannot query a stale favorite edge before measure`() {
        tiles.removeViewAt(3)
        tiles.favoriteRows = 2 to 1
        val last = tiles.getChildAt(2)
        tiles.sideExit = { _, _ -> error("The layout is not current yet") }
        assertSame(last, tiles.focusSearch(last, View.FOCUS_RIGHT))
    }

    @Test
    fun `crossing lines keeps the held view focus and prepared drawing`() {
        val held = tiles.getChildAt(0) as AppTileView
        held.requestFocusFromTouch()
        held.held = true
        val parts = held.parts
        val renders = images.rendered.size
        tiles.moveFavoriteTile(0, 1, 1, 3)
        measureAndLayout()
        assertSame(held, tiles.getChildAt(1))
        assertTrue(held.isFocused)
        assertSame(parts, held.parts)
        assertEquals(renders, images.rendered.size)
        assertEquals(1 to 3, tiles.favoriteRows)
        assertTrue(held.top > tiles.getChildAt(0).top)
        assertEquals(1, tiles.movesFor(4).indexToward(0, Direction.DOWN))
    }

    @Test
    fun `an empty logical line is outlined only while editing`() {
        tiles.favoriteRows = 0 to 4
        measureAndLayout()
        assertEquals(tiles.paddingTop, tiles.getChildAt(0).top)
        tiles.editingFavorites = true
        measureAndLayout()
        assertTrue(tiles.getChildAt(0).top > tiles.paddingTop)
        val bitmap = Bitmap.createBitmap(tiles.width, tiles.height, Bitmap.Config.ARGB_8888)
        tiles.draw(Canvas(bitmap))
        val outlineY = tiles.paddingTop + tiles.getChildAt(0).height / 2
        assertTrue((tiles.paddingLeft..tiles.paddingLeft + 8).any { bitmap.getPixel(it, outlineY) != 0 })
        tiles.editingFavorites = false
        measureAndLayout()
        bitmap.eraseColor(0)
        tiles.draw(Canvas(bitmap))
        val layouts = TileLayouts(tiles.tileGeometry, tiles.resources.displayMetrics.density, tiles.paints.nameHeight)
        val emptyY = tiles.paddingTop + tiles.getChildAt(0).height + layouts.nameRoom + layouts.gap
        assertEquals(0, bitmap.getPixel(tiles.paddingLeft + 4, emptyY))
        bitmap.recycle()
    }

    @Test
    fun `favorite move mode consumes the menu release and saves while still active`() {
        val saved = FakeAppArrangements(arranged.arrangement)
        val bar = listOf(View(controller.get()))
        val title = View(controller.get())
        val hint = View(controller.get())
        var ended = 0
        val mode = FavoriteMoveMode(tiles, bar, title, hint, saved) { ended++ }
        saved.addListener { assertTrue(mode.active) }
        val held = tiles.getChildAt(0) as AppTileView
        held.requestFocusFromTouch()
        mode.start(arranged, held)
        assertTrue(mode.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER)))
        assertTrue(mode.active)
        mode.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN))
        assertEquals(1 to 3, tiles.favoriteRows)
        assertSame(held, tiles.getChildAt(1))
        mode.back()
        assertFalse(mode.active)
        assertFalse(tiles.editingFavorites)
        assertFalse(held.held)
        assertEquals(1, ended)
        assertEquals(listOf(installed[1].launchable), saved.arrangement.favorites)
        assertEquals(listOf(installed[0].launchable, installed[2].launchable, installed[3].launchable), saved.arrangement.secondFavorites)
        assertEquals(arranged.arrangement.order, saved.arrangement.order)
    }

    @Test
    fun `ending an unmoved favorite stores nothing`() {
        val saved = FakeAppArrangements(arranged.arrangement)
        saved.addListener { error("Nothing changed") }
        val mode = FavoriteMoveMode(tiles, emptyList(), View(controller.get()), View(controller.get()), saved) {}
        mode.start(arranged, tiles.getChildAt(0) as AppTileView)
        mode.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
        mode.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER))
        assertFalse(mode.active)
    }
}
