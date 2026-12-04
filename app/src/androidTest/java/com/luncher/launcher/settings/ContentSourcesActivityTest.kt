package com.luncher.launcher.settings

import android.os.Build
import android.view.KeyEvent
import android.view.View
import android.widget.ListView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.Espresso.pressBack
import androidx.test.espresso.action.ViewActions.pressKey
import androidx.test.espresso.matcher.ViewMatchers.hasDescendant
import androidx.test.espresso.matcher.ViewMatchers.hasFocus
import androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.isRoot
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.luncher.domain.appearance.FakeAppearanceSettings
import com.luncher.domain.apps.FakeInstalledApps
import com.luncher.domain.apps.FakeInstalledApps.Companion.app
import com.luncher.domain.content.ContentAccess
import com.luncher.domain.content.ChannelId
import com.luncher.domain.content.ContentCatalog
import com.luncher.domain.content.ContentChannel
import com.luncher.domain.content.ContentProgram
import com.luncher.domain.content.ContentPreferences
import com.luncher.domain.content.FakeContentSettings
import com.luncher.domain.content.FakeTvContent
import com.luncher.domain.content.WatchNextType
import com.luncher.launcher.AppGraph
import com.luncher.launcher.LuncherApplication
import com.luncher.launcher.testing.RetryWhenCovered
import com.luncher.launcher.testing.matchesNow
import com.luncher.launcher.testing.waitForFocus
import com.luncher.launcher.testing.waitForHomeScreen
import com.luncher.launcher.testing.waitUntilDestroyed
import com.luncher.launcher.testing.waitUntilMatches
import com.luncher.launcher.ui.ListEntry
import com.luncher.launcher.settings.R as SettingsR
import org.hamcrest.Description
import org.hamcrest.Matcher
import org.hamcrest.Matchers.allOf
import org.hamcrest.TypeSafeMatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** TV content settings on a real device, changed through the remote, not adapter clicks. */
@RunWith(AndroidJUnit4::class)
class ContentSourcesActivityTest {

    @get:Rule
    val retryWhenCovered = RetryWhenCovered()

    private val application = ApplicationProvider.getApplicationContext<LuncherApplication>()
    private val movies = app("movies").launchable.packageName
    private val news = app("news").launchable.packageName

    /** New at each launch: a covered test runs again on this same test instance. */
    private lateinit var settings: FakeContentSettings
    private lateinit var content: FakeTvContent

    @Before
    fun startFromTheHomeScreen() {
        waitForHomeScreen()
    }

    @After
    fun restoreRealPorts() {
        application.graph = AppGraph(application)
    }

    private fun launchThePanel(preferences: ContentPreferences = ContentPreferences()): ActivityScenario<SettingsActivity> {
        settings = FakeContentSettings(preferences)
        content = FakeTvContent(ContentCatalog(
            watchNext = listOf(ContentProgram(1, movies, "Film", "movies://film"), ContentProgram(2, news, "News", "news://news")),
            channels = listOf(ContentChannel(1, movies, "Picks", emptyList()), ContentChannel(2, movies, "Classics", emptyList()),
                ContentChannel(1, news, "Headlines", emptyList())),
        ), availability = ContentAccess.AVAILABLE)
        application.graph = object : AppGraph(application) {
            // Deliberately not label order: navigation must follow the screen's sorted sources.
            override val installedApps = FakeInstalledApps(app("news"), app("movies"), app("not_a_publisher"))
            override val appearanceSettings = FakeAppearanceSettings()
            override val contentSettings = settings
            override val tvContent = content
        }
        return ActivityScenario.launch(SettingsActivity::class.java)
    }

    private fun press(keyCode: Int) {
        onView(isRoot()).perform(pressKey(keyCode))
    }

    private fun waitUntil(view: Matcher<View>, condition: Matcher<View>) = waitUntilMatches(view, condition, TIMEOUT_MS)

    private fun panelEntry(title: Int): Matcher<View> = allOf(
        isAssignableFrom(ListEntry::class.java),
        hasDescendant(allOf(withId(SettingsR.id.settings_entry_title), withText(title))),
    )

    private fun openContentFromTheSettingsPanel() {
        waitUntil(panelEntry(SettingsR.string.settings_hide_apps), hasFocus())
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        waitUntil(panelEntry(SettingsR.string.settings_appearance), hasFocus())
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        openContent()
    }

