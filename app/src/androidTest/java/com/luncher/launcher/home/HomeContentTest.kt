package com.luncher.launcher.home

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.pressKey
import androidx.test.espresso.assertion.ViewAssertions.doesNotExist
import androidx.test.espresso.matcher.ViewMatchers.Visibility
import androidx.test.espresso.matcher.ViewMatchers.hasDescendant
import androidx.test.espresso.matcher.ViewMatchers.hasFocus
import androidx.test.espresso.matcher.ViewMatchers.isCompletelyDisplayed
import androidx.test.espresso.matcher.ViewMatchers.isDescendantOfA
import androidx.test.espresso.matcher.ViewMatchers.isRoot
import androidx.test.espresso.matcher.ViewMatchers.withContentDescription
import androidx.test.espresso.matcher.ViewMatchers.withEffectiveVisibility
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.withTagValue
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.luncher.domain.appearance.Appearance
import com.luncher.domain.appearance.FakeAppearanceSettings
import com.luncher.domain.appearance.HorizontalAlignment
import com.luncher.domain.appearance.TileGeometry
import com.luncher.domain.appearance.VerticalAlignment
import com.luncher.domain.apps.FakeAppArrangements
import com.luncher.domain.apps.FakeAppCustomizations
import com.luncher.domain.apps.FakeAppImages
import com.luncher.domain.apps.FakeInstalledApps
import com.luncher.domain.apps.FakeInstalledApps.Companion.app
import com.luncher.domain.content.ContentAccess
import com.luncher.domain.content.ContentCatalog
import com.luncher.domain.content.ContentChannel
import com.luncher.domain.content.ContentPreferences
import com.luncher.domain.content.ContentProgram
import com.luncher.domain.content.FakeContentArtwork
import com.luncher.domain.content.FakeContentLauncher
import com.luncher.domain.content.FakeContentSettings
import com.luncher.domain.content.FakeContentSourceImages
import com.luncher.domain.content.FakeTvContent
import com.luncher.domain.content.MAX_PROGRAMS_PER_ROW
import com.luncher.domain.content.WatchNextType
import com.luncher.domain.pictures.FakePictureImages
import com.luncher.domain.wallpaper.FakeStoredWallpaper
import com.luncher.domain.wallpaper.Wallpaper
import com.luncher.launcher.AppGraph
import com.luncher.launcher.LuncherApplication
import com.luncher.launcher.testing.RetryWhenCovered
import com.luncher.launcher.testing.matchesNow
import com.luncher.launcher.testing.resolvedHome
import com.luncher.launcher.testing.waitForFocus
import com.luncher.launcher.testing.waitForHomeScreen
import com.luncher.launcher.testing.waitUntilMatches
import com.luncher.launcher.wallpaper.BlurredWallpaperFrost
import com.luncher.launcher.home.R as HomeR
import org.hamcrest.Matcher
import org.hamcrest.Matchers.allOf
import org.hamcrest.Matchers.equalTo
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Published content on a real device: focus moves only through injected remote keys. */
@RunWith(AndroidJUnit4::class)
class HomeContentTest {

    @get:Rule
    val retryWhenCovered = RetryWhenCovered()

    private val application = ApplicationProvider.getApplicationContext<LuncherApplication>()
    private val source = app("app01").launchable.packageName

    /** New for every launch, including a covered test's retry. */
    private lateinit var launcher: FakeContentLauncher
    private lateinit var installed: FakeInstalledApps
    private lateinit var settings: FakeContentSettings

    @Before
    fun startFromTheHomeScreen() {
        assertNotEquals(
            "Luncher is the device's home app; re-enable the stock launcher first (docs/INSTRUMENTED-TESTS.md)",
            application.packageName,
            resolvedHome(),
        )
        waitForHomeScreen()
    }

    @After
    fun restoreRealPorts() {
        application.graph = AppGraph(application)
    }

