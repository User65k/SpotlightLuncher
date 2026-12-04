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
import androidx.test.espresso.matcher.ViewMatchers.hasDescendant
import androidx.test.espresso.matcher.ViewMatchers.hasFocus
import androidx.test.espresso.matcher.ViewMatchers.isCompletelyDisplayed
import androidx.test.espresso.matcher.ViewMatchers.isDescendantOfA
import androidx.test.espresso.matcher.ViewMatchers.isRoot
import androidx.test.espresso.matcher.ViewMatchers.withContentDescription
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

    private fun launchWithContent(featured: Boolean = false): ActivityScenario<HomeActivity> {
        launcher = FakeContentLauncher()
        application.graph = object : AppGraph(application) {
            override val installedApps = FakeInstalledApps(List(APP_COUNT) { app("app%02d".format(it + 1)) })
            override val appArrangements = FakeAppArrangements()
            override val appCustomizations = FakeAppCustomizations()
            override val appearanceSettings = FakeAppearanceSettings(Appearance(TileGeometry(
                verticalAlignment = VerticalAlignment.TOP,
                horizontalAlignment = HorizontalAlignment.LEFT,
                fullBottomRow = false,
            )))
            override val contentSettings = FakeContentSettings(ContentPreferences(watchNextEnabled = true, channelsEnabled = true))
            override val tvContent = FakeTvContent(
                ContentCatalog(
                    watchNext = (1L..(MAX_PROGRAMS_PER_ROW + 3).toLong()).map { id ->
                        val entry = program(id)
                        if (featured && id == 1L) entry.copy(watchNextType = WatchNextType.NEW, posterUri = "content://sample/poster") else entry
                    },
                    channels = listOf(ContentChannel(1, source, "Films", (101L..103L).map(::program))),
                ),
                availability = ContentAccess.AVAILABLE,
            )
            override val contentLauncher = launcher
            override val contentArtwork = FakeContentArtwork<Bitmap>().apply {
                if (featured) images["content://sample/poster"] = plainImage(640, 360)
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
                val headerHeight = if (header.visibility == View.GONE) 0 else header.height
                assertEquals(activity.findViewById<ViewGroup>(HomeR.id.home_body).height, headerHeight + grid.height)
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
    fun readyFeaturedHeader_doesNotTakeFocus_andContentReturnsToTheDepartedTile() {
        launchWithContent(featured = true).use { scenario ->
            waitUntil(withId(HomeR.id.home_featured), isCompletelyDisplayed())
            scenario.onActivity { activity ->
                val header = activity.findViewById<View>(HomeR.id.home_featured)
                val grid = activity.findViewById<View>(HomeR.id.home_apps)
                assertTrue(header.height > 0)
                assertTrue(!header.hasFocusable())
                assertEquals(header.bottom, grid.top)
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

    private val channelRow: String get() = "channel:$source:1"

    private companion object {
        const val APP_COUNT = 12
        const val TIMEOUT_MS = 10_000L
    }
}
