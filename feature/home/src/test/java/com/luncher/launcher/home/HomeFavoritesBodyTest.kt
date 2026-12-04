package com.luncher.launcher.home

import android.app.Activity
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.luncher.domain.apps.AppArrangement
import com.luncher.domain.apps.FakeAppImages
import com.luncher.domain.apps.FakeInstalledApps.Companion.app
import com.luncher.domain.apps.homeApps
import com.luncher.domain.content.ContentProgram
import com.luncher.domain.content.ContentRow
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
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration
import java.util.Locale
import kotlin.math.roundToInt
import com.luncher.launcher.ui.R as UiR

/** Exercises view plumbing without the activity's arrangement listeners or menu integration. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-rUS-$TV_1080P")
class HomeFavoritesBodyTest {
    private lateinit var controller: ActivityController<Activity>
    private lateinit var body: HomeBody
    private lateinit var grid: AppTilesView
    private lateinit var favorites: AppTilesView
    private lateinit var entry: View
    private lateinit var header: FeaturedContentView
    private lateinit var rows: LinearLayout
    private lateinit var graph: TestHomeGraph
    private val installed = (1..12).map { app("app%02d".format(it)) }
    private val apps = homeApps(installed, "launcher", AppArrangement.NONE, emptyMap(), Locale.US).shown
    private val images = FakeAppImages<Bitmap> { _, _, width, height -> Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888) }

    @Before
    fun setUp() {
        controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        activity.setTheme(UiR.style.Theme_Luncher)
        activity.setContentView(R.layout.home_activity)
        body = activity.findViewById(R.id.home_body)
        grid = activity.findViewById(R.id.home_apps)
        favorites = activity.findViewById(R.id.home_favorites)
        entry = activity.findViewById(R.id.home_apps_entry)
        header = activity.findViewById(R.id.home_featured)
        rows = activity.findViewById(R.id.home_content_rows)
        graph = TestHomeGraph(activity)
        grid.tileGeometry = topLeftTiles
        favorites.tileGeometry = topLeftTiles
        favorites.sideExit = body::openGrid
        for (app in apps) grid.addView(AppTileView(activity, app, images, graph.preparedTileImages, grid.paints))
        controller.visible()
        layoutBody()
    }

    @After
    fun tearDown() { controller.pause().stop().destroy() }

    private fun layoutBody() {
        shadowOf(Looper.getMainLooper()).idle()
        val width = controller.get().window.decorView.width.coerceAtLeast(1920)
        val height = body.height.coerceAtLeast(800)
        body.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
        body.layout(0, 0, width, height)
    }

    private fun addFavorites(count: Int = 3, firstCount: Int = count) {
        for (app in apps.take(count)) favorites.addView(AppTileView(controller.get(), app, images, graph.preparedTileImages, favorites.paints))
        favorites.favoriteRows = firstCount to (count - firstCount)
        body.favoritesChanged()
        layoutBody()
    }

    private fun finishSlide() {
        layoutBody()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        body.computeScroll()
    }

    @Test
    fun `the default page has an Apps tile and no focusable grid`() {
        assertFalse(body.gridOpen)
        assertEquals(View.VISIBLE, entry.visibility)
        assertEquals(View.INVISIBLE, grid.visibility)
        assertEquals(ViewGroup.FOCUS_BLOCK_DESCENDANTS, grid.descendantFocusability)
        assertSame(entry, body.belowTopBar(grid.getChildAt(0)))
        assertEquals(-body.width.toFloat(), grid.translationX)
        val focusables = ArrayList<View>()
        body.addFocusables(focusables, View.FOCUS_DOWN)
        assertTrue(entry in focusables)
        assertFalse(focusables.any { it.parent === grid })
        addFavorites()
        assertEquals(View.GONE, entry.visibility)
        assertSame(favorites.getChildAt(0), body.belowTopBar(grid.getChildAt(0)))
    }

    @Test
    fun `the empty Apps entry keeps its text with a sixteen dp grid icon above it`() {
        val apps = entry as TextView
        assertEquals(controller.get().getString(R.string.home_favorites_apps), apps.text.toString())
        val icon = checkNotNull(apps.compoundDrawables[1]) { "Apps entry has no top icon" }
        val density = apps.resources.displayMetrics.density
        val size = (16 * density).roundToInt()
        assertEquals(size, icon.intrinsicWidth)
        assertEquals(size, icon.intrinsicHeight)
        assertEquals(size, icon.bounds.width())
        assertEquals(size, icon.bounds.height())
        assertEquals((8 * density).roundToInt(), apps.compoundDrawablePadding)
        val contentHeight = icon.bounds.height() + apps.compoundDrawablePadding + apps.layout.height
        assertEquals("icon and text centered together", apps.paddingTop.toFloat(),
            (apps.height - apps.paddingTop - contentHeight).toFloat(), 1f)
        for (side in listOf(0, 2, 3)) assertNull(apps.compoundDrawables[side])
    }

    @Test
    fun `each chosen side opens the grid and Back restores the departed favorite`() {
        addFavorites()
        for (direction in listOf(View.FOCUS_LEFT, View.FOCUS_RIGHT)) {
            val departed = favorites.getChildAt(if (direction == View.FOCUS_LEFT) 0 else 2)
            departed.requestFocusFromTouch()
            val target = favorites.focusSearch(departed, direction)
            assertTrue(body.gridOpen)
            assertSame(grid, target?.parent)
            assertEquals(ViewGroup.FOCUS_BLOCK_DESCENDANTS, favorites.descendantFocusability)
            val focusables = ArrayList<View>()
            body.addFocusables(focusables, View.FOCUS_DOWN)
            assertFalse(focusables.any { it.parent === favorites })
            finishSlide()
            assertEquals(0f, grid.translationX)
            assertEquals(View.INVISIBLE, favorites.visibility)
            assertEquals(body.height, grid.height)
            assertSame(departed, body.closeGrid())
            assertTrue(departed.isFocused)
            finishSlide()
            assertFalse(body.gridOpen)
            assertEquals(View.INVISIBLE, grid.visibility)
            assertEquals(0f, favorites.translationX)
        }
    }

    @Test
    fun `entry follows the logical favorites row and the opposite grid edge`() {
        addFavorites(4, firstCount = 2)
        for (shortFirst in listOf(false, true)) {
            grid.tileGeometry = topLeftTiles.copy(fullBottomRow = shortFirst)
            layoutBody()
            val gridRows = (0 until grid.childCount).map { grid.getChildAt(it) }.groupBy { it.top }.toSortedMap().values.toList()
            for (row in 0..1) for (direction in listOf(View.FOCUS_LEFT, View.FOCUS_RIGHT)) {
                val departed = favorites.getChildAt(row * 2 + if (direction == View.FOCUS_LEFT) 0 else 1)
                departed.requestFocusFromTouch()
                val expected = if (direction == View.FOCUS_LEFT) gridRows[row].last() else gridRows[row].first()
                assertSame(expected, favorites.focusSearch(departed, direction))
                assertTrue(expected.isFocused)
                finishSlide()
                assertSame(departed, body.closeGrid())
                finishSlide()
            }
        }
    }

    @Test
    fun `a lone logical second line enters row two or falls back to the only grid row`() {
        addFavorites(2, firstCount = 0)
        for (singleRow in listOf(false, true)) {
            if (singleRow) grid.removeViews(3, grid.childCount - 3)
            layoutBody()
            val gridRows = (0 until grid.childCount).map { grid.getChildAt(it) }.groupBy { it.top }.toSortedMap().values.toList()
            val row = gridRows[minOf(1, gridRows.lastIndex)]
            for (direction in listOf(View.FOCUS_LEFT, View.FOCUS_RIGHT)) {
                val departed = favorites.getChildAt(if (direction == View.FOCUS_LEFT) 0 else 1)
                assertSame(if (direction == View.FOCUS_LEFT) row.last() else row.first(), body.openGrid(departed, direction))
                finishSlide()
                body.closeGrid()
                finishSlide()
            }
        }
    }

    @Test
    fun `both grid edges return to the departed favorite from the direction pressed`() {
        addFavorites()
        val departed = favorites.getChildAt(1)
        val gridRows = (0 until grid.childCount).map { grid.getChildAt(it) }.groupBy { it.top }.values
        for (row in gridRows) for (direction in listOf(View.FOCUS_LEFT, View.FOCUS_RIGHT)) {
            body.openGrid(departed, direction)
            finishSlide()
            val edge = if (direction == View.FOCUS_LEFT) row.first() else row.last()
            edge.requestFocusFromTouch()
            assertSame(departed, grid.focusSearch(edge, direction))
            assertFalse(body.gridOpen)
            assertTrue(departed.isFocused)
            assertEquals((if (direction == View.FOCUS_LEFT) -body.width else body.width).toFloat(), favorites.translationX)
            assertEquals(0f, grid.translationX)
            finishSlide()
            assertEquals(0f, favorites.translationX)
        }
    }

    @Test
    fun `return finds a replacement view by identity and then a nearest surviving favorite`() {
        addFavorites()
        val departed = favorites.getChildAt(1) as AppTileView
        body.openGrid(departed)
        favorites.removeView(departed)
        val replacement = AppTileView(controller.get(), departed.app, images, graph.preparedTileImages, favorites.paints)
        favorites.addView(replacement, 1)
        body.favoritesChanged()
        assertSame(replacement, body.closeGrid())
        body.openGrid(replacement)
        favorites.removeView(replacement)
        favorites.favoriteRows = 2 to 0
        body.favoritesChanged()
        assertSame(favorites.getChildAt(1), body.closeGrid())
    }

    @Test
    fun `removing all favorites while the grid is open restores the Apps entry`() {
        addFavorites()
        body.openGrid(favorites.getChildAt(1))
        favorites.removeAllViews()
        favorites.favoriteRows = 0 to 0
        body.favoritesChanged()
        finishSlide()
        assertEquals(View.GONE, entry.visibility)
        assertSame(entry, body.closeGrid())
        assertTrue(entry.isFocused)
        finishSlide()
        assertEquals(View.VISIBLE, entry.visibility)
    }

    @Test
    fun `Featured and content navigation return to the entry without casting it to an app`() {
        val program = ContentProgram(1, "publisher", "Featured", "intent:#Intent;end")
        val image = Bitmap.createBitmap(64, 32, Bitmap.Config.ARGB_8888)
        header.show(program, "Publisher", image, null, crossfade = false)
        val row = ContentRowView(controller.get(), ContentRow("watch_next", "Watch Next", listOf(program)),
            emptyMap(), graph, Handler(Looper.getMainLooper())) { _, _ -> null }
        rows.addView(row)
        layoutBody()
        assertSame(header, body.aboveGrid(entry))
        assertSame(entry, body.focusSearch(header, View.FOCUS_DOWN))
        assertSame(row.cardAt(0), body.leaveGrid(entry))
        assertSame(entry, body.returnToGrid())
        body.openGrid(entry, View.FOCUS_RIGHT)
        assertNull(body.aboveGrid(grid.getChildAt(0)))
        assertNull(body.leaveGrid(grid.getChildAt(0)))
        finishSlide()
        assertEquals(View.INVISIBLE, header.visibility)
        assertEquals(View.INVISIBLE, rows.visibility)
        assertSame(entry, body.closeGrid())
        finishSlide()
        assertEquals(View.VISIBLE, header.visibility)
        assertEquals(View.VISIBLE, rows.visibility)
        assertTrue(favorites.top > 0)
        assertEquals(body.height, rows.top)
    }

    @Test
    fun `Home resets a scrolled content page and focuses the first favorite or Apps`() {
        addFavorites()
        val program = ContentProgram(1, "publisher", "Program", "intent:#Intent;end")
        val row = ContentRowView(controller.get(), ContentRow("watch_next", "Watch Next", listOf(program)),
            emptyMap(), graph, Handler(Looper.getMainLooper())) { _, _ -> null }
        rows.addView(row)
        layoutBody()
        row.cardAt(0)!!.requestFocusFromTouch()
        finishSlide()
        assertTrue(body.scrollY > 0)
        body.showStart()
        finishSlide()
        assertSame(favorites.getChildAt(0), body.findFocus())
        assertEquals(0, body.scrollY)
        favorites.removeAllViews()
        favorites.favoriteRows = 0 to 0
        body.favoritesChanged()
        layoutBody()
        row.cardAt(0)!!.requestFocusFromTouch()
        finishSlide()
        assertTrue(body.scrollY > 0)
        body.showStart()
        finishSlide()
        assertSame(entry, body.findFocus())
        assertEquals(0, body.scrollY)
    }

    @Test
    fun `Home from Featured or the grid focuses the first favorite while Back still restores its origin`() {
        addFavorites(4, firstCount = 2)
        val program = ContentProgram(1, "publisher", "Featured", "intent:#Intent;end")
        header.show(program, "Publisher", Bitmap.createBitmap(64, 32, Bitmap.Config.ARGB_8888), null, crossfade = false)
        layoutBody()
        assertTrue(header.requestFocusFromTouch())
        body.showStart()
        assertTrue(favorites.getChildAt(0).isFocused)
        val departed = favorites.getChildAt(3)
        body.openGrid(departed)
        finishSlide()
        body.showStart()
        finishSlide()
        assertFalse(body.gridOpen)
        assertTrue(favorites.getChildAt(0).isFocused)
        body.openGrid(departed)
        finishSlide()
        assertSame(departed, body.closeGrid())
    }

    @Test
    fun `slide frames update the tile origin before frost or menus use it`() {
        addFavorites()
        val tile = favorites.getChildAt(0)
        val before = favorites.placeOf(tile).x
        body.openGrid(tile, View.FOCUS_RIGHT)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
        body.computeScroll()
        val location = IntArray(2)
        favorites.getLocationInWindow(location)
        assertEquals(location[0] - favorites.scrollX, favorites.origin[0])
        assertEquals(location[0] - favorites.scrollX + tile.left, favorites.placeOf(tile).x)
        assertTrue(favorites.placeOf(tile).x < before)
        body.closeGrid()
        finishSlide()
        assertEquals(0f, favorites.translationX)
    }
}
