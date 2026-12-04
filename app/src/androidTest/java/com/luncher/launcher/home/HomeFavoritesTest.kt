package com.luncher.launcher.home

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.Espresso.pressBackUnconditionally
import androidx.test.espresso.action.ViewActions.pressKey
import androidx.test.espresso.assertion.ViewAssertions.doesNotExist
import androidx.test.espresso.matcher.RootMatchers.isDialog
import androidx.test.espresso.matcher.ViewMatchers.Visibility
import androidx.test.espresso.matcher.ViewMatchers.hasDescendant
import androidx.test.espresso.matcher.ViewMatchers.hasFocus
import androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom
import androidx.test.espresso.matcher.ViewMatchers.isCompletelyDisplayed
import androidx.test.espresso.matcher.ViewMatchers.isDescendantOfA
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.isRoot
import androidx.test.espresso.matcher.ViewMatchers.withContentDescription
import androidx.test.espresso.matcher.ViewMatchers.withEffectiveVisibility
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.luncher.domain.appearance.Appearance
import com.luncher.domain.appearance.FakeAppearanceSettings
import com.luncher.domain.appearance.HorizontalAlignment
import com.luncher.domain.appearance.TileGeometry
import com.luncher.domain.appearance.VerticalAlignment
import com.luncher.domain.apps.AppArrangement
import com.luncher.domain.apps.FakeAppArrangements
import com.luncher.domain.apps.FakeAppCustomizations
import com.luncher.domain.apps.FakeAppImages
import com.luncher.domain.apps.FakeAppInfoScreen
import com.luncher.domain.apps.FakeInstalledApps
import com.luncher.domain.apps.FakeInstalledApps.Companion.app
import com.luncher.domain.layout.TileLayouts
import com.luncher.domain.pictures.FakePictureImages
import com.luncher.domain.wallpaper.FakeStoredWallpaper
import com.luncher.domain.wallpaper.Wallpaper
import com.luncher.launcher.AppGraph
import com.luncher.launcher.LuncherApplication
import com.luncher.launcher.testing.RetryWhenCovered
import com.luncher.launcher.testing.longPressOk
import com.luncher.launcher.testing.resolvedHome
import com.luncher.launcher.testing.waitForFocus
import com.luncher.launcher.testing.waitForHomeScreen
import com.luncher.launcher.testing.waitUntilMatches
import com.luncher.launcher.ui.ListEntry
import com.luncher.launcher.wallpaper.BlurredWallpaperFrost
import org.hamcrest.Description
import org.hamcrest.Matcher
import org.hamcrest.Matchers.allOf
import org.hamcrest.TypeSafeMatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.roundToInt

/** The two favorites lines and the separate Apps page, driven only by real remote keys. */
@RunWith(AndroidJUnit4::class)
class HomeFavoritesTest {
    @get:Rule
    val retryWhenCovered = RetryWhenCovered()

    private val application = ApplicationProvider.getApplicationContext<LuncherApplication>()
    private lateinit var arrangements: FakeAppArrangements

    @Before
    fun startFromTheHomeScreen() {
        assertNotEquals(
            "Luncher is the device's home app; re-enable the stock launcher first (docs/INSTRUMENTED-TESTS.md)",
            application.packageName, resolvedHome(),
        )
        waitForHomeScreen()
    }

    @After
    fun restoreRealPorts() {
        application.graph = AppGraph(application)
    }