    private fun program(id: Long) = ContentProgram(
        id, source, "Program $id", "intent://program/$id", watchNextType = WatchNextType.CONTINUE,
    )

    private fun featuredPrograms() = listOf(1_001L, 1_002L).map { id ->
        program(id).copy(watchNextType = WatchNextType.NEW, posterUri = "content://sample/poster/$id")
    }

    private fun launchWithContent(featured: Boolean = false): ActivityScenario<HomeActivity> {
        launcher = FakeContentLauncher()
        installed = FakeInstalledApps(List(APP_COUNT) { app("app%02d".format(it + 1)) })
        settings = FakeContentSettings(ContentPreferences(watchNextEnabled = true, channelsEnabled = true))
        application.graph = object : AppGraph(application) {
            override val installedApps = installed
            override val appArrangements = FakeAppArrangements()
            override val appCustomizations = FakeAppCustomizations()
            override val appearanceSettings = FakeAppearanceSettings(Appearance(TileGeometry(
                verticalAlignment = VerticalAlignment.TOP,
                horizontalAlignment = HorizontalAlignment.LEFT,
                fullBottomRow = false,
            )))
            override val contentSettings = settings
            override val tvContent = FakeTvContent(
                ContentCatalog(
                    // NEW entries stay beyond the row cap so existing Watch Next cards 1 and 2 do not change.
                    watchNext = (1L..(MAX_PROGRAMS_PER_ROW + 3).toLong()).map(::program) +
                        if (featured) featuredPrograms() else emptyList(),
                    channels = listOf(ContentChannel(1, source, "Films", (101L..103L).map(::program))),
                ),
                availability = ContentAccess.AVAILABLE,
            )
            override val contentLauncher = launcher
            override val contentArtwork = FakeContentArtwork<Bitmap>().apply {
                if (featured) for (entry in featuredPrograms()) images[checkNotNull(entry.posterUri)] = plainImage(640, 360)
            }
            override val contentSourceImages = FakeContentSourceImages<Bitmap>().apply {
                if (featured) images[source] = plainImage(48, 48)
            }
            // No installed packages, artwork providers, kept tile images or wallpaper files needed.
            override val appImages = FakeAppImages { _, _, width, height -> plainImage(width, height) }
            override val appBanners = FakeAppImages { _, _, width, height -> plainImage(width, height) }
            override val wallpaper = Wallpaper(
                FakeStoredWallpaper(),
                FakePictureImages { _, width, height, _ -> plainImage(width, height) },
                BlurredWallpaperFrost(), appearanceSettings, jobs,
            ) { Handler(Looper.getMainLooper()).post(it) }
        }
        return ActivityScenario.launch(HomeActivity::class.java)
    }

