package com.luncher.launcher.home

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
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
            override val appearanceSettings = FakeAppearanceSettings(Appearance())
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

    /** Observe actual child positions after a key, not the move controller's internal state. */
    private fun waitForLines(first: List<String>, second: List<String> = emptyList()) {
        waitUntil(withId(R.id.home_favorites), object : TypeSafeMatcher<View>() {
            override fun describeTo(description: Description) { description.appendText("favorites lines $first / $second") }
            override fun matchesSafely(view: View): Boolean {
                val tiles = view as ViewGroup
                if (tiles.isLayoutRequested) return false
                val children = (0 until tiles.childCount).map { tiles.getChildAt(it) }
                val lines = children.groupBy { it.top }.toSortedMap().values.map { line ->
                    line.sortedBy { it.left }.map { it.contentDescription.toString() }
                }
                return lines == listOf(first, second).filter { it.isNotEmpty() }
            }
        })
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
    fun eitherEdgeOfTheSecondLine_opensTheGrid_andBackRestoresItsDepartedTile() {
        launchWith(
            names = listOf("games", "movies", "music", "news", "sports"),
            first = listOf("games", "movies", "music"), second = listOf("news", "sports"),
        ).use { scenario ->
            waitForFavoritesPage("Games")
            press(KeyEvent.KEYCODE_DPAD_DOWN)
            waitForFavorite("News")
            press(KeyEvent.KEYCODE_DPAD_LEFT)
            waitForGrid("Sports")
            pressBackUnconditionally()
            waitForFavoritesPage("News")
            press(KeyEvent.KEYCODE_DPAD_RIGHT)
            waitForFavorite("Sports")
            press(KeyEvent.KEYCODE_DPAD_RIGHT)
            waitForGrid("Games")
            pressBackUnconditionally()
            waitForFavoritesPage("Sports")

            scenario.assertSaved(listOf("games", "movies", "music"), listOf("news", "sports"))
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
    }
}