    private fun launchWith(
        names: List<String> = listOf("games", "movies", "music"),
        first: List<String> = emptyList(),
        second: List<String> = emptyList(),
        appearance: Appearance = Appearance(),
    ): ActivityScenario<HomeActivity> {
        // Fresh on each launch, including RetryWhenCovered's second run.
        arrangements = FakeAppArrangements(AppArrangement.NONE.copy(
            favorites = first.map { app(it).launchable },
            secondFavorites = second.map { app(it).launchable },
        ))
        application.graph = object : AppGraph(application) {
            override val installedApps = FakeInstalledApps(names.map(::app))
            override val appArrangements = arrangements
            override val appCustomizations = FakeAppCustomizations()
            override val appInfoScreen = FakeAppInfoScreen()
            override val appearanceSettings = FakeAppearanceSettings(appearance)
            override val appImages = FakeAppImages { _, _, width, height -> plainImage(width, height) }
            override val appBanners = FakeAppImages { _, _, width, height -> plainImage(width, height) }
            override val wallpaper = Wallpaper(
                FakeStoredWallpaper(), FakePictureImages { _, width, height, _ -> plainImage(width, height) },
                BlurredWallpaperFrost(), appearanceSettings, jobs,
            ) { Handler(Looper.getMainLooper()).post(it) }
        }
        return ActivityScenario.launch(HomeActivity::class.java)
    }