    private fun plainImage(width: Int, height: Int): Bitmap =
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF336699.toInt()) }

    private fun press(keyCode: Int) {
        onView(isRoot()).perform(pressKey(keyCode))
    }

    private fun row(id: String): Matcher<View> =
        allOf(withTagValue(equalTo<Any>(id)), isDescendantOfA(withId(HomeR.id.home_content_rows)))

    /** IDs repeat across rows; a program's tag alone is not a unique card matcher. */
    private fun card(rowId: String, id: Long): Matcher<View> = allOf(
        withId(HomeR.id.home_content_card), withTagValue(equalTo<Any>("$source:$id")), isDescendantOfA(row(rowId)),
    )

    private fun waitUntil(view: Matcher<View>, condition: Matcher<View>) = waitUntilMatches(view, condition, TIMEOUT_MS)

    private fun waitForCard(rowId: String, id: Long) =
        waitUntil(card(rowId, id), allOf(hasFocus(), isCompletelyDisplayed()))

    /** Walk through the actual grid, rather than assuming a TV's number of columns or setting focus. */
    private fun downIntoContent(scenario: ActivityScenario<HomeActivity>): String {
        waitUntil(withContentDescription("App01"), hasFocus())
        waitUntil(withId(HomeR.id.home_content_rows), hasDescendant(withTagValue(equalTo<Any>("watch_next"))))
        waitForFocus(HomeActivity::class.java)
        var departedTile: String? = null
        var departedFromBottom = false
        for (step in 0 until APP_COUNT) {
            if (matchesNow(card("watch_next", 1), hasFocus())) break
            scenario.onActivity { activity ->
                val grid = activity.findViewById<ViewGroup>(HomeR.id.home_apps)
                val header = activity.findViewById<View>(HomeR.id.home_featured)
                val body = activity.findViewById<View>(HomeR.id.home_body)
                if (header.visibility == View.GONE) assertEquals(0, grid.top)
                else {
                    assertEquals(body.height, header.height)
                    assertTrue("Only captions reserve space above the grid", grid.top > 0)
                }
                assertEquals(body.height, grid.bottom)
                assertEquals(body.height - grid.top, grid.height)
                assertTrue("Before Down ${step + 1}, focus must still be in the grid until its bottom row", grid.hasFocus())
                val focused = checkNotNull(grid.findFocus())
                departedTile = focused.contentDescription.toString()
                departedFromBottom = focused.bottom == (0 until grid.childCount).maxOf { grid.getChildAt(it).bottom }
            }
            press(KeyEvent.KEYCODE_DPAD_DOWN)
        }
        waitForCard("watch_next", 1)
        assertTrue("Content must be reached from the grid's bottom row", departedFromBottom)
        assertNotEquals("Down must traverse app rows before content", "App01", departedTile)
        return checkNotNull(departedTile)
    }

    @Test
    fun dpad_traversesTheBoundedCarousels_andUpReturnsToTheDepartedGridTile() {
        launchWithContent().use { scenario ->
            val departedTile = downIntoContent(scenario)

            repeat(2) { press(KeyEvent.KEYCODE_DPAD_LEFT) }
            waitForCard("watch_next", 1)
            for (id in 2L..MAX_PROGRAMS_PER_ROW.toLong()) {
                press(KeyEvent.KEYCODE_DPAD_RIGHT)
                waitForCard("watch_next", id)
            }
            repeat(2) { press(KeyEvent.KEYCODE_DPAD_RIGHT) }
            waitForCard("watch_next", MAX_PROGRAMS_PER_ROW.toLong())
            for (id in (MAX_PROGRAMS_PER_ROW + 1L)..(MAX_PROGRAMS_PER_ROW + 3L)) {
                onView(card("watch_next", id)).check(doesNotExist())
            }

            // The shorter channel clamps the column; Down at the last row cannot leave it.
            press(KeyEvent.KEYCODE_DPAD_DOWN)
            waitForCard(channelRow, 103)
            press(KeyEvent.KEYCODE_DPAD_DOWN)
            waitForCard(channelRow, 103)
            press(KeyEvent.KEYCODE_DPAD_UP)
            waitForCard("watch_next", 3)
            press(KeyEvent.KEYCODE_DPAD_UP)
            waitUntil(withContentDescription(departedTile), allOf(hasFocus(), isCompletelyDisplayed()))
            scenario.onActivity { assertTrue(launcher.opened.isEmpty()) }
        }
    }

    @Test
    fun okOnASelectedCard_opensItsProgramThroughTheFakeLauncher_onlyOncePerPress() {
        launchWithContent().use { scenario ->
            downIntoContent(scenario)
            press(KeyEvent.KEYCODE_DPAD_RIGHT)
            waitForCard("watch_next", 2)
            scenario.onActivity { assertTrue(launcher.opened.isEmpty()) }

            press(KeyEvent.KEYCODE_DPAD_CENTER)

            waitForCard("watch_next", 2)
            scenario.onActivity { assertEquals(listOf(program(2)), launcher.opened) }
            press(KeyEvent.KEYCODE_DPAD_DOWN)
            waitForCard(channelRow, 102)
            press(KeyEvent.KEYCODE_DPAD_CENTER)

            waitForCard(channelRow, 102)
            scenario.onActivity { assertEquals(listOf(program(2), program(102)), launcher.opened) }
            assertEquals(Lifecycle.State.RESUMED, scenario.state)
        }
    }

    @Test
    fun readyFeaturedHeader_isFocusableWithoutTakingFocus_andContentReturnsToTheDepartedTile() {
        launchWithContent(featured = true).use { scenario ->
            waitUntil(withId(HomeR.id.home_featured), isCompletelyDisplayed())
            scenario.onActivity { activity ->
                val header = activity.findViewById<View>(HomeR.id.home_featured)
                val grid = activity.findViewById<View>(HomeR.id.home_apps)
                val body = activity.findViewById<View>(HomeR.id.home_body)
                assertEquals(body.height, header.height)
                assertTrue(header.hasFocusable())
                assertFalse(header.hasFocus())
                assertTrue(grid.top > 0)
                assertEquals(body.height, grid.bottom)
            }
            val departedTile = downIntoContent(scenario)
            press(KeyEvent.KEYCODE_DPAD_RIGHT)
            waitForCard("watch_next", 2)
            press(KeyEvent.KEYCODE_DPAD_UP)
            waitUntil(withContentDescription(departedTile), allOf(hasFocus(), isCompletelyDisplayed()))
            waitUntil(withId(HomeR.id.home_featured), isCompletelyDisplayed())
            scenario.onActivity { activity ->
                assertEquals(0, activity.findViewById<View>(HomeR.id.home_body).scrollY)
                assertTrue(launcher.opened.isEmpty())
            }
        }
    }

    /** Enter from a non-default first-row app so Down must remember the departed tile. */
    private fun upIntoFeatured(): String {
        waitUntil(withId(HomeR.id.home_featured), isCompletelyDisplayed())
        waitUntil(withContentDescription("App01"), hasFocus())
        waitForFocus(HomeActivity::class.java)
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        waitUntil(withContentDescription("App02"), hasFocus())
        press(KeyEvent.KEYCODE_DPAD_UP)
        waitUntil(withId(HomeR.id.home_featured), allOf(hasFocus(), isCompletelyDisplayed()))
        return "App02"
    }

    private fun waitForFeatured(program: ContentProgram) = waitUntil(
        withId(HomeR.id.home_featured),
        allOf(hasFocus(), isCompletelyDisplayed(), withContentDescription("App01, ${program.title}")),
    )

    @Test
    fun featuredKeys_switchPreviousAndNext_openTheShownProgramOnce_andReturnToTheDepartedAppOrSettings() {
        launchWithContent(featured = true).use { scenario ->
            val departed = upIntoFeatured()
            // Rotation may have advanced during startup; once focused, the shown selection is stable.
            var shown: ContentProgram? = null
            scenario.onActivity { activity ->
                val description = activity.findViewById<View>(HomeR.id.home_featured).contentDescription.toString()
                shown = featuredPrograms().single { description == "App01, ${it.title}" }
            }
            val first = checkNotNull(shown)
            val next = featuredPrograms().single { it != first }
            press(KeyEvent.KEYCODE_DPAD_RIGHT)
            waitForFeatured(next)
            press(KeyEvent.KEYCODE_DPAD_LEFT)
            waitForFeatured(first)
            scenario.onActivity { assertTrue(launcher.opened.isEmpty()) }
            press(KeyEvent.KEYCODE_DPAD_CENTER)
            waitForFeatured(first)
            scenario.onActivity { assertEquals(listOf(first), launcher.opened) }
            press(KeyEvent.KEYCODE_DPAD_RIGHT)
            waitForFeatured(next)
            press(KeyEvent.KEYCODE_DPAD_CENTER)
            waitForFeatured(next)
            scenario.onActivity { assertEquals(listOf(first, next), launcher.opened) }

            press(KeyEvent.KEYCODE_DPAD_DOWN)
            waitUntil(withContentDescription(departed), allOf(hasFocus(), isCompletelyDisplayed()))
            press(KeyEvent.KEYCODE_DPAD_UP)
            waitUntil(withId(HomeR.id.home_featured), hasFocus())
            press(KeyEvent.KEYCODE_DPAD_UP)
            waitUntil(withId(HomeR.id.home_settings), hasFocus())
            scenario.onActivity { assertEquals(listOf(first, next), launcher.opened) }
            assertEquals(Lifecycle.State.RESUMED, scenario.state)
        }
    }

    @Test
    fun appRefreshWhileFeaturedIsFocused_keepsFocus_andDownReturnsToTheDepartedApp() {
        launchWithContent(featured = true).use { scenario ->
            val departed = upIntoFeatured()
            scenario.onActivity { installed.apps = installed.apps + app("app00") }
            waitUntil(withContentDescription("App00"), isCompletelyDisplayed())
            waitUntil(withId(HomeR.id.home_featured), hasFocus())
            scenario.onActivity { activity ->
                assertEquals(APP_COUNT + 1, activity.findViewById<ViewGroup>(HomeR.id.home_apps).childCount)
            }
            press(KeyEvent.KEYCODE_DPAD_DOWN)
            waitUntil(withContentDescription(departed), allOf(hasFocus(), isCompletelyDisplayed()))
            scenario.onActivity { assertTrue(launcher.opened.isEmpty()) }
        }
    }

    @Test
    fun filteringFocusedFeatured_returnsToTheDepartedGridApp_andReleasesTheCaptionSpace() {
        launchWithContent(featured = true).use { scenario ->
            val departed = upIntoFeatured()
            scenario.onActivity {
                settings.save(settings.read().copy(watchNextTypes = WatchNextType.entries.toSet() - WatchNextType.NEW))
            }
            waitUntil(withId(HomeR.id.home_featured), withEffectiveVisibility(Visibility.GONE))
            waitUntil(withContentDescription(departed), allOf(hasFocus(), isCompletelyDisplayed()))
            scenario.onActivity { activity ->
                val body = activity.findViewById<View>(HomeR.id.home_body)
                val grid = activity.findViewById<View>(HomeR.id.home_apps)
                assertEquals(0, grid.top)
                assertEquals(body.height, grid.height)
                assertEquals(0, body.scrollY)
                assertTrue(launcher.opened.isEmpty())
            }
        }
    }

    @Test
    fun filteringFocusedFeatured_afterTheDepartedAppWasRemoved_returnsToARemainingGridApp() {
        launchWithContent(featured = true).use { scenario ->
            upIntoFeatured()
            scenario.onActivity { installed.apps = installed.apps.filterNot { it.launchable == app("app02").launchable } }
            onView(withContentDescription("App02")).check(doesNotExist())
            waitUntil(withId(HomeR.id.home_featured), hasFocus())
            scenario.onActivity {
                settings.save(settings.read().copy(disabledWatchNextSources = setOf(source)))
            }
            waitUntil(withId(HomeR.id.home_featured), withEffectiveVisibility(Visibility.GONE))
            waitUntil(withId(HomeR.id.home_apps), hasDescendant(hasFocus()))
            scenario.onActivity { activity ->
                val grid = activity.findViewById<ViewGroup>(HomeR.id.home_apps)
                assertNotEquals("App02", checkNotNull(grid.findFocus()).contentDescription.toString())
                assertEquals(0, activity.findViewById<View>(HomeR.id.home_body).scrollY)
                assertTrue(launcher.opened.isEmpty())
            }
        }
    }

    private val channelRow: String get() = "channel:$source:1"

    private companion object {
        const val APP_COUNT = 12
        const val TIMEOUT_MS = 10_000L
    }
}
