package com.luncher.launcher.home

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.KeyEvent
import android.view.View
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
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Locale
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
        val graph = TestHomeGraph(activity)
        tiles = AppTilesView(activity, null).apply {
            tileGeometry = topLeftTiles
            setPadding(48, 48, 48, 48)
            clipChildren = false
            clipToPadding = false
            favoriteRows = 2 to 2
        }
        for (app in arranged.favorites + arranged.secondFavorites) {
            tiles.addView(AppTileView(activity, app, images, graph.preparedTileImages, tiles.paints))
        }
        activity.setContentView(tiles)
        measureAndLayout()
    }

    @After
    fun tearDown() { controller.pause().stop().destroy() }

    private fun measureAndLayout() {
        tiles.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY))
        tiles.layout(0, 0, 1080, 800)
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
