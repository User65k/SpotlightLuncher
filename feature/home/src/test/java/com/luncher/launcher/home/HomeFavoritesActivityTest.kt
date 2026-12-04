package com.luncher.launcher.home

import android.content.Intent
import android.os.Looper
import android.provider.Settings
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import com.luncher.domain.apps.AppArrangement
import com.luncher.domain.apps.FakeAppArrangements
import com.luncher.domain.apps.FakeAppCustomizations
import com.luncher.domain.apps.FakeAppCustomizations.Companion.named
import com.luncher.domain.apps.FakeAppInfoScreen
import com.luncher.domain.apps.FakeInstalledApps
import com.luncher.domain.apps.FakeInstalledApps.Companion.app
import com.luncher.domain.apps.LaunchableApp
import com.luncher.launcher.testing.TV_1080P
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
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

/** The real activity reconciles both pages and persists favorite edits through its ports. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-rUS-$TV_1080P")
class HomeFavoritesActivityTest {
    private val installed = FakeInstalledApps(listOf("a", "b", "c", "d", "e", "f").map(::app))
    private val arrangements = FakeAppArrangements()
    private val customizations = FakeAppCustomizations()
    private val appInfo = FakeAppInfoScreen()
    private lateinit var controller: ActivityController<HomeActivity>
    private val home: HomeActivity get() = controller.get()
    private fun body() = home.findViewById<HomeBody>(R.id.home_body)
    private fun favorites() = home.findViewById<AppTilesView>(R.id.home_favorites)
    private fun grid() = home.findViewById<AppTilesView>(R.id.home_apps)
    private fun apps() = home.findViewById<View>(R.id.home_apps_entry)
    private fun focus() = home.window.decorView.findFocus()
    private fun id(name: String) = app(name).launchable
    private fun AppTilesView.tiles() = (0 until childCount).map { getChildAt(it) as AppTileView }
    private fun AppTilesView.tile(name: String) = tiles().single { it.app.launchable == id(name) }
    private fun AppTilesView.ids() = tiles().map { it.app.launchable }
    private fun ids(vararg names: String) = names.map(::id)
    private fun moving() = home.findViewById<View>(R.id.home_move_title).visibility == View.VISIBLE

    @Before
    fun usePorts() {
        val application = RuntimeEnvironment.getApplication() as HomeTestApplication
        application.graph = object : TestHomeGraph(application) {
            override val installedApps = installed
            override val appArrangements = arrangements
            override val appCustomizations = customizations
            override val appInfoScreen = appInfo
        }
    }

    @After
    fun closeHome() {
        if (::controller.isInitialized) controller.pause().stop().destroy()
    }

    private fun start(first: List<LaunchableApp> = emptyList(), second: List<LaunchableApp> = emptyList()) {
        arrangements.arrangement = arrangements.read().copy(favorites = first, secondFavorites = second)
        controller = Robolectric.buildActivity(HomeActivity::class.java).setup()
        settle()
    }

    private fun settle() {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(300))
        body().computeScroll()
        grid().computeScroll()
        favorites().computeScroll()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun press(key: Int) {
        home.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
        home.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
        settle()
    }

    private fun choose(tile: AppTileView, label: Int): TileMenu {
        assertTrue(tile.requestFocusFromTouch())
        assertTrue(tile.performLongClick())
        val menu = checkNotNull(shownMenu())
        menu.entries().single { it.label.text == home.getString(label) }.performClick()
        settle()
        return menu
    }

    @Suppress("DEPRECATION") // Exercise the activity's pre-36 Back entry point, not Android's shadow.
    private fun back() {
        home.onBackPressed()
        settle()
    }

    private fun assertHome(first: List<LaunchableApp>, second: List<LaunchableApp>, focused: LaunchableApp? = null) {
        assertFalse(body().gridOpen)
        assertEquals(first + second, favorites().ids())
        assertEquals(first.size to second.size, favorites().favoriteRows)
        assertEquals(View.INVISIBLE, grid().visibility)
        assertEquals(ViewGroup.FOCUS_BLOCK_DESCENDANTS, grid().descendantFocusability)
        if (focused == null) {
            assertEquals(View.VISIBLE, apps().visibility)
            assertSame(apps(), focus())
        } else {
            assertEquals(View.GONE, apps().visibility)
            assertEquals(focused, (focus() as AppTileView).app.launchable)
        }
    }

    @Test
    fun `default startup focuses Apps and keeps every installed app in the separate hidden grid`() {
        start()
        assertHome(emptyList(), emptyList())
        assertEquals(ids("a", "b", "c", "d", "e", "f"), grid().ids())
        assertFalse(grid().getChildAt(0).requestFocus())
        val focusables = ArrayList<View>()
        body().addFocusables(focusables, View.FOCUS_DOWN, View.FOCUSABLES_ALL)
        assertEquals(listOf(apps()), focusables)
        assertEquals(AppArrangement.NONE, arrangements.read())
    }

    @Test
    fun `OK on Apps opens the grid without launching an app`() {
        start()
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        assertTrue(body().gridOpen)
        assertEquals(View.VISIBLE, grid().visibility)
        assertEquals(View.GONE, apps().visibility)
        assertTrue(grid().hasFocus())
        assertNull(shadowOf(home).nextStartedActivity)
        back()
        assertHome(emptyList(), emptyList())
        assertFalse(home.isFinishing)
    }

    @Test
    fun `grid menu adds and removes a favorite without changing grid order or hiding the app`() {
        start()
        home.openGridForTest()
        val order = grid().ids()
        val tile = grid().tile("c")
        val add = choose(tile, R.string.home_menu_add_favorite)
        assertFalse(add.isShowing)
        assertTrue(body().gridOpen)
        assertEquals(ids("c"), arrangements.read().favorites)
        assertEquals(emptyList<LaunchableApp>(), arrangements.read().secondFavorites)
        assertEquals(order, grid().ids())
        assertSame(tile, grid().tile("c"))
        assertSame("favorites share the grid's retained pixels", tile.sharedImage, favorites().tile("c").sharedImage)
        assertSame(tile.parts, favorites().tile("c").parts)
        back()
        assertHome(ids("c"), emptyList(), id("c"))
        checkNotNull(favorites().tile("c").focusSearch(View.FOCUS_RIGHT)).requestFocus()
        settle()
        assertTrue(body().gridOpen)
        assertSame(tile, grid().tile("c"))
        assertSame(grid(), focus()?.parent)
        assertTrue(tile.requestFocus())
        tile.performLongClick()
        assertEquals(listOf("Move", "Hide", "Remove from favorites", "Rename", "Tile banner", "App info"), shownMenu()!!.labels())
        shownMenu()!!.dismiss()
        choose(tile, R.string.home_menu_remove_favorite)
        assertEquals(AppArrangement.NONE, arrangements.read())
        assertEquals(order, grid().ids())
        back()
        assertHome(emptyList(), emptyList())
    }

    @Test
    fun `favorites menu offers Move even for one app and removes it without hiding its grid tile`() {
        start(ids("b"))
        val tile = favorites().tile("b")
        tile.performLongClick()
        assertEquals(listOf("Move", "Remove from favorites", "Rename", "Tile banner", "App info"), shownMenu()!!.labels())
        shownMenu()!!.dismiss()
        choose(tile, R.string.home_menu_remove_favorite)
        assertHome(emptyList(), emptyList())
        assertEquals(AppArrangement.NONE, arrangements.read())
        home.openGridForTest()
        assertEquals(ids("a", "b", "c", "d", "e", "f"), grid().ids())
        grid().tile("b").performLongClick()
        assertTrue(shownMenu()!!.labels().contains("Add to favorites"))
    }

    @Test
    fun `Move transfers a lone favorite into the empty second line and back without placeholder apps`() {
        start(ids("b"))
        val tile = favorites().tile("b")
        tile.startMoving()
        settle()
        assertTrue(moving())
        assertTrue(tile.held)
        assertTrue(favorites().editingFavorites)
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals(0 to 1, favorites().favoriteRows)
        assertEquals(ids("b"), favorites().ids())
        assertSame(tile, focus())
        assertFalse(body().gridOpen)
        assertEquals(ids("b"), arrangements.read().favorites) // not saved mid-move
        press(KeyEvent.KEYCODE_DPAD_UP)
        assertEquals(1 to 0, favorites().favoriteRows)
        assertSame(tile, focus())
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        assertFalse(moving())
        assertFalse(tile.held)
        assertFalse(favorites().editingFavorites)
        assertHome(ids("b"), emptyList(), id("b"))
        assertEquals(ids("b"), arrangements.read().favorites)
        assertEquals(emptyList<LaunchableApp>(), arrangements.read().secondFavorites)
    }

    @Test
    fun `putting a favorite in the second line saves it and Move can bring it back into an empty first line`() {
        start(ids("c"))
        favorites().tile("c").startMoving()
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        back()
        assertHome(emptyList(), ids("c"), id("c"))
        assertEquals(emptyList<LaunchableApp>(), arrangements.read().favorites)
        assertEquals(ids("c"), arrangements.read().secondFavorites)
        favorites().tile("c").startMoving()
        press(KeyEvent.KEYCODE_DPAD_UP)
        back()
        assertHome(ids("c"), emptyList(), id("c"))
        assertEquals(ids("c"), arrangements.read().favorites)
        assertEquals(emptyList<LaunchableApp>(), arrangements.read().secondFavorites)
    }

    private fun edgeRoundTrip(line: Int, direction: Int) {
        start(ids("a", "b"), ids("d", "e"))
        val name = if (line == 0) { if (direction == View.FOCUS_LEFT) "a" else "b" }
            else if (direction == View.FOCUS_LEFT) "d" else "e"
        val tile = favorites().tile(name)
        assertTrue(tile.requestFocusFromTouch())
        val next = checkNotNull(tile.focusSearch(direction))
        assertTrue(body().gridOpen)
        assertSame(grid(), next.parent)
        val gridRows = grid().tiles().groupBy { it.top }.toSortedMap().values.toList()
        val row = gridRows[minOf(line, gridRows.lastIndex)]
        val expected = if (direction == View.FOCUS_LEFT) row.maxBy { it.left } else row.minBy { it.left }
        assertSame("entry uses the opposite edge of the corresponding grid row", expected, next)
        assertTrue(next.isFocused)
        settle()
        assertSame(next, focus())
        assertFalse(favorites().tile(name).requestFocus())
        assertNull(grid().aboveGrid?.invoke(next))
        assertNull(grid().belowGrid?.invoke(next))
        back()
        assertHome(ids("a", "b"), ids("d", "e"), id(name))
        assertSame(tile, focus())
        assertFalse(home.isFinishing)
    }

    @Test fun `left edge of the first line opens Apps and Back retains the same favorite`() = edgeRoundTrip(0, View.FOCUS_LEFT)
    @Test fun `right edge of the first line opens Apps and Back retains the same favorite`() = edgeRoundTrip(0, View.FOCUS_RIGHT)
    @Test fun `left edge of the second line opens Apps and Back retains the same favorite`() = edgeRoundTrip(1, View.FOCUS_LEFT)
    @Test fun `right edge of the second line opens Apps and Back retains the same favorite`() = edgeRoundTrip(1, View.FOCUS_RIGHT)

    @Test
    fun `removing the last app from each favorite line returns to Apps`() {
        start(ids("b"), ids("e"))
        choose(favorites().tile("b"), R.string.home_menu_remove_favorite)
        assertHome(emptyList(), ids("e"), id("e"))
        choose(favorites().tile("e"), R.string.home_menu_remove_favorite)
        assertHome(emptyList(), emptyList())
        assertEquals(AppArrangement.NONE, arrangements.read())
    }

    @Test
    fun `edited favorite row order persists across recreation independently of grid order`() {
        arrangements.arrangement = AppArrangement(order = ids("f", "e", "d", "c", "b", "a"), hidden = emptyList())
        start(ids("b", "a"), ids("e", "d"))
        favorites().tile("b").startMoving()
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        back()
        favorites().tile("e").startMoving()
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        back()
        val stored = arrangements.read()
        assertEquals(ids("a", "b"), stored.favorites)
        assertEquals(ids("d", "e"), stored.secondFavorites)
        assertEquals(ids("f", "e", "d", "c", "b", "a"), stored.order)
        controller.recreate().visible()
        settle()
        assertHome(ids("a", "b"), ids("d", "e"), id("a"))
        assertEquals(stored, arrangements.read())
        assertEquals(stored.order, grid().ids())
    }

    @Test
    fun `Home from the grid closes its menu and focuses the first favorite rather than the departed one`() {
        start(ids("a", "b"), ids("d", "e"))
        val tile = favorites().tile("e")
        tile.requestFocusFromTouch()
        checkNotNull(tile.focusSearch(View.FOCUS_RIGHT)).requestFocus()
        settle()
        grid().tile("c").performLongClick()
        val menu = checkNotNull(shownMenu())
        controller.newIntent(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME))
        settle()
        assertFalse(menu.isShowing)
        assertHome(ids("a", "b"), ids("d", "e"), id("a"))
        assertFalse(home.isFinishing)
    }

    @Test
    fun `Home from favorites or the settings gear focuses the first displayed favorite`() {
        start(ids("b", "a"), ids("e", "d"))
        for (from in listOf(favorites().tile("d"), home.findViewById<View>(R.id.home_settings))) {
            assertTrue(from.requestFocusFromTouch())
            controller.newIntent(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME))
            settle()
            assertHome(ids("b", "a"), ids("e", "d"), id("b"))
            assertEquals(0, body().scrollY)
        }
    }

    @Test
    fun `Home focuses the first second-line favorite when no first-line favorite is shown`() {
        start(ids("missing"), ids("e", "d"))
        favorites().tile("d").requestFocusFromTouch()
        controller.newIntent(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME))
        settle()
        assertHome(emptyList(), ids("e", "d"), id("e"))
    }

    @Test
    fun `Home from the gear or grid focuses Apps when there are no favorites`() {
        start()
        home.findViewById<View>(R.id.home_settings).requestFocusFromTouch()
        controller.newIntent(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME))
        settle()
        assertHome(emptyList(), emptyList())
        home.openGridForTest()
        controller.newIntent(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME))
        settle()
        assertHome(emptyList(), emptyList())
    }

    @Test
    fun `Home reconciles changed favorites before restoring startup focus after a stopped screen`() {
        start(ids("b", "a"), ids("e", "d"))
        controller.pause().stop()
        controller.newIntent(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME))
        arrangements.save(arrangements.read().copy(favorites = ids("d", "b"), secondFavorites = ids("a", "e")))
        controller.start().resume().visible()
        settle()
        assertHome(ids("d", "b"), ids("a", "e"), id("d"))
    }

    @Test
    fun `Info on either app page opens the focused app details without opening its menu`() {
        start(ids("b", "a"), ids("e", "d"))
        for (page in listOf(favorites(), grid())) {
            if (page === grid()) home.openGridForTest()
            val tile = page.tile("d")
            assertTrue(tile.requestFocusFromTouch())
            home.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_INFO))
            assertNull(shadowOf(home).nextStartedActivity)
            home.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_INFO))
            val intent = checkNotNull(shadowOf(home).nextStartedActivity)
            assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, intent.action)
            assertEquals("package:${id("d").packageName}", intent.dataString)
            assertEquals(Intent.FLAG_ACTIVITY_NEW_TASK, intent.flags)
            assertNull(shownMenu())
            assertSame(tile, focus())
        }
    }

    @Test
    fun `app shortcuts ignore lone releases canceled presses and unavailable Info`() {
        start(ids("b"))
        home.openGridForTest()
        grid().tile("c").requestFocusFromTouch()
        for (key in listOf(KeyEvent.KEYCODE_INFO, KeyEvent.KEYCODE_PROG_RED)) {
            home.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
            home.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
            home.dispatchKeyEvent(KeyEvent(0, 0, KeyEvent.ACTION_UP, key, 0, 0, 0, 0, KeyEvent.FLAG_CANCELED))
        }
        appInfo.exists = false
        press(KeyEvent.KEYCODE_INFO)
        assertNull(shadowOf(home).nextStartedActivity)
        assertEquals(ids("b"), arrangements.read().favorites)
    }

    @Test
    fun `Red toggles membership in either favorite line without changing the focused grid tile or order`() {
        start(ids("b"), ids("e"))
        home.openGridForTest()
        val order = grid().ids()
        for ((index, name) in listOf("c", "c", "b", "e").withIndex()) {
            val tile = grid().tile(name)
            tile.requestFocusFromTouch()
            press(KeyEvent.KEYCODE_PROG_RED)
            assertTrue(body().gridOpen)
            assertSame(tile, focus())
            assertEquals(order, grid().ids())
            assertNull(shadowOf(home).nextStartedActivity)
            assertEquals(when (index) {
                0 -> ids("b", "c")
                1 -> ids("b")
                else -> emptyList()
            }, arrangements.read().favorites)
            assertEquals(if (index < 3) ids("e") else emptyList(), arrangements.read().secondFavorites)
        }
        back()
        assertHome(emptyList(), emptyList())
    }

    @Test
    fun `holding Red toggles only once on release`() {
        start()
        home.openGridForTest()
        grid().tile("c").requestFocusFromTouch()
        home.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_PROG_RED))
        for (repeat in 1..3) home.dispatchKeyEvent(KeyEvent(0, 0, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_PROG_RED, repeat))
        assertEquals(AppArrangement.NONE, arrangements.read())
        home.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_PROG_RED))
        assertEquals(ids("c"), arrangements.read().favorites)
    }

    @Test
    fun `Red does nothing on favorites Apps or the gear and shortcuts do nothing while moving`() {
        start(ids("b", "a"))
        press(KeyEvent.KEYCODE_PROG_RED)
        assertEquals(ids("b", "a"), arrangements.read().favorites)
        home.findViewById<View>(R.id.home_settings).requestFocusFromTouch()
        press(KeyEvent.KEYCODE_INFO)
        press(KeyEvent.KEYCODE_PROG_RED)
        assertNull(shadowOf(home).nextStartedActivity)
        favorites().tile("b").startMoving()
        for (key in listOf(KeyEvent.KEYCODE_INFO, KeyEvent.KEYCODE_PROG_RED)) press(key)
        assertTrue(moving())
        assertEquals(ids("b", "a"), arrangements.read().favorites)
        back()
        home.openGridForTest()
        choose(grid().tile("c"), R.string.home_menu_move)
        for (key in listOf(KeyEvent.KEYCODE_INFO, KeyEvent.KEYCODE_PROG_RED)) press(key)
        assertTrue(moving())
        assertEquals(ids("b", "a"), arrangements.read().favorites)
        assertNull(shadowOf(home).nextStartedActivity)
    }

    @Test
    fun `a favorite updated while its menu is open replaces both copies and dismisses the stale menu`() {
        start(ids("b", "c"))
        val old = favorites().tile("b")
        old.performLongClick()
        val menu = checkNotNull(shownMenu())
        installed.apps = installed.apps.map { if (it.launchable == id("b")) it.copy(updated = it.updated + 1) else it }
        settle()
        assertFalse(menu.isShowing)
        assertNotSame(old, favorites().tile("b"))
        assertEquals(1L, favorites().tile("b").app.installed.updated)
        assertEquals(favorites().tile("b").app, grid().tile("b").app)
        assertSame(favorites().tile("b").sharedImage, grid().tile("b").sharedImage)
        assertSame(favorites().tile("b").parts, grid().tile("b").parts)
        assertHome(ids("b", "c"), emptyList(), id("b"))
    }

    @Test
    fun `a rename refreshes both copies without sorting favorite rows or leaving an old menu`() {
        start(ids("b", "a"), ids("e"))
        favorites().tile("b").performLongClick()
        val menu = checkNotNull(shownMenu())
        customizations.save(mapOf(named(app("b"), "Zulu")))
        settle()
        assertFalse(menu.isShowing)
        assertHome(ids("b", "a"), ids("e"), id("b"))
        assertEquals("Zulu", favorites().tile("b").app.name)
        assertEquals("Zulu", grid().tile("b").app.name)
        assertEquals(ids("a", "c", "d", "e", "f", "b"), grid().ids())
    }

    @Test
    fun `uninstalling the favorite behind the grid returns to a surviving neighbor not the stale tile`() {
        start(ids("a", "b"), ids("d", "e"))
        val tile = favorites().tile("e")
        tile.requestFocusFromTouch()
        checkNotNull(tile.focusSearch(View.FOCUS_RIGHT)).requestFocus()
        settle()
        installed.apps = installed.apps.filterNot { it.launchable == id("e") }
        settle()
        back()
        assertHome(ids("a", "b"), ids("d"), id("d"))
        assertEquals(ids("d", "e"), arrangements.read().secondFavorites) // absent apps stay saved
    }

    @Test
    fun `removing all installed favorites while the grid is open returns to Apps`() {
        start(ids("b"), ids("e"))
        home.openGridForTest()
        installed.apps = installed.apps.filterNot { it.launchable in ids("b", "e") }
        settle()
        back()
        assertHome(emptyList(), emptyList())
        assertEquals(ids("b"), arrangements.read().favorites)
        assertEquals(ids("e"), arrangements.read().secondFavorites)
    }

    @Test
    fun `app changes during a favorite move reconcile only when the move ends`() {
        start(ids("b", "c"), ids("e"))
        val held = favorites().tile("b")
        held.startMoving()
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        installed.apps = installed.apps.filterNot { it.launchable == id("e") } + app("g")
        assertTrue(moving())
        assertEquals(ids("c", "b", "e"), favorites().ids())
        assertSame(held, focus())
        back()
        assertHome(ids("c"), ids("b"), id("b"))
        assertEquals(ids("b", "e"), arrangements.read().secondFavorites)
        assertTrue(id("g") in grid().ids())
        assertFalse(id("e") in grid().ids())
    }

    @Test
    fun `OK launches the favorite rather than the first hidden grid app`() {
        start(ids("d", "b"), ids("e"))
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        val intent = shadowOf(home).nextStartedActivity
        assertEquals(id("d").packageName, intent.component?.packageName)
        assertEquals(id("d").activityName, intent.component?.className)
        assertTrue(intent.hasCategory(Intent.CATEGORY_LEANBACK_LAUNCHER))
        assertTrue(intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        assertHome(ids("d", "b"), ids("e"), id("d"))
    }

    @Test
    fun `an external removal of the favorite dismisses its old menu and focuses its neighbor`() {
        start(ids("a", "b"), ids("d"))
        favorites().tile("b").requestFocusFromTouch()
        favorites().tile("b").performLongClick()
        val menu = checkNotNull(shownMenu())
        arrangements.save(arrangements.read().copy(favorites = ids("a")))
        settle()
        assertFalse(menu.isShowing)
        assertHome(ids("a"), ids("d"), id("d"))
        assertTrue(id("b") in grid().ids())
        favorites().tile("d").performLongClick()
        assertEquals("D", shownMenu()!!.app?.name)
        assertFalse(shownMenu()!!.labels().contains("Hide"))
    }
}
