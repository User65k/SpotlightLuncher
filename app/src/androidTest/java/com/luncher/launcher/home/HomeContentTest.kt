package com.luncher.launcher.home

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.TextUtils
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.TextView
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.pressKey
import androidx.test.espresso.assertion.ViewAssertions.doesNotExist
import androidx.test.espresso.matcher.RootMatchers.isDialog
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
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.platform.io.PlatformTestStorageRegistry
import com.luncher.domain.appearance.Appearance
import com.luncher.domain.appearance.FakeAppearanceSettings
import com.luncher.domain.appearance.HorizontalAlignment
import com.luncher.domain.appearance.TileGeometry
import com.luncher.domain.appearance.VerticalAlignment
import com.luncher.domain.apps.AppArrangement
import com.luncher.domain.apps.FakeAppArrangements
import com.luncher.domain.apps.FakeAppCustomizations
import com.luncher.domain.apps.FakeAppImages
import com.luncher.domain.apps.FakeInstalledApps
import com.luncher.domain.apps.FakeInstalledApps.Companion.app
import com.luncher.domain.content.ChannelId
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
import com.luncher.domain.content.dismissal
import com.luncher.domain.layout.TileLayouts
import com.luncher.domain.pictures.FakePictureImages
import com.luncher.domain.wallpaper.FakeStoredWallpaper
import com.luncher.domain.wallpaper.Wallpaper
import com.luncher.launcher.AppGraph
import com.luncher.launcher.LuncherApplication
import com.luncher.launcher.testing.RetryWhenCovered
import com.luncher.launcher.testing.longPressOk
import com.luncher.launcher.testing.matchesNow
import com.luncher.launcher.testing.resolvedHome
import com.luncher.launcher.testing.waitForFocus
import com.luncher.launcher.testing.waitForHomeScreen
import com.luncher.launcher.testing.waitUntilMatches
import com.luncher.launcher.wallpaper.BlurredWallpaperFrost
import com.luncher.launcher.home.R as HomeR
import org.hamcrest.Description
import org.hamcrest.Matcher
import org.hamcrest.TypeSafeMatcher
import org.hamcrest.Matchers.allOf
import org.hamcrest.Matchers.equalTo
import org.hamcrest.Matchers.not
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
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
    private lateinit var content: FakeTvContent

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

    private fun cardDetailsCatalog() = ContentCatalog(
        watchNext = listOf(program(1).copy(contentId = "film-one"), program(2), program(3)),
        channels = listOf(ContentChannel(1, source, "Films", listOf(
            program(101).copy(
                watchNextType = null, posterAspectRatio = 2f / 3f,
                description = "The first film's story.",
            ),
            program(102).copy(
                watchNextType = null,
                description = "The second film's story is longer and can wrap onto two lines without moving the cards.",
            ),
            program(103).copy(watchNextType = null),
        ))),
    )

    private fun channelControlsCatalog() = ContentCatalog(
        watchNext = listOf(program(1), program(2)),
        channels = (1L..3L).map { id ->
            ContentChannel(id, source, "Channel $id", (1L..2L).map { card ->
                program(id * 100 + card).copy(watchNextType = null)
            })
        },
    )

    private fun launchWithContent(featured: Boolean = false, catalog: ContentCatalog? = null): ActivityScenario<HomeActivity> {
        launcher = FakeContentLauncher()
        installed = FakeInstalledApps(List(APP_COUNT) { app("app%02d".format(it + 1)) })
        settings = FakeContentSettings(ContentPreferences(watchNextEnabled = true, channelsEnabled = true))
        content = FakeTvContent(
            catalog ?: ContentCatalog(
                // NEW entries stay beyond the row cap so existing Watch Next cards 1 and 2 do not change.
                watchNext = (1L..(MAX_PROGRAMS_PER_ROW + 3).toLong()).map(::program) +
                    if (featured) featuredPrograms() else emptyList(),
                channels = listOf(ContentChannel(1, source, "Films", (101L..103L).map(::program))),
            ),
            availability = ContentAccess.AVAILABLE,
        )
        application.graph = object : AppGraph(application) {
            override val installedApps = installed
            override val appArrangements = FakeAppArrangements(AppArrangement.NONE.copy(
                favorites = installed.apps.take(APP_COUNT / 2).map { it.launchable },
                secondFavorites = installed.apps.drop(APP_COUNT / 2).map { it.launchable },
            ))
            override val appCustomizations = FakeAppCustomizations()
            override val appearanceSettings = FakeAppearanceSettings(Appearance(TileGeometry(
                verticalAlignment = VerticalAlignment.TOP,
                horizontalAlignment = HorizontalAlignment.LEFT,
                fullBottomRow = false,
            )))
            override val contentSettings = settings
            override val tvContent = content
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

    /** One held Left, not two presses: its repeat must not count as the hide command. */
    private fun pressLeftWithRepeat() {
        waitForFocus(HomeActivity::class.java)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val down = SystemClock.uptimeMillis()
        try {
            instrumentation.sendKeySync(KeyEvent(down, down, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, 0))
            instrumentation.sendKeySync(KeyEvent(down, SystemClock.uptimeMillis(), KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, 1))
        } finally {
            instrumentation.sendKeySync(KeyEvent(down, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_LEFT, 0))
        }
    }

    private fun pressInMenu(keyCode: Int) {
        onView(isRoot()).inRoot(isDialog()).perform(pressKey(keyCode))
    }

    private fun waitForRemoveInMenu() = waitUntilMatches(
        withText(HomeR.string.home_content_remove), allOf(hasFocus(), isCompletelyDisplayed()),
        TIMEOUT_MS, root = isDialog(),
    )

    private fun row(id: String): Matcher<View> =
        allOf(withTagValue(equalTo<Any>(id)), isDescendantOfA(withId(HomeR.id.home_content_rows)))

    /** IDs repeat across rows; a program's tag alone is not a unique card matcher. */
    private fun card(rowId: String, id: Long): Matcher<View> = allOf(
        withId(HomeR.id.home_content_card), withTagValue(equalTo<Any>("$source:$id")), isDescendantOfA(row(rowId)),
    )

    private fun waitUntil(view: Matcher<View>, condition: Matcher<View>) = waitUntilMatches(view, condition, TIMEOUT_MS)

    private fun waitForCard(rowId: String, id: Long) =
        waitUntil(card(rowId, id), allOf(hasFocus(), isCompletelyDisplayed()))

    private fun waitForContentRows(vararg ids: String) = waitUntil(
        withId(HomeR.id.home_content_rows), object : TypeSafeMatcher<View>() {
            override fun describeTo(description: Description) { description.appendText("content rows in order ${ids.toList()}") }
            override fun matchesSafely(view: View): Boolean = view is ViewGroup &&
                view.childCount == ids.size && ids.indices.all { view.getChildAt(it).tag == ids[it] }
        },
    )

    private fun favorite(label: String): Matcher<View> = allOf(
        withContentDescription(label), isDescendantOfA(withId(HomeR.id.home_favorites)),
    )

    /** Walk through the saved favorites lines with keys, never setting focus on a tile. */
    private fun downIntoContent(scenario: ActivityScenario<HomeActivity>): String {
        waitUntil(favorite("App01"), hasFocus())
        waitUntil(withId(HomeR.id.home_content_rows), hasDescendant(withTagValue(equalTo<Any>("watch_next"))))
        waitForFocus(HomeActivity::class.java)
        var departedTile: String? = null
        var departedFromBottom = false
        for (step in 0 until APP_COUNT) {
            if (matchesNow(card("watch_next", 1), hasFocus())) break
            scenario.onActivity { activity ->
                val favorites = activity.findViewById<ViewGroup>(HomeR.id.home_favorites)
                val header = activity.findViewById<View>(HomeR.id.home_featured)
                val body = activity.findViewById<View>(HomeR.id.home_body)
                if (header.visibility == View.GONE) assertEquals(0, favorites.top)
                else {
                    assertEquals(body.height, header.height)
                    assertTrue("Only captions reserve space above favorites", favorites.top > 0)
                }
                assertEquals(body.height, favorites.bottom)
                assertEquals(body.height - favorites.top, favorites.height)
                assertTrue("Before Down ${step + 1}, focus must stay in favorites until the second line", favorites.hasFocus())
                val focused = checkNotNull(favorites.findFocus())
                departedTile = focused.contentDescription.toString()
                departedFromBottom = focused.bottom == (0 until favorites.childCount).maxOf { favorites.getChildAt(it).bottom }
            }
            press(KeyEvent.KEYCODE_DPAD_DOWN)
        }
        waitForCard("watch_next", 1)
        assertTrue("Content must be reached from the second favorites line", departedFromBottom)
        assertNotEquals("Down must traverse both favorites lines before content", "App01", departedTile)
        return checkNotNull(departedTile)
    }

    @Test
    fun dpad_traversesTheBoundedCarousels_andUpReturnsToTheDepartedFavorite() {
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
            waitUntil(favorite(departedTile), allOf(hasFocus(), isCompletelyDisplayed()))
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
    fun leftAtTheFirstChannelCard_reordersOnlyVisibleChannelsWithinBounds_andRightExitsOnThatCard() {
        val catalog = channelControlsCatalog()
        val first = ChannelId(source, 1)
        val second = ChannelId(source, 2)
        val third = ChannelId(source, 3)
        val empty = ChannelId(source, 4)
        val hidden = ChannelId(source, 5)
        val initial = ContentPreferences(
            watchNextEnabled = true, channelsEnabled = true,
            channelOrder = listOf(first, empty, hidden, second, third),
            channelOverrides = mapOf(hidden to false),
        )
        launchWithContent(catalog = catalog.copy(channels = catalog.channels + listOf(
            ContentChannel(empty.id, source, "Empty", emptyList()),
            ContentChannel(hidden.id, source, "Hidden", listOf(program(501).copy(watchNextType = null))),
        ))).use { scenario ->
            scenario.onActivity { settings.save(initial) }
            downIntoContent(scenario)
            // Watch Next never enters the channel controls, even after a second Left.
            repeat(2) { press(KeyEvent.KEYCODE_DPAD_LEFT) }
            waitForCard("watch_next", 1)
            scenario.onActivity { assertEquals(initial, settings.read()) }
            press(KeyEvent.KEYCODE_DPAD_DOWN)
            waitForCard(channelRow(1), 101)

            var originalRows = emptyList<View>()
            lateinit var movingCard: View
            var focusLosses = 0
            val focusChanged = ViewTreeObserver.OnGlobalFocusChangeListener { previous, next ->
                if (previous === movingCard && next !== movingCard) focusLosses++
            }
            scenario.onActivity { activity ->
                val rows = activity.findViewById<ViewGroup>(HomeR.id.home_content_rows)
                originalRows = (0 until rows.childCount).map { rows.getChildAt(it) }
                movingCard = rows.findViewWithTag<ViewGroup>(channelRow(1)).findViewWithTag("$source:101")
                activity.window.decorView.viewTreeObserver.addOnGlobalFocusChangeListener(focusChanged)
            }
            fun assertRowsAndFocusSurvive() = scenario.onActivity { activity ->
                val rows = activity.findViewById<ViewGroup>(HomeR.id.home_content_rows)
                for (original in originalRows) {
                    assertSame("Reordering must keep each row view", original, rows.findViewWithTag<View>(original.tag))
                }
                assertSame("Reordering must keep the focused card", movingCard,
                    rows.findViewWithTag<ViewGroup>(channelRow(1)).findViewWithTag<View>("$source:101"))
                assertSame("The moved card must keep focus", movingCard, activity.currentFocus)
                assertEquals("Swapping rows must not briefly move focus elsewhere", 0, focusLosses)
                assertTrue(movingCard.hasWindowFocus())
            }

            saveScreen("home_channel_first")
            pressLeftWithRepeat()
            waitForCard(channelRow(1), 101)
            saveScreen("home_channel_reordering")
            press(KeyEvent.KEYCODE_DPAD_UP)
            waitForCard(channelRow(1), 101)
            waitForContentRows("watch_next", channelRow(1), channelRow(2), channelRow(3))
            scenario.onActivity { assertEquals(initial, settings.read()) }

            press(KeyEvent.KEYCODE_DPAD_DOWN)
            waitForCard(channelRow(1), 101)
            waitForContentRows("watch_next", channelRow(2), channelRow(1), channelRow(3))
            val middle = initial.copy(channelOrder = listOf(second, empty, hidden, first, third))
            scenario.onActivity { assertEquals(middle, settings.read()) }
            assertRowsAndFocusSurvive()
            press(KeyEvent.KEYCODE_DPAD_DOWN)
            waitForCard(channelRow(1), 101)
            waitForContentRows("watch_next", channelRow(2), channelRow(3), channelRow(1))
            val last = initial.copy(channelOrder = listOf(second, empty, hidden, third, first))
            scenario.onActivity { assertEquals(last, settings.read()) }
            assertRowsAndFocusSurvive()
            press(KeyEvent.KEYCODE_DPAD_DOWN)
            waitForCard(channelRow(1), 101)
            waitForContentRows("watch_next", channelRow(2), channelRow(3), channelRow(1))
            scenario.onActivity { assertEquals(last, settings.read()) }
            assertRowsAndFocusSurvive()
            press(KeyEvent.KEYCODE_DPAD_UP)
            waitForCard(channelRow(1), 101)
            waitForContentRows("watch_next", channelRow(2), channelRow(1), channelRow(3))
            scenario.onActivity { assertEquals(middle, settings.read()) }
            assertRowsAndFocusSurvive()

            press(KeyEvent.KEYCODE_DPAD_RIGHT)
            waitForCard(channelRow(1), 101)
            scenario.onActivity { activity ->
                val rows = activity.findViewById<ViewGroup>(HomeR.id.home_content_rows)
                val above = rows.findViewWithTag<ViewGroup>(channelRow(2)).findViewWithTag<View>("$source:201")
                val below = rows.findViewWithTag<ViewGroup>(channelRow(3)).findViewWithTag<View>("$source:301")
                assertSame(above, movingCard.focusSearch(View.FOCUS_UP))
                assertSame(below, movingCard.focusSearch(View.FOCUS_DOWN))
                assertSame(movingCard, above.focusSearch(View.FOCUS_DOWN))
                assertSame(movingCard, below.focusSearch(View.FOCUS_UP))
                activity.window.decorView.viewTreeObserver.removeOnGlobalFocusChangeListener(focusChanged)
            }
            press(KeyEvent.KEYCODE_DPAD_DOWN)
            waitForCard(channelRow(3), 301)
            press(KeyEvent.KEYCODE_DPAD_UP)
            waitForCard(channelRow(1), 101)
            press(KeyEvent.KEYCODE_DPAD_RIGHT)
            waitForCard(channelRow(1), 102)
            press(KeyEvent.KEYCODE_DPAD_LEFT)
            waitForCard(channelRow(1), 101)
            press(KeyEvent.KEYCODE_DPAD_UP)
            waitForCard(channelRow(2), 201)
            press(KeyEvent.KEYCODE_DPAD_UP)
            waitForCard("watch_next", 1)
            waitForContentRows("watch_next", channelRow(2), channelRow(1), channelRow(3))
            scenario.onActivity {
                assertEquals(middle, settings.read())
                assertTrue(launcher.opened.isEmpty())
            }
        }
    }

    @Test
    fun leftAgainWhileReordering_hidesOnlyThatChannel_andRestoringItsSettingKeepsTheSavedOrder() {
        val first = ChannelId(source, 1)
        val second = ChannelId(source, 2)
        val third = ChannelId(source, 3)
        val initial = ContentPreferences(
            watchNextEnabled = true, channelsEnabled = true,
            disabledChannelSources = setOf(source),
            channelOverrides = mapOf(first to true, second to true, third to true),
            channelOrder = listOf(third, first, second),
        )
        launchWithContent(catalog = channelControlsCatalog()).use { scenario ->
            scenario.onActivity { settings.save(initial) }
            downIntoContent(scenario)
            waitForContentRows("watch_next", channelRow(3), channelRow(1), channelRow(2))
            press(KeyEvent.KEYCODE_DPAD_DOWN)
            waitForCard(channelRow(3), 301)
            press(KeyEvent.KEYCODE_DPAD_DOWN)
            waitForCard(channelRow(1), 101)
            press(KeyEvent.KEYCODE_DPAD_LEFT)
            waitForCard(channelRow(1), 101)
            scenario.onActivity { assertEquals(initial, settings.read()) }
            press(KeyEvent.KEYCODE_DPAD_LEFT)

            // The following channel takes the hidden middle row's index, on its first card.
            waitForCard(channelRow(2), 201)
            waitForContentRows("watch_next", channelRow(3), channelRow(2))
            val hiddenFirst = initial.copy(channelOverrides = initial.channelOverrides + (first to false))
            scenario.onActivity {
                assertEquals(hiddenFirst, settings.read())
                assertTrue(launcher.opened.isEmpty())
            }
            onView(row(channelRow(1))).check(doesNotExist())
            // Re-enable through the same preference the channel settings screen writes.
            scenario.onActivity {
                val current = settings.read()
                settings.save(current.copy(channelOverrides = current.channelOverrides + (first to true)))
            }
            waitForContentRows("watch_next", channelRow(3), channelRow(1), channelRow(2))
            scenario.onActivity { assertEquals(initial, settings.read()) }
            press(KeyEvent.KEYCODE_DPAD_UP)
            waitForCard(channelRow(1), 101)
            press(KeyEvent.KEYCODE_DPAD_DOWN)
            waitForCard(channelRow(2), 201)
            repeat(2) { press(KeyEvent.KEYCODE_DPAD_LEFT) }

            // Hiding the last row falls back to the previous channel, not Watch Next.
            waitForCard(channelRow(1), 101)
            waitForContentRows("watch_next", channelRow(3), channelRow(1))
            val hiddenSecond = initial.copy(channelOverrides = initial.channelOverrides + (second to false))
            scenario.onActivity {
                assertEquals(hiddenSecond, settings.read())
                settings.save(settings.read().copy(watchNextEnabled = false))
            }
            waitForContentRows(channelRow(3), channelRow(1))
            waitForCard(channelRow(1), 101)
            repeat(2) { press(KeyEvent.KEYCODE_DPAD_LEFT) }
            waitForCard(channelRow(3), 301)
            waitForContentRows(channelRow(3))
            repeat(2) { press(KeyEvent.KEYCODE_DPAD_LEFT) }

            waitUntil(withId(HomeR.id.home_favorites), hasDescendant(allOf(hasFocus(), isCompletelyDisplayed())))
            waitForContentRows()
            scenario.onActivity {
                assertEquals(initial.copy(
                    watchNextEnabled = false,
                    channelOverrides = mapOf(first to false, second to false, third to false),
                ), settings.read())
                assertTrue(launcher.opened.isEmpty())
            }
        }
    }

    @Test
    fun backOkAndStopWhileReordering_exitOnTheFirstCard_withoutOpeningContent() {
        launchWithContent(catalog = channelControlsCatalog()).use { scenario ->
            downIntoContent(scenario)
            press(KeyEvent.KEYCODE_DPAD_DOWN)
            waitForCard(channelRow(1), 101)
            for (exit in listOf(KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_DPAD_CENTER)) {
                press(KeyEvent.KEYCODE_DPAD_LEFT)
                waitForCard(channelRow(1), 101)
                press(exit)
                waitForCard(channelRow(1), 101)
                scenario.onActivity { assertTrue(launcher.opened.isEmpty()) }
                assertEquals(Lifecycle.State.RESUMED, scenario.state)
                press(KeyEvent.KEYCODE_DPAD_DOWN)
                waitForCard(channelRow(2), 201)
                press(KeyEvent.KEYCODE_DPAD_UP)
                waitForCard(channelRow(1), 101)
            }
            press(KeyEvent.KEYCODE_DPAD_LEFT)
            waitForCard(channelRow(1), 101)
            scenario.moveToState(Lifecycle.State.CREATED)
            scenario.moveToState(Lifecycle.State.RESUMED)
            waitForCard(channelRow(1), 101)
            press(KeyEvent.KEYCODE_DPAD_DOWN)
            waitForCard(channelRow(2), 201)
            waitForContentRows("watch_next", channelRow(1), channelRow(2), channelRow(3))
            scenario.onActivity {
                assertEquals(ContentPreferences(watchNextEnabled = true, channelsEnabled = true), settings.read())
                assertEquals(0, settings.saves)
                assertTrue(launcher.opened.isEmpty())
            }
        }
    }

    @Test
    fun longPressOkOnACard_releaseDoesNotLaunch_andBackCancelsRemoval() {
        launchWithContent().use { scenario ->
            downIntoContent(scenario)
            press(KeyEvent.KEYCODE_DPAD_RIGHT)
            waitForCard("watch_next", 2)

            longPressOk()
            waitForRemoveInMenu()
            scenario.onActivity {
                assertTrue("Releasing a held OK must not open the program", launcher.opened.isEmpty())
                assertTrue(settings.read().dismissedPrograms.isEmpty())
                assertEquals(0, settings.saves)
            }
            pressInMenu(KeyEvent.KEYCODE_BACK)

            waitForCard("watch_next", 2)
            scenario.onActivity {
                assertTrue(launcher.opened.isEmpty())
                assertTrue(settings.read().dismissedPrograms.isEmpty())
                assertEquals(0, settings.saves)
            }
        }
    }

    @Test
    fun removeAfterCancellingACardsMenu_focusesTheNextCard_andSurvivesARefreshAndReturn() {
        val catalog = cardDetailsCatalog()
        val removed = catalog.watchNext.first()
        val republished = removed.copy(id = 10_001, intentUri = "intent://program/republished")
        val updated = program(2).copy(title = "Refreshed program 2")
        launchWithContent(catalog = catalog).use { scenario ->
            downIntoContent(scenario)
            longPressOk()
            waitForRemoveInMenu()
            pressInMenu(KeyEvent.KEYCODE_BACK)
            waitForCard("watch_next", 1)

            longPressOk()
            waitForRemoveInMenu()
            scenario.onActivity { assertTrue(launcher.opened.isEmpty()) }
            pressInMenu(KeyEvent.KEYCODE_DPAD_CENTER)

            waitForCard("watch_next", 2)
            onView(card("watch_next", 1)).check(doesNotExist())
            scenario.onActivity {
                assertEquals(setOf(removed.dismissal()), settings.read().dismissedPrograms)
                assertEquals(1, settings.saves)
                assertTrue(launcher.opened.isEmpty())
                // Keep the dismissed content ID but change both its provider row ID and action.
                content.catalog = catalog.copy(watchNext = listOf(republished, updated, program(3)))
                content.refresh()
            }
            // A visible metadata change proves the refreshed catalog was actually rendered.
            waitUntil(card("watch_next", 2), hasDescendant(withText(updated.title)))
            waitForCard("watch_next", 2)
            onView(card("watch_next", republished.id)).check(doesNotExist())

            scenario.moveToState(Lifecycle.State.CREATED)
            scenario.moveToState(Lifecycle.State.RESUMED)

            waitForCard("watch_next", 2)
            waitUntil(card("watch_next", 2), hasDescendant(withText(updated.title)))
            onView(card("watch_next", 1)).check(doesNotExist())
            onView(card("watch_next", republished.id)).check(doesNotExist())
            scenario.onActivity {
                assertEquals(setOf(removed.dismissal()), settings.read().dismissedPrograms)
                assertEquals(1, settings.saves)
                assertTrue(launcher.opened.isEmpty())
            }
        }
    }

    @Test
    fun contentPosters_matchTheFavoriteTilesImageSizeAndSpacing_evenAfterAnAppearanceChange() {
        launchWithContent(catalog = cardDetailsCatalog()).use { scenario ->
            downIntoContent(scenario)
            for ((width, gap) in listOf(154 to 24, 120 to 20)) {
                scenario.onActivity {
                    val appearance = application.graph.appearanceSettings as FakeAppearanceSettings
                    val current = appearance.read()
                    appearance.write(current.copy(tileGeometry = current.tileGeometry.copy(tileWidthDp = width, gapDp = gap)))
                }
                waitForCard("watch_next", 1)
                waitUntil(card("watch_next", 1), object : TypeSafeMatcher<View>() {
                    override fun describeTo(description: Description) { description.appendText("card spacing reflects the new appearance") }
                    override fun matchesSafely(view: View): Boolean {
                        val strip = view.parent as ViewGroup
                        val next = strip.getChildAt(1)
                        val geometry = application.graph.appearanceSettings.read().tileGeometry
                        val expectedGap = TileLayouts(geometry, view.resources.displayMetrics.density).gap
                        return !strip.isLayoutRequested && next.left + next.paddingLeft - (view.right - view.paddingRight) == expectedGap
                    }
                })
                scenario.onActivity { activity ->
                    val favorites = activity.findViewById<ViewGroup>(HomeR.id.home_favorites)
                    val tile = favorites.getChildAt(0)
                    val geometry = application.graph.appearanceSettings.read().tileGeometry
                    val expectedGap = TileLayouts(geometry, activity.resources.displayMetrics.density).gap
                    val rows = activity.findViewById<ViewGroup>(HomeR.id.home_content_rows)
                    for (rowIndex in 0 until rows.childCount) {
                        val row = rows.getChildAt(rowIndex) as ViewGroup
                        val strip = row.findViewById<View>(HomeR.id.home_content_card).parent as ViewGroup
                        for (index in 0 until strip.childCount) {
                            val card = strip.getChildAt(index)
                            val image = card.findViewById<View>(HomeR.id.home_content_artwork)
                            if (card.tag == "$source:101") {
                                assertTrue("Portrait height matches the favorite tile within pixel rounding", image.height in (tile.height - 1)..tile.height)
                                assertTrue(image.width < image.height)
                            } else {
                                assertEquals(tile.width, image.width)
                                assertEquals(tile.height, image.height)
                            }
                            if (index > 0) {
                                val previous = strip.getChildAt(index - 1)
                                assertEquals(expectedGap, card.left + card.paddingLeft - (previous.right - previous.paddingRight))
                            }
                        }
                    }
                }
            }
        }
    }

    private fun saveScreen(imageName: String) {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        // Focus may be unchanged by the key: let its invalidated control reach the display too.
        automation.waitForIdle(100, TIMEOUT_MS)
        val screen = checkNotNull(automation.takeScreenshot())
        try {
            PlatformTestStorageRegistry.getInstance().openOutputFile("$imageName.png").use {
                assertTrue(screen.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        } finally { screen.recycle() }
    }

    private fun assertTitleScrolls(scenario: ActivityScenario<HomeActivity>, rowId: String, id: Long, imageName: String) {
        var first: Bitmap? = null
        scenario.onActivity { activity ->
            val row = activity.findViewById<ViewGroup>(HomeR.id.home_content_rows).findViewWithTag<ViewGroup>(rowId)
            val card = row.findViewWithTag<View>("$source:$id")
            val title = card.findViewById<TextView>(HomeR.id.home_content_title)
            assertTrue(card.hasFocus() && card.hasWindowFocus())
            assertTrue(title.isSelected)
            assertFalse(title.isFocusable)
            assertEquals(TextUtils.TruncateAt.MARQUEE, title.ellipsize)
            assertEquals(-1, title.marqueeRepeatLimit)
            assertTrue("The fixture must overflow its title", title.paint.measureText(title.text.toString()) > title.width)
            first = Bitmap.createBitmap(title.width, title.height, Bitmap.Config.ARGB_8888).also { title.draw(Canvas(it)) }
        }
        val before = checkNotNull(first)
        val after = Bitmap.createBitmap(before.width, before.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(after)
        try {
            val title = allOf(withId(HomeR.id.home_content_title), isDescendantOfA(card(rowId, id)))
            waitUntil(title, object : TypeSafeMatcher<View>() {
                override fun describeTo(description: Description) { description.appendText("title has scrolled") }
                override fun matchesSafely(view: View): Boolean {
                    after.eraseColor(Color.TRANSPARENT)
                    view.draw(canvas)
                    return !before.sameAs(after)
                }
            })
            // Keep a real rendered frame for visual inspection, in the usual test-output folder.
            saveScreen(imageName)
        } finally {
            before.recycle()
            after.recycle()
        }
    }

    private fun assertTitleEllipsized(title: TextView) {
        assertFalse("An inactive title must not be selected for marquee", title.isSelected)
        assertEquals(TextUtils.TruncateAt.END, title.ellipsize)
        val layout = checkNotNull(title.layout)
        assertEquals(1, layout.lineCount)
        assertTrue("An overflowing inactive title must show an ellipsis", layout.getEllipsisCount(0) > 0)
    }

    @Test
    fun longContentTitles_scrollWithFocus_andStopUnderTheCardsMenu() {
        val original = cardDetailsCatalog()
        val catalog = original.copy(
            watchNext = original.watchNext.map { it.copy(title = "A long Watch Next title whose final words must remain readable. ".repeat(3)) },
            channels = original.channels.map { channel -> channel.copy(programs = channel.programs.map {
                it.copy(title = "A long channel title whose final words must remain readable. ".repeat(3))
            }) },
        )
        launchWithContent(catalog = catalog).use { scenario ->
            downIntoContent(scenario)
            assertTitleScrolls(scenario, "watch_next", 1, "watch-next-title-focused")
            scenario.onActivity { activity ->
                val row = activity.findViewById<ViewGroup>(HomeR.id.home_content_rows).findViewWithTag<ViewGroup>("watch_next")
                assertTitleEllipsized(row.findViewWithTag<View>("$source:2").findViewById(HomeR.id.home_content_title))
            }
            press(KeyEvent.KEYCODE_DPAD_RIGHT)
            waitForCard("watch_next", 2)
            scenario.onActivity { activity ->
                val row = activity.findViewById<ViewGroup>(HomeR.id.home_content_rows).findViewWithTag<ViewGroup>("watch_next")
                assertTitleEllipsized(row.findViewWithTag<View>("$source:1").findViewById(HomeR.id.home_content_title))
            }
            press(KeyEvent.KEYCODE_DPAD_DOWN)
            waitForCard(channelRow, 102)
            scenario.onActivity { activity ->
                val rows = activity.findViewById<ViewGroup>(HomeR.id.home_content_rows)
                val watchNext = rows.findViewWithTag<ViewGroup>("watch_next")
                assertTitleEllipsized(watchNext.findViewWithTag<View>("$source:2").findViewById(HomeR.id.home_content_title))
                val channel = rows.findViewWithTag<ViewGroup>(channelRow)
                assertTitleEllipsized(channel.findViewWithTag<View>("$source:101").findViewById(HomeR.id.home_content_title))
            }
            assertTitleScrolls(scenario, channelRow, 102, "channel-title-focused")
            press(KeyEvent.KEYCODE_DPAD_LEFT)
            waitForCard(channelRow, 101)
            scenario.onActivity { activity ->
                val row = activity.findViewById<ViewGroup>(HomeR.id.home_content_rows).findViewWithTag<ViewGroup>(channelRow)
                assertTitleEllipsized(row.findViewWithTag<View>("$source:102").findViewById(HomeR.id.home_content_title))
            }
            press(KeyEvent.KEYCODE_DPAD_RIGHT)
            waitForCard(channelRow, 102)
            longPressOk()
            waitForRemoveInMenu()
            scenario.onActivity { activity ->
                val row = activity.findViewById<ViewGroup>(HomeR.id.home_content_rows).findViewWithTag<ViewGroup>(channelRow)
                val card = row.findViewWithTag<View>("$source:102")
                assertTrue(card.hasFocus())
                assertFalse("A card under its menu must lose window focus", card.hasWindowFocus())
                assertTitleEllipsized(card.findViewById(HomeR.id.home_content_title))
                assertTrue(launcher.opened.isEmpty())
            }
            pressInMenu(KeyEvent.KEYCODE_BACK)
            waitForCard(channelRow, 102)
            assertTitleScrolls(scenario, channelRow, 102, "channel-title-after-menu")
        }
    }

    @Test
    fun channelDescription_followsRight_clearsForAnUndescribedCardAndOnUp_withoutMovingTheRow() {
        val catalog = cardDetailsCatalog()
        val programs = catalog.channels.single().programs
        val description = allOf(withId(HomeR.id.home_content_item_description), isDescendantOfA(row(channelRow)))
        launchWithContent(catalog = catalog).use { scenario ->
            downIntoContent(scenario)
            waitUntil(card("watch_next", 1), hasDescendant(allOf(withText("App01"), isCompletelyDisplayed())))
            waitUntil(description, allOf(withText(""), withEffectiveVisibility(Visibility.INVISIBLE)))
            press(KeyEvent.KEYCODE_DPAD_DOWN)
            waitForCard(channelRow, 101)
            waitUntil(description, allOf(withText(checkNotNull(programs[0].description)), withEffectiveVisibility(Visibility.VISIBLE)))
            waitUntil(allOf(withId(HomeR.id.home_content_heading), isDescendantOfA(row(channelRow))), withText("App01 · Films"))
            waitUntil(card(channelRow, 101), not(hasDescendant(withText("App01"))))
            var rowHeight = 0
            var descriptionHeight = 0
            scenario.onActivity { activity ->
                val channel = activity.findViewById<ViewGroup>(HomeR.id.home_content_rows).findViewWithTag<ViewGroup>(channelRow)
                val text = channel.findViewById<TextView>(HomeR.id.home_content_item_description)
                rowHeight = channel.height
                descriptionHeight = text.height
                assertTrue(descriptionHeight > 0)
                assertEquals(2, text.minLines)
                assertEquals(2, text.maxLines)
                assertEquals(1, (0 until channel.childCount).count { channel.getChildAt(it).id == text.id })
                assertNull(channel.findViewWithTag<View>("$source:101").findViewById<View>(HomeR.id.home_content_item_description))
            }

            press(KeyEvent.KEYCODE_DPAD_RIGHT)
            waitForCard(channelRow, 102)
            waitUntil(description, allOf(withText(checkNotNull(programs[1].description)), withEffectiveVisibility(Visibility.VISIBLE)))
            scenario.onActivity { activity ->
                val channel = activity.findViewById<ViewGroup>(HomeR.id.home_content_rows).findViewWithTag<ViewGroup>(channelRow)
                assertEquals(rowHeight, channel.height)
                assertEquals(descriptionHeight, channel.findViewById<View>(HomeR.id.home_content_item_description).height)
            }
            press(KeyEvent.KEYCODE_DPAD_RIGHT)
            waitForCard(channelRow, 103)
            waitUntil(description, allOf(withText(""), withEffectiveVisibility(Visibility.INVISIBLE)))
            press(KeyEvent.KEYCODE_DPAD_LEFT)
            waitForCard(channelRow, 102)
            waitUntil(description, allOf(withText(checkNotNull(programs[1].description)), withEffectiveVisibility(Visibility.VISIBLE)))
            press(KeyEvent.KEYCODE_DPAD_UP)
            waitForCard("watch_next", 2)
            waitUntil(description, allOf(withText(""), withEffectiveVisibility(Visibility.INVISIBLE)))
            scenario.onActivity { activity ->
                val channel = activity.findViewById<ViewGroup>(HomeR.id.home_content_rows).findViewWithTag<ViewGroup>(channelRow)
                assertEquals(rowHeight, channel.height)
                assertEquals(descriptionHeight, channel.findViewById<View>(HomeR.id.home_content_item_description).height)
                assertTrue(launcher.opened.isEmpty())
            }
        }
    }

    @Test
    fun readyFeaturedHeader_isFocusableWithoutTakingFocus_andContentReturnsToTheDepartedTile() {
        launchWithContent(featured = true).use { scenario ->
            waitUntil(withId(HomeR.id.home_featured), isCompletelyDisplayed())
            scenario.onActivity { activity ->
                val header = activity.findViewById<View>(HomeR.id.home_featured)
                val favorites = activity.findViewById<View>(HomeR.id.home_favorites)
                val body = activity.findViewById<View>(HomeR.id.home_body)
                assertEquals(body.height, header.height)
                assertTrue(header.hasFocusable())
                assertFalse(header.hasFocus())
                assertTrue(favorites.top > 0)
                assertEquals(body.height, favorites.bottom)
            }
            val departedTile = downIntoContent(scenario)
            press(KeyEvent.KEYCODE_DPAD_RIGHT)
            waitForCard("watch_next", 2)
            press(KeyEvent.KEYCODE_DPAD_UP)
            waitUntil(favorite(departedTile), allOf(hasFocus(), isCompletelyDisplayed()))
            waitUntil(withId(HomeR.id.home_featured), isCompletelyDisplayed())
            scenario.onActivity { activity ->
                assertEquals(0, activity.findViewById<View>(HomeR.id.home_body).scrollY)
                assertTrue(launcher.opened.isEmpty())
            }
        }
    }

    /** Enter from a non-default first-line favorite so Down must remember the departed tile. */
    private fun upIntoFeatured(): String {
        waitUntil(withId(HomeR.id.home_featured), isCompletelyDisplayed())
        waitUntil(favorite("App01"), hasFocus())
        waitForFocus(HomeActivity::class.java)
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        waitUntil(favorite("App02"), hasFocus())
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
            waitUntil(favorite(departed), allOf(hasFocus(), isCompletelyDisplayed()))
            press(KeyEvent.KEYCODE_DPAD_UP)
            waitUntil(withId(HomeR.id.home_featured), hasFocus())
            press(KeyEvent.KEYCODE_DPAD_UP)
            waitUntil(withId(HomeR.id.home_settings), hasFocus())
            scenario.onActivity { assertEquals(listOf(first, next), launcher.opened) }
            assertEquals(Lifecycle.State.RESUMED, scenario.state)
        }
    }

    @Test
    fun featuredKeys_visitEachAppsFirstItem_beforeTheirSecondItems() {
        val programsByApp = (1..3).map { appIndex ->
            featuredPrograms().mapIndexed { itemIndex, entry ->
                entry.copy(
                    id = appIndex * 1_000L + itemIndex + 1,
                    packageName = app("app%02d".format(appIndex)).launchable.packageName,
                    title = "Item ${itemIndex + 1} from app $appIndex",
                    intentUri = "intent://app$appIndex/item${itemIndex + 1}",
                )
            }
        }
        val order = (0..1).flatMap { itemIndex -> (0..2).map { appIndex ->
            "App%02d, %s".format(appIndex + 1, programsByApp[appIndex][itemIndex].title)
        } }
        launchWithContent(featured = true, catalog = ContentCatalog(watchNext = programsByApp.flatten())).use { scenario ->
            upIntoFeatured()
            var shown = -1
            scenario.onActivity { activity ->
                shown = order.indexOf(activity.findViewById<View>(HomeR.id.home_featured).contentDescription.toString())
                assertTrue("The focused slide must be one of the six fixtures", shown >= 0)
            }
            repeat(order.size) {
                shown = (shown + 1) % order.size
                press(KeyEvent.KEYCODE_DPAD_RIGHT)
                waitUntil(withId(HomeR.id.home_featured),
                    allOf(hasFocus(), isCompletelyDisplayed(), withContentDescription(order[shown])))
            }
            scenario.onActivity { assertTrue(launcher.opened.isEmpty()) }
        }
    }

    @Test
    fun appRefreshWhileFeaturedIsFocused_keepsFocus_andDownReturnsToTheDepartedApp() {
        launchWithContent(featured = true).use { scenario ->
            val departed = upIntoFeatured()
            scenario.onActivity { installed.apps = installed.apps + app("app00") }
            // The new app belongs to the offscreen grid, not either saved favorites line.
            onView(favorite("App00")).check(doesNotExist())
            waitUntil(withId(HomeR.id.home_featured), hasFocus())
            scenario.onActivity { activity ->
                assertEquals(APP_COUNT + 1, activity.findViewById<ViewGroup>(HomeR.id.home_apps).childCount)
                assertEquals(APP_COUNT, activity.findViewById<ViewGroup>(HomeR.id.home_favorites).childCount)
            }
            press(KeyEvent.KEYCODE_DPAD_DOWN)
            waitUntil(favorite(departed), allOf(hasFocus(), isCompletelyDisplayed()))
            scenario.onActivity { assertTrue(launcher.opened.isEmpty()) }
        }
    }

    @Test
    fun filteringFocusedFeatured_returnsToTheDepartedFavorite_andReleasesTheCaptionSpace() {
        launchWithContent(featured = true).use { scenario ->
            val departed = upIntoFeatured()
            scenario.onActivity {
                settings.save(settings.read().copy(watchNextTypes = WatchNextType.entries.toSet() - WatchNextType.NEW))
            }
            waitUntil(withId(HomeR.id.home_featured), withEffectiveVisibility(Visibility.GONE))
            waitUntil(favorite(departed), allOf(hasFocus(), isCompletelyDisplayed()))
            scenario.onActivity { activity ->
                val body = activity.findViewById<View>(HomeR.id.home_body)
                val favorites = activity.findViewById<View>(HomeR.id.home_favorites)
                assertEquals(0, favorites.top)
                assertEquals(body.height, favorites.height)
                assertEquals(0, body.scrollY)
                assertTrue(launcher.opened.isEmpty())
            }
        }
    }

    @Test
    fun filteringFocusedFeatured_afterTheDepartedAppWasRemoved_returnsToARemainingFavorite() {
        launchWithContent(featured = true).use { scenario ->
            upIntoFeatured()
            scenario.onActivity { installed.apps = installed.apps.filterNot { it.launchable == app("app02").launchable } }
            onView(favorite("App02")).check(doesNotExist())
            waitUntil(withId(HomeR.id.home_featured), hasFocus())
            scenario.onActivity {
                settings.save(settings.read().copy(disabledWatchNextSources = setOf(source)))
            }
            waitUntil(withId(HomeR.id.home_featured), withEffectiveVisibility(Visibility.GONE))
            waitUntil(withId(HomeR.id.home_favorites), hasDescendant(hasFocus()))
            scenario.onActivity { activity ->
                val favorites = activity.findViewById<ViewGroup>(HomeR.id.home_favorites)
                assertNotEquals("App02", checkNotNull(favorites.findFocus()).contentDescription.toString())
                assertEquals(0, activity.findViewById<View>(HomeR.id.home_body).scrollY)
                assertTrue(launcher.opened.isEmpty())
            }
        }
    }

    private fun channelRow(id: Long): String = "channel:$source:$id"

    private val channelRow: String get() = channelRow(1)

    private companion object {
        const val APP_COUNT = 12
        const val TIMEOUT_MS = 10_000L
    }
}