    /** Also used to reopen it, when Back has returned to the panel's still-focused TV content entry. */
    private fun openContent() {
        waitUntil(panelEntry(SettingsR.string.settings_content), hasFocus())
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        waitForSelected(hasDescendant(allOf(withId(SettingsR.id.settings_content_label),
            withText(if (Build.VERSION.SDK_INT >= 26) SettingsR.string.settings_content_channels
                else SettingsR.string.settings_content_listings))))
        waitForFocus(ContentSourcesActivity::class.java)
    }

    private fun backToTheSettingsPanel() {
        pressBack()
        // Its closing window must be gone before Espresso picks the window underneath it.
        waitUntilDestroyed(ContentSourcesActivity::class.java)
        waitUntil(panelEntry(SettingsR.string.settings_content), hasFocus())
        waitForFocus(SettingsActivity::class.java)
    }

    private fun row(label: Matcher<View>, detail: Int, value: Int): Matcher<View> = allOf(
        hasDescendant(allOf(withId(SettingsR.id.settings_content_label), label)),
        hasDescendant(allOf(withId(SettingsR.id.settings_content_detail), withText(detail))),
        hasDescendant(allOf(withId(SettingsR.id.settings_content_value), withText(value))),
    )

    private fun master(label: Int, value: Int) = row(withText(label), SettingsR.string.settings_content_show, value)
    private fun source(label: String, stream: Int, value: Int) = row(withText(label), stream, value)
    private fun channel(label: String, publisher: String, value: Int): Matcher<View> = allOf(
        hasDescendant(allOf(withId(SettingsR.id.settings_content_label), withText(label))),
        hasDescendant(allOf(withId(SettingsR.id.settings_content_detail), withText(publisher))),
        hasDescendant(allOf(withId(SettingsR.id.settings_content_value), withText(value))),
    )
    private fun folder(channels: Boolean): Matcher<View> = hasDescendant(allOf(
        withId(SettingsR.id.settings_content_label),
        withText(if (channels) SettingsR.string.settings_content_channel_rows else SettingsR.string.settings_content_watch_next_sources),
    ))
    private fun openSources(
        channels: Boolean = false,
        first: Matcher<View> = if (channels) channel("Picks", "Movies", SettingsR.string.settings_appearance_on)
            else source("Movies", SettingsR.string.settings_content_watch_next, SettingsR.string.settings_appearance_on),
    ) {
        // Channels now precedes Watch Next. Returning from Watch Next apps leaves its folder
        // selected below Channels, so reaching it must also work in the upward direction.
        if (channels && !matchesNow(withId(SettingsR.id.settings_content_rows), selected(
                master(SettingsR.string.settings_content_channels, SettingsR.string.settings_appearance_on)))) {
            upTo(folder(channels = true))
        } else downTo(folder(channels))
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        waitForSelected(first)
    }
    private fun closeSources(channels: Boolean = false) {
        pressBack()
        waitForSelected(folder(channels))
    }

    /** ListView owns the focus; its selected child, not a label anywhere in the list, receives OK. */
    private fun selected(row: Matcher<View>): Matcher<View> = object : TypeSafeMatcher<View>() {
        override fun describeTo(description: Description) {
            description.appendText("a focused list whose selected row matches ").appendDescriptionOf(row)
        }

        override fun matchesSafely(view: View): Boolean =
            view is ListView && view.hasFocus() && row.matches(view.selectedView)
    }

    private fun waitForSelected(row: Matcher<View>) =
        waitUntil(withId(SettingsR.id.settings_content_rows), allOf(isDisplayed(), selected(row)))

    /** Bounded key-only search; no setSelection, requestFocus or performItemClick. */
    private fun downTo(row: Matcher<View>) {
        repeat(3 + WatchNextType.entries.size + 4) {
            if (matchesNow(withId(SettingsR.id.settings_content_rows), selected(row))) return
            press(KeyEvent.KEYCODE_DPAD_DOWN)
        }
        waitForSelected(row)
    }

    private fun upTo(row: Matcher<View>) {
        repeat(3 + WatchNextType.entries.size + 4) {
            if (matchesNow(withId(SettingsR.id.settings_content_rows), selected(row))) return
            press(KeyEvent.KEYCODE_DPAD_UP)
        }
        waitForSelected(row)
    }