    private fun plainImage(width: Int, height: Int): Bitmap =
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF336699.toInt()) }

    private fun tile(label: String, page: Int = R.id.home_favorites): Matcher<View> = allOf(
        withContentDescription(label), isDescendantOfA(withId(page)),
    )

    private fun waitUntil(view: Matcher<View>, condition: Matcher<View>) =
        waitUntilMatches(view, condition, TIMEOUT_MS)

    private fun waitForFavorite(label: String) = waitUntil(tile(label), allOf(hasFocus(), isCompletelyDisplayed()))

    private fun waitForGrid(label: String) {
        waitUntil(tile(label, R.id.home_apps), allOf(hasFocus(), isCompletelyDisplayed()))
        waitUntil(withId(R.id.home_favorites), withEffectiveVisibility(Visibility.INVISIBLE))
        waitForFocus(HomeActivity::class.java)
    }

    private fun waitForFavoritesPage(label: String? = null) {
        waitUntil(withId(R.id.home_apps), withEffectiveVisibility(Visibility.INVISIBLE))
        if (label == null) waitUntil(withId(R.id.home_apps_entry), allOf(hasFocus(), isCompletelyDisplayed()))
        else waitForFavorite(label)
        waitForFocus(HomeActivity::class.java)
    }

    private fun press(keyCode: Int) = onView(isRoot()).perform(pressKey(keyCode))

    private fun pressInMenu(keyCode: Int) = onView(isRoot()).inRoot(isDialog()).perform(pressKey(keyCode))

    private fun waitForMenuEntry(label: Int) = waitUntilMatches(
        allOf(isAssignableFrom(ListEntry::class.java), hasDescendant(allOf(withId(R.id.home_tile_menu_label), withText(label)))),
        allOf(hasFocus(), isDisplayed()), TIMEOUT_MS, root = isDialog(),
    )

    /** Walk each real entry from the menu's initial selection, then select the last one. */
    private fun chooseInMenu(vararg entries: Int) {
        longPressOk()
        for ((index, entry) in entries.withIndex()) {
            waitForMenuEntry(entry)
            pressInMenu(if (index == entries.lastIndex) KeyEvent.KEYCODE_DPAD_CENTER else KeyEvent.KEYCODE_DPAD_DOWN)
        }
    }

    private fun ActivityScenario<HomeActivity>.assertSaved(first: List<String>, second: List<String> = emptyList()) {
        onActivity {
            assertEquals(AppArrangement.NONE.copy(
                favorites = first.map { app(it).launchable },
                secondFavorites = second.map { app(it).launchable },
            ), arrangements.read())
        }
    }

    private fun tileRows(tiles: ViewGroup): List<List<String>> =
        (0 until tiles.childCount).map { tiles.getChildAt(it) }.groupBy { it.top }.toSortedMap().values.map { row ->
            row.sortedBy { it.left }.map { it.contentDescription.toString() }
        }

    /** Observe actual child positions after a key, not the move controller's internal state. */
    private fun waitForRows(page: Int, expected: List<List<String>>) {
        waitUntil(withId(page), object : TypeSafeMatcher<View>() {
            override fun describeTo(description: Description) { description.appendText("tile rows $expected") }
            override fun matchesSafely(view: View): Boolean = !view.isLayoutRequested && tileRows(view as ViewGroup) == expected
        })
    }

    private fun waitForLines(first: List<String>, second: List<String> = emptyList()) =
        waitForRows(R.id.home_favorites, listOf(first, second).filter { it.isNotEmpty() })

    /** Read the laid-out grid, so edge expectations don't depend on the emulator's column count. */
    private fun ActivityScenario<HomeActivity>.gridRows(): List<List<String>> {
        var rows = emptyList<List<String>>()
        onActivity { rows = tileRows(it.findViewById(R.id.home_apps)) }
        assertTrue("The fixture needs more than one grid row: $rows", rows.size > 1)
        return rows
    }

    /** Keep the first returning frame: an Espresso look after the key can miss the whole slide. */
    private fun ActivityScenario<HomeActivity>.pressToFavorites(keyCode: Int, label: String) {
        lateinit var favorites: View
        var firstOffset: Float? = null
        val frame = ViewTreeObserver.OnPreDrawListener {
            if (firstOffset == null && favorites.isShown && favorites.hasFocus() && favorites.translationX != 0f) {
                firstOffset = favorites.translationX
            }
            true
        }
        onActivity {
            favorites = it.findViewById(R.id.home_favorites)
            favorites.viewTreeObserver.addOnPreDrawListener(frame)
        }
        try {
            press(keyCode)
            waitForFavoritesPage(label)
            waitUntil(withId(R.id.home_favorites), object : TypeSafeMatcher<View>() {
                override fun describeTo(description: Description) {
                    description.appendText("favorites sliding in from the ${if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) "left" else "right"}; first offset: $firstOffset")
                }
                override fun matchesSafely(view: View): Boolean = firstOffset?.let {
                    if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) it < 0f else it > 0f
                } == true
            })
        } finally {
            onActivity { favorites.viewTreeObserver.removeOnPreDrawListener(frame) }
        }
    }

    /** The empty drop target is drawn, not a child: sample its right stroke below the first line. */
    private fun waitForEmptySecondLine(present: Boolean) {
        val pixel = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(pixel)
        try {
            waitUntil(withId(R.id.home_favorites), object : TypeSafeMatcher<View>() {
                override fun describeTo(description: Description) { description.appendText("empty second-line outline present: $present") }
                override fun matchesSafely(view: View): Boolean {
                    val tiles = view as ViewGroup
                    if (tiles.isLayoutRequested || tiles.childCount == 0) return false
                    val density = tiles.resources.displayMetrics.density
                    val height = tiles.getChildAt(0).height
                    val gap = TileLayouts(application.graph.appearanceSettings.read().tileGeometry, density).gap
                    val x = tiles.width - tiles.paddingRight - density.roundToInt().coerceAtLeast(1)
                    val y = tiles.paddingTop + height + gap + height / 2
                    pixel.eraseColor(Color.TRANSPARENT)
                    val save = canvas.save()
                    canvas.translate(-x.toFloat(), -y.toFloat())
                    tiles.draw(canvas)
                    canvas.restoreToCount(save)
                    return (Color.alpha(pixel.getPixel(0, 0)) != 0) == present
                }
            })
        } finally { pixel.recycle() }
    }

    @Test
    fun emptyFavorites_appsIsFocused_okOpensTheGrid_andBackReturnsWithoutClosingHome() {
        launchWith().use { scenario ->
            waitForFavoritesPage()
            waitUntil(withId(R.id.home_apps_entry), withText(R.string.home_favorites_apps))
            scenario.onActivity { assertEquals(0, it.findViewById<ViewGroup>(R.id.home_favorites).childCount) }

            press(KeyEvent.KEYCODE_DPAD_CENTER)
            waitForGrid("Music")
            pressBackUnconditionally()
            waitForFavoritesPage()
            pressBackUnconditionally()
            waitForFavoritesPage()

            assertEquals(Lifecycle.State.RESUMED, scenario.state)
            scenario.assertSaved(emptyList())
        }
    }

    @Test
    fun leftAtTheFirstFavorite_opensTheGrid_andBackRestoresThatFavorite() {
        launchWith(first = listOf("games", "movies")).use { scenario ->
            waitForFavoritesPage("Games")

            press(KeyEvent.KEYCODE_DPAD_LEFT)
            waitForGrid("Music")
            pressBackUnconditionally()

            waitForFavoritesPage("Games")
            scenario.assertSaved(listOf("games", "movies"))
        }
    }

    @Test
    fun rightTraversesTheWholeFavoritesLine_beforeItsActualEdgeOpensTheGrid_andBackRestoresTheLastTile() {
        val names = (1..12).map { "app%02d".format(it) }
        launchWith(names = names, first = names).use { scenario ->
            waitForFavoritesPage("App01")
            for (index in 2..12) {
                press(KeyEvent.KEYCODE_DPAD_RIGHT)
                waitForFavorite("App%02d".format(index))
                waitUntil(withId(R.id.home_apps), withEffectiveVisibility(Visibility.INVISIBLE))
            }
            waitForLines(names.map { "App" + it.removePrefix("app") })

            press(KeyEvent.KEYCODE_DPAD_RIGHT)
            waitForGrid("App01")
            pressBackUnconditionally()

            waitForFavoritesPage("App12")
            scenario.assertSaved(names)
        }
    }

    @Test
    fun eitherEdgeOfTheSecondLine_withNoSecondGridRow_fallsBackToTheTopRow_andBackRestoresItsDepartedTile() {
        launchWith(first = listOf("games"), second = listOf("movies", "music")).use { scenario ->
            waitForFavoritesPage("Games")
            press(KeyEvent.KEYCODE_DPAD_DOWN)
            waitForFavorite("Movies")
            press(KeyEvent.KEYCODE_DPAD_LEFT)
            waitForGrid("Music")
            pressBackUnconditionally()
            waitForFavoritesPage("Movies")
            press(KeyEvent.KEYCODE_DPAD_RIGHT)
            waitForFavorite("Music")
            press(KeyEvent.KEYCODE_DPAD_RIGHT)
            waitForGrid("Games")
            pressBackUnconditionally()
            waitForFavoritesPage("Music")

            scenario.assertSaved(listOf("games"), listOf("movies", "music"))
        }
    }

    @Test
    fun eitherEdgeOfTheFirstLine_entersTheCorrespondingTopGridRowEdge_andBackRestoresItsDepartedTile() {
        val names = (1..12).map { "app%02d".format(it) }
        val first = listOf("app03", "app09")
        launchWith(names = names, first = first).use { scenario ->
            waitForFavoritesPage("App03")
            val top = scenario.gridRows().first()

            press(KeyEvent.KEYCODE_DPAD_LEFT)
            waitForGrid(top.last())
            pressBackUnconditionally()
            waitForFavoritesPage("App03")

            press(KeyEvent.KEYCODE_DPAD_RIGHT)
            waitForFavorite("App09")
            press(KeyEvent.KEYCODE_DPAD_RIGHT)
            waitForGrid(top.first())
            pressBackUnconditionally()
            waitForFavoritesPage("App09")
            scenario.assertSaved(first)
        }
    }

    @Test
    fun eitherEdgeOfTheSecondLine_entersThePartialSecondGridRow_andRestoresItsDepartedTile() {
        val names = (1..7).map { "app%02d".format(it) }
        val first = listOf("app01", "app02")
        val second = listOf("app03", "app04")
        launchWith(names = names, first = first, second = second, appearance = rowGrid).use { scenario ->
            waitForFavoritesPage("App01")
            val rows = scenario.gridRows()
            assertEquals("The fixture needs two grid rows", 2, rows.size)
            assertTrue("The second grid row must be partial: $rows", rows[1].size < rows[0].size)
            press(KeyEvent.KEYCODE_DPAD_DOWN)
            waitForFavorite("App03")

            press(KeyEvent.KEYCODE_DPAD_LEFT)
            waitForGrid(rows[1].last())
            scenario.pressToFavorites(KeyEvent.KEYCODE_DPAD_RIGHT, "App03")
            press(KeyEvent.KEYCODE_DPAD_LEFT)
            waitForGrid(rows[1].last())
            pressBackUnconditionally()
            waitForFavoritesPage("App03")

            press(KeyEvent.KEYCODE_DPAD_RIGHT)
            waitForFavorite("App04")
            press(KeyEvent.KEYCODE_DPAD_RIGHT)
            waitForGrid(rows[1].first())
            scenario.pressToFavorites(KeyEvent.KEYCODE_DPAD_LEFT, "App04")
            press(KeyEvent.KEYCODE_DPAD_RIGHT)
            waitForGrid(rows[1].first())
            pressBackUnconditionally()
            waitForFavoritesPage("App04")
            scenario.assertSaved(first, second)
        }
    }

    @Test
    fun loneSecondFavoritesLine_stillEntersTheSecondGridRow_atEitherEdge() {
        val names = (1..12).map { "app%02d".format(it) }
        val second = listOf("app03", "app09")
        launchWith(names = names, second = second, appearance = rowGrid).use { scenario ->
            waitForFavoritesPage("App03")
            waitForLines(emptyList(), listOf("App03", "App09"))
            val row = scenario.gridRows()[1]

            press(KeyEvent.KEYCODE_DPAD_LEFT)
            waitForGrid(row.last())
            pressBackUnconditionally()
            waitForFavoritesPage("App03")

            press(KeyEvent.KEYCODE_DPAD_RIGHT)
            waitForFavorite("App09")
            press(KeyEvent.KEYCODE_DPAD_RIGHT)
            waitForGrid(row.first())
            pressBackUnconditionally()
            waitForFavoritesPage("App09")
            scenario.assertSaved(emptyList(), second)
        }
    }

    @Test
    fun leftAtEveryGridRowStart_returnsToTheDepartedFavorite_fromTheLeft_withoutWrapping() {
        returnFromEveryGridRow(KeyEvent.KEYCODE_DPAD_LEFT)
    }

    @Test
    fun rightAtEveryGridRowEnd_returnsToTheDepartedFavorite_fromTheRight_withoutWrapping() {
        returnFromEveryGridRow(KeyEvent.KEYCODE_DPAD_RIGHT)
    }

    private fun returnFromEveryGridRow(keyCode: Int) {
        val names = (1..12).map { "app%02d".format(it) }
        val first = listOf("app01", "app02")
        val second = listOf("app11", "app12")
        val left = keyCode == KeyEvent.KEYCODE_DPAD_LEFT
        val departed = if (left) "App11" else "App12"
        launchWith(names = names, first = first, second = second, appearance = rowGrid).use { scenario ->
            waitForFavoritesPage("App01")
            val rows = scenario.gridRows()
            press(KeyEvent.KEYCODE_DPAD_DOWN)
            waitForFavorite("App11")
            if (!left) {
                press(KeyEvent.KEYCODE_DPAD_RIGHT)
                waitForFavorite("App12")
            }
            for (rowIndex in rows.indices) {
                // Enter and leave in the same direction: the return must not reuse the entry side.
                press(keyCode)
                waitForGrid(if (left) rows[1].last() else rows[1].first())
                if (left) {
                    for (label in rows[1].asReversed().drop(1)) {
                        press(KeyEvent.KEYCODE_DPAD_LEFT)
                        waitForGrid(label)
                    }
                }
                // Use the left column for vertical keys, even when the second row is short.
                press(KeyEvent.KEYCODE_DPAD_UP)
                waitForGrid(rows[0].first())
                for (index in 1..rowIndex) {
                    press(KeyEvent.KEYCODE_DPAD_DOWN)
                    waitForGrid(rows[index].first())
                }
                if (!left) {
                    for (label in rows[rowIndex].drop(1)) {
                        press(KeyEvent.KEYCODE_DPAD_RIGHT)
                        waitForGrid(label)
                    }
                }
                scenario.pressToFavorites(keyCode, departed)
                scenario.assertSaved(first, second)
            }
        }
    }

    @Test
    fun movingAGridApp_rightAndLeftCrossRowEdges_withoutReturningToFavorites() {
        val names = (1..12).map { "app%02d".format(it) }
        launchWith(names = names, first = listOf("app12"), appearance = rowGrid).use { scenario ->
            waitForFavoritesPage("App12")
            val rows = scenario.gridRows()
            press(KeyEvent.KEYCODE_DPAD_RIGHT)
            waitForGrid(rows[0].first())
            for (label in rows[0].drop(1)) {
                press(KeyEvent.KEYCODE_DPAD_RIGHT)
                waitForGrid(label)
            }
            val held = rows[0].last()
            val crossed = rows.map { it.toMutableList() }
            crossed[0][rows[0].lastIndex] = rows[1].first()
            crossed[1][0] = held
            chooseInMenu(R.string.home_menu_move)
            waitUntil(withId(R.id.home_move_title), isDisplayed())
            waitForGrid(held)

            press(KeyEvent.KEYCODE_PROG_RED)
            waitForGrid(held)
            waitUntil(withId(R.id.home_move_title), isDisplayed())
            scenario.assertSaved(listOf("app12"))
            press(KeyEvent.KEYCODE_DPAD_RIGHT)
            waitForRows(R.id.home_apps, crossed)
            waitForGrid(held)
            waitUntil(withId(R.id.home_move_title), isDisplayed())
            scenario.assertSaved(listOf("app12"))
            press(KeyEvent.KEYCODE_DPAD_LEFT)
            waitForRows(R.id.home_apps, rows)
            waitForGrid(held)
            press(KeyEvent.KEYCODE_DPAD_RIGHT)
            waitForRows(R.id.home_apps, crossed)
            waitForGrid(held)
            press(KeyEvent.KEYCODE_DPAD_CENTER)
            waitUntil(withId(R.id.home_move_title), withEffectiveVisibility(Visibility.GONE))
            waitForGrid(held)
            scenario.onActivity {
                assertEquals(AppArrangement.NONE.copy(
                    order = crossed.flatten().map { app(it.lowercase()).launchable },
                    favorites = listOf(app("app12").launchable),
                ), arrangements.read())
            }
            pressBackUnconditionally()
            waitForFavoritesPage("App12")
        }
    }

    @Test
    fun redOnAGridApp_togglesSavedMembershipInEitherLine_withoutMovingFocusOrChangingGridOrder() {
        launchWith(first = listOf("music", "games"), second = listOf("movies")).use { scenario ->
            waitForFavoritesPage("Music")
            press(KeyEvent.KEYCODE_DPAD_LEFT)
            waitForGrid("Music")
            var rows = emptyList<List<String>>()
            scenario.onActivity { rows = tileRows(it.findViewById(R.id.home_apps)) }

            fun toggle(label: String, first: List<String>, second: List<String> = emptyList()) {
                lateinit var focused: View
                var focusLosses = 0
                val changed = ViewTreeObserver.OnGlobalFocusChangeListener { previous, next ->
                    if (previous === focused && next !== focused) focusLosses++
                }
                scenario.onActivity { activity ->
                    focused = checkNotNull(activity.currentFocus)
                    activity.window.decorView.viewTreeObserver.addOnGlobalFocusChangeListener(changed)
                }
                try {
                    press(KeyEvent.KEYCODE_PROG_RED)
                    waitForGrid(label)
                    waitForRows(R.id.home_apps, rows)
                    scenario.assertSaved(first, second)
                    scenario.onActivity { activity ->
                        assertSame("Red must keep the same grid tile focused", focused, activity.currentFocus)
                        assertEquals("Red must not briefly move focus elsewhere", 0, focusLosses)
                    }
                } finally {
                    scenario.onActivity { it.window.decorView.viewTreeObserver.removeOnGlobalFocusChangeListener(changed) }
                }
            }

            toggle("Music", listOf("games"), listOf("movies"))
            toggle("Music", listOf("games", "music"), listOf("movies"))
            press(KeyEvent.KEYCODE_DPAD_LEFT)
            waitForGrid("Movies")
            toggle("Movies", listOf("games", "music"))
            toggle("Movies", listOf("games", "music", "movies"))

            pressBackUnconditionally()
            waitForFavoritesPage("Music")
            waitForLines(listOf("Games", "Music", "Movies"))
        }
    }

    @Test
    fun redOnTheLastGridFavorite_keepsTheGridFocused_andBackReturnsToAppsUntilOneIsAdded() {
        launchWith(first = listOf("music")).use { scenario ->
            waitForFavoritesPage("Music")
            press(KeyEvent.KEYCODE_DPAD_LEFT)
            waitForGrid("Music")

            press(KeyEvent.KEYCODE_PROG_RED)
            waitForGrid("Music")
            scenario.assertSaved(emptyList())
            pressBackUnconditionally()
            waitForFavoritesPage()
            press(KeyEvent.KEYCODE_PROG_RED)
            waitForFavoritesPage()
            scenario.assertSaved(emptyList())

            press(KeyEvent.KEYCODE_DPAD_RIGHT)
            waitForGrid("Games")
            press(KeyEvent.KEYCODE_PROG_RED)
            waitForGrid("Games")
            scenario.assertSaved(listOf("games"))
            pressBackUnconditionally()
            waitForFavoritesPage("Games")
        }
    }

    @Test
    fun redOnFavoritesOrTheSettingsEntry_doesNotChangeSavedMembershipOrOpenTheGrid() {
        launchWith(first = listOf("games"), second = listOf("movies", "music")).use { scenario ->
            waitForFavoritesPage("Games")
            press(KeyEvent.KEYCODE_PROG_RED)
            waitForFavoritesPage("Games")
            scenario.assertSaved(listOf("games"), listOf("movies", "music"))

            press(KeyEvent.KEYCODE_DPAD_DOWN)
            waitForFavorite("Movies")
            press(KeyEvent.KEYCODE_PROG_RED)
            waitForFavoritesPage("Movies")
            scenario.assertSaved(listOf("games"), listOf("movies", "music"))

            press(KeyEvent.KEYCODE_DPAD_UP)
            waitForFavorite("Games")
            press(KeyEvent.KEYCODE_DPAD_UP)
            waitUntil(withId(R.id.home_settings), hasFocus())
            press(KeyEvent.KEYCODE_PROG_RED)
            waitUntil(withId(R.id.home_settings), hasFocus())
            waitUntil(withId(R.id.home_apps), withEffectiveVisibility(Visibility.INVISIBLE))
            scenario.assertSaved(listOf("games"), listOf("movies", "music"))
        }
    }

    @Test
    fun gridMenu_addsAndRemovesAFavorite_withoutLeavingTheGridOrChangingItsOrder() {
        launchWith(first = listOf("games")).use { scenario ->
            waitForFavoritesPage("Games")
            press(KeyEvent.KEYCODE_DPAD_LEFT)
            waitForGrid("Music")

            chooseInMenu(R.string.home_menu_move, R.string.home_menu_hide, R.string.home_menu_add_favorite)
            waitForGrid("Music")
            scenario.assertSaved(listOf("games", "music"))
            chooseInMenu(R.string.home_menu_move, R.string.home_menu_hide, R.string.home_menu_remove_favorite)
            waitForGrid("Music")
            scenario.assertSaved(listOf("games"))
            scenario.onActivity { activity ->
                val grid = activity.findViewById<ViewGroup>(R.id.home_apps)
                assertEquals(listOf("Games", "Movies", "Music"), (0 until grid.childCount).map { grid.getChildAt(it).contentDescription.toString() })
            }
            pressBackUnconditionally()
            waitForFavoritesPage("Games")
        }
    }

    @Test
    fun addingFromApps_thenRemovingTheLastFavorite_returnsToApps_withoutHidingTheApp() {
        launchWith().use { scenario ->
            waitForFavoritesPage()
            press(KeyEvent.KEYCODE_DPAD_RIGHT)
            waitForGrid("Games")
            chooseInMenu(R.string.home_menu_move, R.string.home_menu_hide, R.string.home_menu_add_favorite)
            waitForGrid("Games")
            scenario.assertSaved(listOf("games"))
            pressBackUnconditionally()
            waitForFavoritesPage("Games")

            longPressOk()
            waitForMenuEntry(R.string.home_menu_move)
            onView(withText(R.string.home_menu_hide)).inRoot(isDialog()).check(doesNotExist())
            for (entry in listOf(R.string.home_menu_rename, R.string.home_menu_tile_banner, R.string.home_menu_info)) {
                waitUntilMatches(withText(entry), isDisplayed(), TIMEOUT_MS, root = isDialog())
            }
            pressInMenu(KeyEvent.KEYCODE_DPAD_DOWN)
            waitForMenuEntry(R.string.home_menu_remove_favorite)
            pressInMenu(KeyEvent.KEYCODE_DPAD_CENTER)
            waitForFavoritesPage()
            scenario.assertSaved(emptyList())

            press(KeyEvent.KEYCODE_DPAD_RIGHT)
            waitForGrid("Games")
            chooseInMenu(R.string.home_menu_move, R.string.home_menu_hide, R.string.home_menu_add_favorite)
            waitForGrid("Games")
            pressBackUnconditionally()
            waitForFavoritesPage("Games")
        }
    }

    @Test
    fun movingDownIntoAnEmptySecondLine_andUpAgain_okSaves_andTheEmptyLineIsHiddenOutsideMoveMode() {
        launchWith(first = listOf("games", "movies")).use { scenario ->
            waitForFavoritesPage("Games")
            waitForEmptySecondLine(present = false)
            chooseInMenu(R.string.home_menu_move)
            waitUntil(withId(R.id.home_move_title), isDisplayed())
            waitForFavorite("Games")
            waitForEmptySecondLine(present = true)

            press(KeyEvent.KEYCODE_PROG_RED)
            waitForFavorite("Games")
            waitUntil(withId(R.id.home_move_title), isDisplayed())
            scenario.assertSaved(listOf("games", "movies"))
            press(KeyEvent.KEYCODE_DPAD_DOWN)
            waitForLines(listOf("Movies"), listOf("Games"))
            waitForFavorite("Games")
            scenario.assertSaved(listOf("games", "movies"))
            press(KeyEvent.KEYCODE_DPAD_CENTER)
            waitUntil(withId(R.id.home_move_title), withEffectiveVisibility(Visibility.GONE))
            waitForFavoritesPage("Games")
            scenario.assertSaved(listOf("movies"), listOf("games"))

            chooseInMenu(R.string.home_menu_move)
            waitUntil(withId(R.id.home_move_title), isDisplayed())
            press(KeyEvent.KEYCODE_DPAD_UP)
            waitForLines(listOf("Games", "Movies"))
            waitForEmptySecondLine(present = true)
            press(KeyEvent.KEYCODE_DPAD_CENTER)
            waitUntil(withId(R.id.home_move_title), withEffectiveVisibility(Visibility.GONE))
            waitForFavoritesPage("Games")
            waitForEmptySecondLine(present = false)
            scenario.assertSaved(listOf("games", "movies"))
        }
    }

    @Test
    fun backWhileMoving_savesTheSecondLine_andStaysOnFavorites() {
        launchWith(first = listOf("games", "movies")).use { scenario ->
            waitForFavoritesPage("Games")
            chooseInMenu(R.string.home_menu_move)
            waitUntil(withId(R.id.home_move_title), isDisplayed())
            press(KeyEvent.KEYCODE_DPAD_DOWN)
            waitForLines(listOf("Movies"), listOf("Games"))

            pressBackUnconditionally()

            waitUntil(withId(R.id.home_move_title), withEffectiveVisibility(Visibility.GONE))
            waitForFavoritesPage("Games")
            scenario.assertSaved(listOf("movies"), listOf("games"))
            pressBackUnconditionally()
            waitForFavoritesPage("Games")
            assertEquals(Lifecycle.State.RESUMED, scenario.state)
        }
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
        val rowGrid = Appearance(TileGeometry(
            verticalAlignment = VerticalAlignment.TOP,
            horizontalAlignment = HorizontalAlignment.LEFT,
            fullBottomRow = false,
        ))
    }
}