    private fun assertStored(expected: ContentPreferences) {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            assertEquals(expected, settings.read())
            // Opening a submenu may read listings, but it never requests access or retries it.
            assertEquals(0, content.refreshes)
        }
    }

    @Test
    fun okOnTheMasters_savesThemIndependently_andBackReopensTheSavedChoices() {
        val initial = ContentPreferences(
            disabledWatchNextSources = setOf(movies),
            disabledChannelSources = setOf(news),
            watchNextTypes = setOf(WatchNextType.CONTINUE),
            channelOverrides = mapOf(ChannelId(movies, 1) to false),
            channelOrder = listOf(ChannelId(news, 1), ChannelId(movies, 1)),
        )
        launchThePanel(initial).use {
            openContentFromTheSettingsPanel()
            assertStored(initial)
            downTo(master(SettingsR.string.settings_content_watch_next, SettingsR.string.settings_appearance_off))
            press(KeyEvent.KEYCODE_DPAD_CENTER)
            waitForSelected(master(SettingsR.string.settings_content_watch_next, SettingsR.string.settings_appearance_on))
            assertStored(initial.copy(watchNextEnabled = true))

            press(KeyEvent.KEYCODE_DPAD_UP)
            waitForSelected(master(SettingsR.string.settings_content_channels, SettingsR.string.settings_appearance_off))
            press(KeyEvent.KEYCODE_DPAD_CENTER)
            waitForSelected(master(SettingsR.string.settings_content_channels, SettingsR.string.settings_appearance_on))
            assertStored(initial.copy(watchNextEnabled = true, channelsEnabled = true))

            press(KeyEvent.KEYCODE_DPAD_DOWN)
            waitForSelected(folder(channels = true))
            press(KeyEvent.KEYCODE_DPAD_DOWN)
            waitForSelected(master(SettingsR.string.settings_content_watch_next, SettingsR.string.settings_appearance_on))
            press(KeyEvent.KEYCODE_DPAD_CENTER)
            waitForSelected(master(SettingsR.string.settings_content_watch_next, SettingsR.string.settings_appearance_off))
            assertStored(initial.copy(channelsEnabled = true))

            backToTheSettingsPanel()
            openContent()
            downTo(master(SettingsR.string.settings_content_watch_next, SettingsR.string.settings_appearance_off))
            press(KeyEvent.KEYCODE_DPAD_UP)
            waitForSelected(folder(channels = true))
            press(KeyEvent.KEYCODE_DPAD_UP)
            waitForSelected(master(SettingsR.string.settings_content_channels, SettingsR.string.settings_appearance_on))
            assertStored(initial.copy(channelsEnabled = true))
            press(KeyEvent.KEYCODE_DPAD_CENTER)
            waitForSelected(master(SettingsR.string.settings_content_channels, SettingsR.string.settings_appearance_off))
            assertStored(initial)
            backToTheSettingsPanel()
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 26)
    fun immediateDownAndOk_skipsDisabledChannels_andUpSkipsGrantedAccess() {
        val initial = ContentPreferences(
            watchNextTypes = setOf(WatchNextType.NEXT),
            disabledWatchNextSources = setOf(movies),
            channelOverrides = mapOf(ChannelId(movies, 1) to false),
        )
        launchThePanel(initial).use {
            openContentFromTheSettingsPanel()
            waitForSelected(master(SettingsR.string.settings_content_channels, SettingsR.string.settings_appearance_off))
            onView(isRoot()).perform(pressKey(KeyEvent.KEYCODE_DPAD_DOWN), pressKey(KeyEvent.KEYCODE_DPAD_CENTER))
            waitForSelected(master(SettingsR.string.settings_content_watch_next, SettingsR.string.settings_appearance_on))
            assertStored(initial.copy(watchNextEnabled = true))

            press(KeyEvent.KEYCODE_DPAD_UP)
            waitForSelected(master(SettingsR.string.settings_content_channels, SettingsR.string.settings_appearance_off))
            press(KeyEvent.KEYCODE_DPAD_UP)
            waitForSelected(master(SettingsR.string.settings_content_channels, SettingsR.string.settings_appearance_off))
            assertStored(initial.copy(watchNextEnabled = true))

            press(KeyEvent.KEYCODE_DPAD_DOWN)
            waitForSelected(master(SettingsR.string.settings_content_watch_next, SettingsR.string.settings_appearance_on))
            press(KeyEvent.KEYCODE_DPAD_CENTER)
            waitForSelected(master(SettingsR.string.settings_content_watch_next, SettingsR.string.settings_appearance_off))
            // Every type and the apps folder are disabled, so Down and Right cannot open them.
            press(KeyEvent.KEYCODE_DPAD_DOWN)
            press(KeyEvent.KEYCODE_DPAD_RIGHT)
            press(KeyEvent.KEYCODE_DPAD_CENTER)
            waitForSelected(master(SettingsR.string.settings_content_watch_next, SettingsR.string.settings_appearance_on))
            assertStored(initial.copy(watchNextEnabled = true))
            press(KeyEvent.KEYCODE_DPAD_DOWN)
            waitForSelected(row(withText(SettingsR.string.settings_content_continue),
                SettingsR.string.settings_content_watch_next, SettingsR.string.settings_appearance_off))
            press(KeyEvent.KEYCODE_DPAD_DOWN)
            waitForSelected(row(withText(SettingsR.string.settings_content_next),
                SettingsR.string.settings_content_watch_next, SettingsR.string.settings_appearance_on))
            assertStored(initial.copy(watchNextEnabled = true))
            backToTheSettingsPanel()
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 26)
    fun sourceSubmenus_toggleOnlyTheChosenPublisherOrChannel_andKeepChoicesAfterReopening() {
        val initial = ContentPreferences(watchNextEnabled = true, channelsEnabled = true)
        launchThePanel(initial).use {
            openContentFromTheSettingsPanel()
            openSources()
            press(KeyEvent.KEYCODE_DPAD_CENTER)
            waitForSelected(source("Movies", SettingsR.string.settings_content_watch_next, SettingsR.string.settings_appearance_off))
            assertStored(initial.copy(disabledWatchNextSources = setOf(movies)))
            press(KeyEvent.KEYCODE_DPAD_DOWN)
            waitForSelected(source("News", SettingsR.string.settings_content_watch_next, SettingsR.string.settings_appearance_on))
            // No installed-only app follows the two actual Watch Next publishers.
            press(KeyEvent.KEYCODE_DPAD_DOWN)
            waitForSelected(source("News", SettingsR.string.settings_content_watch_next, SettingsR.string.settings_appearance_on))
            closeSources()
            openSources(channels = true)
            press(KeyEvent.KEYCODE_DPAD_CENTER)
            waitForSelected(channel("Picks", "Movies", SettingsR.string.settings_appearance_off))
            val saved = initial.copy(disabledWatchNextSources = setOf(movies), channelOverrides = mapOf(ChannelId(movies, 1) to false))
            assertStored(saved)
            press(KeyEvent.KEYCODE_DPAD_DOWN)
            waitForSelected(channel("Classics", "Movies", SettingsR.string.settings_appearance_on))
            press(KeyEvent.KEYCODE_DPAD_DOWN)
            waitForSelected(channel("Headlines", "News", SettingsR.string.settings_appearance_on))
            closeSources(channels = true)
            backToTheSettingsPanel()
            openContent()
            downTo(folder(channels = true))
            press(KeyEvent.KEYCODE_DPAD_CENTER)
            waitForSelected(channel("Picks", "Movies", SettingsR.string.settings_appearance_off))
            assertStored(saved)
            press(KeyEvent.KEYCODE_DPAD_CENTER)
            waitForSelected(channel("Picks", "Movies", SettingsR.string.settings_appearance_on))
            assertStored(saved.copy(channelOverrides = mapOf(ChannelId(movies, 1) to true)))
            closeSources(channels = true)
            openSources(first = source("Movies", SettingsR.string.settings_content_watch_next, SettingsR.string.settings_appearance_off))
            assertStored(saved.copy(channelOverrides = mapOf(ChannelId(movies, 1) to true)))
            closeSources()
            backToTheSettingsPanel()
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 26)
    fun rightThenUpOrDown_reordersTheHeldChannel_andLeftOrBackStopsMovingWithoutClosingTheSubmenu() {
        val initial = ContentPreferences(channelsEnabled = true)
        launchThePanel(initial).use {
            openContentFromTheSettingsPanel()
            openSources(channels = true)
            press(KeyEvent.KEYCODE_DPAD_RIGHT)
            waitForSelected(channel("Picks", "Movies", SettingsR.string.settings_content_move))
            press(KeyEvent.KEYCODE_DPAD_DOWN)
            waitForSelected(channel("Picks", "Movies", SettingsR.string.settings_content_move))
            press(KeyEvent.KEYCODE_DPAD_DOWN)
            waitForSelected(channel("Picks", "Movies", SettingsR.string.settings_content_move))
            assertStored(initial.copy(channelOrder = listOf(ChannelId(movies, 2), ChannelId(news, 1), ChannelId(movies, 1))))
            press(KeyEvent.KEYCODE_DPAD_UP)
            waitForSelected(channel("Picks", "Movies", SettingsR.string.settings_content_move))
            pressBack()
            waitForSelected(channel("Picks", "Movies", SettingsR.string.settings_appearance_on))
            press(KeyEvent.KEYCODE_DPAD_DOWN)
            waitForSelected(channel("Headlines", "News", SettingsR.string.settings_appearance_on))
            press(KeyEvent.KEYCODE_DPAD_RIGHT)
            waitForSelected(channel("Headlines", "News", SettingsR.string.settings_content_move))
            press(KeyEvent.KEYCODE_DPAD_LEFT)
            waitForSelected(channel("Headlines", "News", SettingsR.string.settings_appearance_on))
            val saved = initial.copy(channelOrder = listOf(ChannelId(movies, 2), ChannelId(movies, 1), ChannelId(news, 1)))
            assertStored(saved)
            closeSources(channels = true)
            backToTheSettingsPanel()
            openContent()
            openSources(channels = true, first = channel("Classics", "Movies", SettingsR.string.settings_appearance_on))
            press(KeyEvent.KEYCODE_DPAD_DOWN)
            waitForSelected(channel("Picks", "Movies", SettingsR.string.settings_appearance_on))
            assertStored(saved)
            closeSources(channels = true)
            backToTheSettingsPanel()
        }
    }

    @Test
    fun okOnWatchNextTypes_savesEachChoiceIndependently_andKeepsItAfterReopening() {
        val types = listOf(
            WatchNextType.CONTINUE to SettingsR.string.settings_content_continue,
            WatchNextType.NEXT to SettingsR.string.settings_content_next,
            WatchNextType.NEW to SettingsR.string.settings_content_new,
            WatchNextType.WATCHLIST to SettingsR.string.settings_content_watchlist,
        )
        val initial = ContentPreferences(
            watchNextEnabled = true,
            channelsEnabled = true,
            disabledWatchNextSources = setOf(movies),
            disabledChannelSources = setOf(news),
        )
        launchThePanel(initial).use {
            openContentFromTheSettingsPanel()
            downTo(row(withText(types.first().second), SettingsR.string.settings_content_watch_next, SettingsR.string.settings_appearance_on))
            var expected = initial
            for ((index, entry) in types.withIndex()) {
                val (type, label) = entry
                if (index > 0) press(KeyEvent.KEYCODE_DPAD_DOWN)
                waitForSelected(row(withText(label), SettingsR.string.settings_content_watch_next, SettingsR.string.settings_appearance_on))
                press(KeyEvent.KEYCODE_DPAD_CENTER)
                waitForSelected(row(withText(label), SettingsR.string.settings_content_watch_next, SettingsR.string.settings_appearance_off))
                expected = expected.copy(watchNextTypes = expected.watchNextTypes - type)
                assertStored(expected)
            }

            backToTheSettingsPanel()
            openContent()
            downTo(row(withText(types.first().second), SettingsR.string.settings_content_watch_next, SettingsR.string.settings_appearance_off))
            for ((index, entry) in types.withIndex()) {
                if (index > 0) press(KeyEvent.KEYCODE_DPAD_DOWN)
                waitForSelected(row(withText(entry.second), SettingsR.string.settings_content_watch_next, SettingsR.string.settings_appearance_off))
            }
            assertStored(expected)
            press(KeyEvent.KEYCODE_DPAD_CENTER)
            waitForSelected(row(withText(SettingsR.string.settings_content_watchlist), SettingsR.string.settings_content_watch_next, SettingsR.string.settings_appearance_on))
            assertStored(initial.copy(watchNextTypes = setOf(WatchNextType.WATCHLIST)))
            backToTheSettingsPanel()
        }
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
    }
}
