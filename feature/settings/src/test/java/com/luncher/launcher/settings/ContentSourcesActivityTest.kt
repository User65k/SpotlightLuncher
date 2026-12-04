package com.luncher.launcher.settings

import android.content.pm.PackageManager
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ListView
import android.widget.TextView
import com.luncher.domain.appearance.Appearance
import com.luncher.domain.appearance.Side
import com.luncher.domain.appearance.ThemeAppearance
import com.luncher.domain.appearance.ThemeMode
import com.luncher.domain.appearance.TopBarAppearance
import com.luncher.domain.appearance.colorRoles
import com.luncher.domain.apps.FakeInstalledApps
import com.luncher.domain.apps.FakeInstalledApps.Companion.app
import com.luncher.domain.apps.InstalledApps
import com.luncher.domain.content.ContentAccess
import com.luncher.domain.content.ContentCatalog
import com.luncher.domain.content.ContentChannel
import com.luncher.domain.content.ContentProgram
import com.luncher.domain.content.ChannelId
import com.luncher.domain.content.channelEnabled
import com.luncher.domain.jobs.ManualJobs
import com.luncher.domain.content.ContentPreferences
import com.luncher.domain.content.ContentSettings
import com.luncher.domain.content.FakeContentSettings
import com.luncher.domain.content.FakeTvContent
import com.luncher.domain.content.TvContent
import com.luncher.domain.content.WatchNextType
import com.luncher.launcher.testing.TV_1080P
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import com.luncher.launcher.ui.R as UiR

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-rUS-$TV_1080P")
class ContentSourcesActivityTest {

    private val apps = FakeInstalledApps(app("news"), app("movies"))
    private val stored = FakeContentSettings()
    private val movieChannel = ChannelId("com.example.movies", 1)
    private val jobs = ManualJobs()
    private val provider = FakeTvContent(ContentCatalog(
        watchNext = listOf(ContentProgram(1, "com.example.movies", "Film", "movies://film"),
            ContentProgram(2, "com.example.news", "News", "news://news")),
        channels = listOf(ContentChannel(1, "com.example.movies", "Picks", emptyList()),
            ContentChannel(2, "com.example.movies", "Classics", emptyList()),
            ContentChannel(1, "com.example.news", "Headlines", emptyList())),
    ))
    private var access = ContentAccess.AVAILABLE
    private var accessReads = 0
    private var refreshes = 0
    private var refreshing = false
    private var accessAfterRefresh: ContentAccess? = null
    private var settingsReads = 0
    private var appReads = 0
    private var saves = 0
    private val contentListeners = mutableSetOf<() -> Unit>()
    private val settingsListeners = mutableSetOf<() -> Unit>()
    private val appListeners = mutableSetOf<() -> Unit>()

    // Track subscriptions and reads around the shared fakes without relying on their test-only API.
    private val tvContent = object : TvContent by provider {
        override fun access(): ContentAccess { accessReads++; return access }
        override fun refresh() {
            check(Looper.myLooper() == Looper.getMainLooper()) { "Refresh must run on the main thread" }
            check(!refreshing) { "A refresh listener must not refresh again" }
            refreshing = true
            try {
                refreshes++
                accessAfterRefresh?.let { access = it }
                accessAfterRefresh = null
                contentListeners.toList().forEach { it() }
            } finally {
                refreshing = false
            }
        }
        override fun read(stopped: () -> Boolean): ContentCatalog {
            check(jobs.running) { "Catalog reads must run in a job" }
            return provider.read(stopped)
        }
        override fun addListener(listener: () -> Unit) { contentListeners += listener; provider.addListener(listener) }
        override fun removeListener(listener: () -> Unit) { contentListeners -= listener; provider.removeListener(listener) }
    }
    private val contentSettings = object : ContentSettings by stored {
        override fun read(): ContentPreferences { settingsReads++; return stored.read() }
        override fun save(preferences: ContentPreferences) { saves++; stored.save(preferences) }
        override fun addListener(listener: () -> Unit) { settingsListeners += listener; stored.addListener(listener) }
        override fun removeListener(listener: () -> Unit) { settingsListeners -= listener; stored.removeListener(listener) }
    }
    private val installedApps = object : InstalledApps by apps {
        override fun tvApps() = apps.tvApps().also { appReads++ }
        override fun addListener(listener: () -> Unit) { appListeners += listener; apps.addListener(listener) }
        override fun removeListener(listener: () -> Unit) { appListeners -= listener; apps.removeListener(listener) }
    }

    @Before
    fun useFakes() {
        val application = RuntimeEnvironment.getApplication() as SettingsTestApplication
        application.graph = object : TestSettingsGraph() {
            override val jobs = this@ContentSourcesActivityTest.jobs
            override val tvContent = this@ContentSourcesActivityTest.tvContent
            override val contentSettings = this@ContentSourcesActivityTest.contentSettings
            override val installedApps = this@ContentSourcesActivityTest.installedApps
        }
    }

    private fun start() = Robolectric.buildActivity(ContentSourcesActivity::class.java).setup()
    private fun ContentSourcesActivity.list() = findViewById<ListView>(R.id.settings_content_rows)
    private fun ContentSourcesActivity.row(position: Int): View = list().adapter.getView(position, null, list())
    private fun View.label() = findViewById<TextView>(R.id.settings_content_label).text.toString()
    private fun View.detail() = findViewById<TextView>(R.id.settings_content_detail).text.toString()
    private fun View.value() = findViewById<TextView>(R.id.settings_content_value).text.toString()
    private fun ContentSourcesActivity.rows() = (0 until list().count).map { row(it) }
    private fun ContentSourcesActivity.click(label: String, detail: String? = null) {
        val position = rows().indexOfFirst { it.label() == label && (detail == null || it.detail() == detail) }
        assertTrue("No row $label / $detail", position >= 0)
        list().performItemClick(row(position), position, list().adapter.getItemId(position))
    }
    private fun ContentSourcesActivity.press(key: Int) {
        dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
        dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
        shadowOf(Looper.getMainLooper()).idle()
    }
    private fun finishLoad() { jobs.runAll(); shadowOf(Looper.getMainLooper()).idle() }
    private fun ContentSourcesActivity.openSources(channels: Boolean = false) {
        click(if (channels) "Channels" else "Watch Next apps")
        finishLoad()
    }
    private fun ContentSourcesActivity.root() = press(KeyEvent.KEYCODE_DPAD_LEFT)

    private fun ContentSourcesActivity.result(granted: Boolean) {
        val request = checkNotNull(shadowOf(this).lastRequestedPermission)
        onRequestPermissionsResult(request.requestCode, request.requestedPermissions,
            intArrayOf(if (granted) PackageManager.PERMISSION_GRANTED else PackageManager.PERMISSION_DENIED))
    }
    private fun message() = ShadowDialog.getLatestDialog().also { assertTrue(it.isShowing) }
    private fun messageText() = message().findViewById<TextView>(UiR.id.dialog_text).text.toString()

    @Test
    fun `both masters start off without saving, prompting or reading a catalog`() {
        val activity = start().get()

        assertEquals(ContentPreferences(), stored.read())
        assertEquals(listOf("Off", "Off"), activity.rows().drop(1).take(2).map { it.value() })
        assertEquals(listOf("Continue watching", "Next episode", "New content", "Watchlist"), activity.rows().drop(3).take(4).map { it.label() })
        assertTrue(activity.rows().drop(3).take(4).all { it.value() == "On" })
        assertEquals(listOf("Watch Next apps", "Channels"), activity.rows().drop(7).map { it.label() })
        assertEquals(0, provider.reads)
        assertEquals(0, jobs.pending)
        assertEquals(0, saves)
        assertEquals(0, refreshes)
        assertNull(shadowOf(activity).lastRequestedPermission)
        assertTrue(activity.findViewById<TextView>(R.id.settings_content_hint).text.contains("published by apps"))
    }

    @Test
    fun `status rows remain selectable so whole-row arrow navigation has no disabled gap`() {
        val activity = start().get()
        for (state in ContentAccess.entries) {
            access = state
            contentListeners.toList().forEach { it() }
            assertTrue(activity.list().adapter.areAllItemsEnabled())
            assertTrue((0 until activity.list().count).all { activity.list().adapter.isEnabled(it) })
        }
        assertNull(shadowOf(activity).lastRequestedPermission)
    }

    @Test
    fun `each master saves immediately without changing the other or asking for permission`() {
        access = ContentAccess.PERMISSION_REQUIRED
        val activity = start().get()
        activity.click("Watch Next", "Show on home screen")
        assertEquals(ContentPreferences(watchNextEnabled = true), stored.read())
        activity.click("App channels", "Show on home screen")
        assertEquals(ContentPreferences(watchNextEnabled = true, channelsEnabled = true), stored.read())
        activity.click("Watch Next", "Show on home screen")
        assertEquals(ContentPreferences(channelsEnabled = true), stored.read())
        assertEquals(3, saves)
        assertEquals(0, refreshes)
        assertNull(shadowOf(activity).lastRequestedPermission)
    }

    @Test
    fun `masters and types can be configured ahead of access without a refresh or permission prompt`() {
        val activity = start().get()
        for (state in ContentAccess.entries) {
            access = state
            contentListeners.toList().forEach { it() }
            stored.save(ContentPreferences())
            activity.click("Watch Next", "Show on home screen")
            activity.click("App channels", "Show on home screen")
            activity.click("Continue watching")

            assertEquals("preferences with $state", ContentPreferences(
                watchNextEnabled = true,
                channelsEnabled = true,
                watchNextTypes = WatchNextType.entries.toSet() - WatchNextType.CONTINUE,

            ), stored.read())
        }
        assertEquals(0, refreshes)
        assertNull(shadowOf(activity).lastRequestedPermission)
    }

    @Test
    fun `Down then OK immediately changes the newly selected master, not the status row`() {
        val activity = start().get()
        val list = activity.list()
        assertTrue(list.requestFocusFromTouch())
        list.setSelection(0)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(0, list.selectedItemPosition)

        fun press(key: Int) {
            activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
            activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
        }
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        press(KeyEvent.KEYCODE_DPAD_CENTER)

        assertEquals(1, list.selectedItemPosition)
        assertEquals(ContentPreferences(watchNextEnabled = true), stored.read())
        assertEquals(0, refreshes)
        assertNull(ShadowDialog.getLatestDialog())
    }

    @Test
    fun `all four Watch Next types can be disabled independently and survive recreation`() {
        val controller = start()
        val labels = listOf("Continue watching", "Next episode", "New content", "Watchlist")
        for (label in labels) controller.get().click(label)
        assertEquals(emptySet<WatchNextType>(), stored.read().watchNextTypes)
        assertFalse(stored.read().watchNextEnabled)
        controller.recreate()
        assertTrue(controller.get().rows().drop(3).take(4).all { it.value() == "Off" })
        for (label in labels) controller.get().click(label)
        assertEquals(WatchNextType.entries.toSet(), stored.read().watchNextTypes)
    }

    @Test
    fun `source submenus list actual publishers once by device label and not every installed app`() {
        val movies = app("movies")
        val secondActivity = movies.copy(launchable = movies.launchable.copy(activityName = "com.example.movies.Other"), label = "Z movies")
        val own = app("luncher").copy(launchable = app("luncher").launchable.copy(packageName = RuntimeEnvironment.getApplication().packageName))
        apps.apps = listOf(app("news"), secondActivity, movies, own, app("unused"))
        val activity = start().get()
        assertFalse(activity.rows().any { it.label() == "Movies" })
        activity.openSources()
        assertEquals(listOf("Movies", "News"), activity.rows().map { it.label() })
        assertTrue(activity.rows().all { it.detail() == "Watch Next" && it.value() == "On" })
        activity.root()
        activity.openSources(channels = true)
        assertEquals(listOf("Picks", "Classics", "Headlines"), activity.rows().map { it.label() })
        assertEquals(listOf("Movies", "Movies", "News"), activity.rows().map { it.detail() })
    }

    @Test
    fun `source filters are independent and master switches never reset them`() {
        val activity = start().get()
        activity.openSources()
        activity.click("Movies", "Watch Next")
        assertEquals(setOf("com.example.movies"), stored.read().disabledWatchNextSources)
        assertTrue(stored.read().disabledChannelSources.isEmpty())
        activity.root()
        activity.openSources(channels = true)
        activity.click("Picks")
        assertFalse(stored.read().channelEnabled(movieChannel))
        assertEquals("On", activity.rows()[1].value())
        activity.root()
        activity.click("Watch Next", "Show on home screen")
        activity.click("Watch Next", "Show on home screen")
        activity.click("App channels", "Show on home screen")
        activity.click("App channels", "Show on home screen")
        assertEquals(ContentPreferences(disabledWatchNextSources = setOf("com.example.movies"),
            channelOverrides = mapOf(movieChannel to false)), stored.read())
        activity.openSources()
        activity.click("Movies", "Watch Next")
        activity.root()
        activity.openSources(channels = true)
        activity.click("Picks")
        assertTrue(stored.read().channelEnabled(movieChannel))
    }

    @Test
    fun `publisher changes reload the catalog and returning sources keep their choices`() {
        val activity = start().get()
        activity.openSources()
        activity.click("Movies", "Watch Next")
        val original = provider.catalog
        provider.catalog = original.copy(watchNext = original.watchNext.drop(1))
        provider.changed()
        finishLoad()
        assertEquals(listOf("News"), activity.rows().map { it.label() })
        apps.apps = listOf(app("movies").copy(label = "Cinema"), app("news"))
        provider.catalog = original
        provider.changed()
        finishLoad()
        assertEquals(listOf("Cinema", "News"), activity.rows().map { it.label() })
        assertEquals("Off", activity.rows().first().value())
    }

    @Test
    fun `listeners and all reads stop while hidden and current values are read on return`() {
        val controller = start()
        assertEquals(listOf(1, 1, 1), listOf(contentListeners.size, settingsListeners.size, appListeners.size))
        controller.pause().stop()
        assertEquals(listOf(0, 0, 0), listOf(contentListeners.size, settingsListeners.size, appListeners.size))
        val reads = listOf(accessReads, settingsReads, appReads)
        assertEquals(0, refreshes)
        stored.save(ContentPreferences(channelsEnabled = true))
        apps.apps = listOf(app("music"))
        access = ContentAccess.UNAVAILABLE
        contentListeners.toList().forEach { it() }
        assertEquals(reads, listOf(accessReads, settingsReads, appReads))
        controller.restart().start().resume().visible()
        assertEquals("On", controller.get().rows()[2].value())
        assertEquals(listOf("Watch Next apps", "Channels"), controller.get().rows().drop(7).map { it.label() })
        assertEquals("Unavailable", controller.get().rows().first().detail())
        assertEquals(listOf(1, 1, 1), listOf(contentListeners.size, settingsListeners.size, appListeners.size))
        assertEquals(0, refreshes)
    }

    @Test
    fun `changes from another screen update the toggles without overwriting unrelated preferences`() {
        val activity = start().get()
        val external = ContentPreferences(channelsEnabled = true, disabledChannelSources = setOf("not.installed"), watchNextTypes = emptySet())
        stored.save(external)
        assertEquals("On", activity.rows()[2].value())
        assertTrue(activity.rows().drop(3).take(4).all { it.value() == "Off" })
        activity.openSources()
        activity.click("Movies", "Watch Next")
        assertEquals(external.copy(disabledWatchNextSources = setOf("com.example.movies")), stored.read())
    }

    @Test
    fun `legacy app exclusions show each channel off and enabling one leaves siblings off`() {
        stored.save(ContentPreferences(disabledChannelSources = setOf(movieChannel.packageName)))
        val activity = start().get()
        activity.openSources(channels = true)
        assertEquals(listOf("Off", "Off", "On"), activity.rows().map { it.value() })
        activity.click("Picks")
        assertEquals(listOf("On", "Off", "On"), activity.rows().map { it.value() })
        assertEquals(setOf(movieChannel.packageName), stored.read().disabledChannelSources)
        assertEquals(mapOf(movieChannel to true), stored.read().channelOverrides)
    }

    @Test
    fun `Right moves a channel with Up and Down while Left exits and order survives recreation`() {
        val controller = start()
        val activity = controller.get()
        activity.openSources(channels = true)
        assertTrue(activity.list().requestFocusFromTouch())
        activity.list().setSelection(0)
        shadowOf(Looper.getMainLooper()).idle()
        activity.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals("Move", activity.rows().first().value())
        activity.press(KeyEvent.KEYCODE_DPAD_DOWN)
        activity.press(KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals(listOf("Classics", "Headlines", "Picks"), activity.rows().map { it.label() })
        assertEquals(listOf(ChannelId(movieChannel.packageName, 2), ChannelId("com.example.news", 1), movieChannel), stored.read().channelOrder)
        assertEquals("Move", activity.rows().last().value())
        activity.press(KeyEvent.KEYCODE_DPAD_UP)
        activity.press(KeyEvent.KEYCODE_DPAD_LEFT)
        assertEquals(listOf("Classics", "Picks", "Headlines"), activity.rows().map { it.label() })
        assertFalse(activity.rows().any { it.value() == "Move" })
        assertTrue(stored.read().channelOverrides.isEmpty())
        controller.recreate()
        finishLoad()
        assertEquals(listOf("Classics", "Picks", "Headlines"), controller.get().rows().map { it.label() })
    }

    @Test
    fun `Down then Left then OK before a frame toggles the channel just moved not its neighbor`() {
        val activity = start().get()
        activity.openSources(channels = true)
        assertTrue(activity.list().requestFocusFromTouch())
        activity.list().setSelection(0)
        shadowOf(Looper.getMainLooper()).idle()
        for (key in listOf(KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_CENTER)) {
            activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
            activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
        }
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(mapOf(movieChannel to false), stored.read().channelOverrides)
        assertEquals(listOf(ChannelId(movieChannel.packageName, 2), movieChannel, ChannelId("com.example.news", 1)), stored.read().channelOrder)
    }

    @Test
    fun `only an available submenu loads in a job and stopping drops its late result`() {
        val controller = start()
        val activity = controller.get()
        assertEquals(0, jobs.pending)
        activity.click("Channels")
        assertEquals("Loading sources…", activity.rows().single().label())
        assertEquals(0, provider.reads)
        assertEquals(1, jobs.pending)
        jobs.runAll() // its result has not reached main yet
        controller.pause().stop()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("No published sources", activity.rows().single().label())
        assertEquals(0, provider.listenerCount)
        controller.restart().start().resume().visible()
        finishLoad()
        assertEquals(3, activity.list().count)
        controller.pause().stop()
        assertEquals(0, jobs.pending)
    }

    @Test
    fun `a newer catalog notification supersedes an older result and absent access makes no job`() {
        val activity = start().get()
        activity.click("Channels")
        jobs.runAll()
        provider.catalog = ContentCatalog(channels = listOf(ContentChannel(9, "no.launcher", "Only new", emptyList())))
        provider.changed()
        finishLoad()
        assertEquals(listOf("Only new"), activity.rows().map { it.label() })
        assertEquals("no.launcher", activity.rows().single().detail())
        activity.root()
        access = ContentAccess.PERMISSION_REQUIRED
        contentListeners.toList().forEach { it() }
        activity.click("Watch Next apps")
        assertEquals("No published sources", activity.rows().single().label())
        assertEquals("Permission needed", activity.rows().single().detail())
        assertEquals(0, jobs.pending)
        assertNull(shadowOf(activity).lastRequestedPermission)
    }

    @Test
    @Config(sdk = [26])
    fun `only explicit Allow requests the TV listings permission on Android 8 and later`() {
        access = ContentAccess.PERMISSION_REQUIRED
        val activity = start().get()
        assertNull(shadowOf(activity).lastRequestedPermission)
        activity.click("TV listings")
        val request = checkNotNull(shadowOf(activity).lastRequestedPermission)
        assertEquals(listOf("android.permission.READ_TV_LISTINGS"), request.requestedPermissions.toList())
        assertEquals(1, refreshes)
        assertEquals(ContentPreferences(), stored.read())
    }

    @Test
    fun `repeated Allow while a permission request is open does not request it again`() {
        access = ContentAccess.PERMISSION_REQUIRED
        val activity = start().get()
        activity.click("TV listings")
        val first = checkNotNull(shadowOf(activity).lastRequestedPermission)
        activity.click("TV listings")
        assertTrue(first === shadowOf(activity).lastRequestedPermission)
        assertEquals(1, refreshes)
    }

    @Test
    fun `a cancelled permission request is recoverable and never prompts again on its own`() {
        access = ContentAccess.PERMISSION_REQUIRED
        val activity = start().get()
        activity.click("TV listings")
        val request = checkNotNull(shadowOf(activity).lastRequestedPermission)
        activity.onRequestPermissionsResult(request.requestCode, emptyArray(), intArrayOf())
        assertEquals("Not granted", activity.rows().first().detail())
        assertTrue(messageText().contains("app permissions"))
        assertTrue(request === shadowOf(activity).lastRequestedPermission)
        assertEquals(2, refreshes)
        assertEquals(ContentPreferences(), stored.read())
    }

    @Test
    // Robolectric no longer supports API 22; the device tier covers it.
    @Config(sdk = [23, 25])
    fun `old Android shows unsupported and never asks for a permission or checks a provider`() {
        access = ContentAccess.PERMISSION_REQUIRED
        val activity = start().get()
        assertEquals("Android 8.0+ required", activity.rows().first().detail())
        activity.click("TV listings")
        assertNull(shadowOf(activity).lastRequestedPermission)
        assertEquals(0, accessReads)
        assertEquals(0, refreshes)
        activity.click("Watch Next", "Show on home screen")
        activity.click("App channels", "Show on home screen")
        assertEquals(ContentPreferences(watchNextEnabled = true, channelsEnabled = true), stored.read())
        assertEquals(0, refreshes)
    }

    @Test
    fun `denial explains device app permissions and offers an explicit retry without enabling content`() {
        access = ContentAccess.PERMISSION_REQUIRED
        val activity = start().get()
        activity.click("TV listings")
        activity.result(granted = false)
        assertEquals("Not granted", activity.rows().first().detail())
        assertTrue(messageText().contains("device’s app permissions"))
        assertTrue(messageText().contains("Some devices do not grant"))
        val buttons = message().findViewById<ViewGroup>(UiR.id.dialog_entries)
        assertEquals(listOf("Cancel", "Retry"), (0 until buttons.childCount).map { (buttons.getChildAt(it) as TextView).text.toString() })
        assertEquals(2, refreshes)
        assertEquals(ContentPreferences(), stored.read())
    }

    @Test
    fun `a permission result refreshes the shared port for a visible home without changing preferences`() {
        access = ContentAccess.PERMISSION_REQUIRED
        stored.save(ContentPreferences(watchNextEnabled = true, channelsEnabled = true))
        val homeStates = mutableListOf<ContentAccess>()
        val homeChanged: () -> Unit = { homeStates += tvContent.access() }
        tvContent.addListener(homeChanged)
        val controller = start()
        val activity = controller.get()
        val before = stored.read()
        activity.click("TV listings")
        val homeNotifications = homeStates.size
        accessAfterRefresh = ContentAccess.AVAILABLE
        activity.result(granted = true)

        assertEquals(2, refreshes)
        assertEquals(homeNotifications + 1, homeStates.size)
        assertEquals(ContentAccess.AVAILABLE, homeStates.last())
        assertEquals("Available", activity.rows().first().detail())
        assertEquals(before, stored.read())
        controller.pause().resume()
        assertEquals("Available", activity.rows().first().detail())
        assertEquals(2, refreshes)
        tvContent.removeListener(homeChanged)
    }

    @Test
    fun `Allow refreshes a permission granted elsewhere before requesting it again`() {
        access = ContentAccess.PERMISSION_REQUIRED
        val activity = start().get()
        accessAfterRefresh = ContentAccess.AVAILABLE
        activity.click("TV listings")

        assertEquals(1, refreshes)
        assertEquals("Available", activity.rows().first().detail())
        assertNull(shadowOf(activity).lastRequestedPermission)
        assertEquals(ContentPreferences(), stored.read())
    }

    @Test
    fun `another permission result does not refresh or open a recovery window`() {
        val activity = start().get()
        activity.onRequestPermissionsResult(999, arrayOf("android.permission.READ_TV_LISTINGS"), intArrayOf(PackageManager.PERMISSION_GRANTED))

        assertEquals(0, refreshes)
        assertNull(ShadowDialog.getLatestDialog())
        assertEquals(ContentPreferences(), stored.read())
    }

    @Test
    fun `Retry recovers a transient provider failure and notifies other listeners without changing preferences`() {
        access = ContentAccess.UNAVAILABLE
        stored.save(ContentPreferences(watchNextEnabled = true, channelsEnabled = true))
        var homeNotifications = 0
        val homeChanged: () -> Unit = { homeNotifications++ }
        tvContent.addListener(homeChanged)
        val activity = start().get()
        val before = stored.read()
        activity.click("TV listings")
        assertEquals(1, refreshes)
        assertTrue(messageText().contains("TV services are enabled"))
        assertTrue(messageText().contains("Some devices do not provide"))
        val notifications = homeNotifications
        accessAfterRefresh = ContentAccess.AVAILABLE
        message().findViewById<ViewGroup>(UiR.id.dialog_entries).getChildAt(1).performClick()

        assertEquals(2, refreshes)
        assertEquals(notifications + 1, homeNotifications)
        assertEquals("Available", activity.rows().first().detail())
        assertNull(shadowOf(activity).lastRequestedPermission)
        assertEquals(before, stored.read())
        tvContent.removeListener(homeChanged)
    }

    @Test
    fun `provider notifications only read access and never refresh the port or prompt`() {
        val activity = start().get()
        access = ContentAccess.PERMISSION_REQUIRED
        contentListeners.toList().forEach { it() }
        assertEquals("Permission needed", activity.rows().first().detail())
        assertNull(shadowOf(activity).lastRequestedPermission)
        assertEquals(0, refreshes)
        assertEquals(0, saves)
    }

    @Test
    fun `a hidden permission result refreshes other listeners but does no panel reads or dialog work`() {
        access = ContentAccess.PERMISSION_REQUIRED
        var homeNotifications = 0
        val homeChanged: () -> Unit = { homeNotifications++ }
        tvContent.addListener(homeChanged)
        val controller = start()
        val activity = controller.get()
        activity.click("TV listings")
        controller.pause().stop()
        val reads = listOf(accessReads, settingsReads, appReads)
        val notifications = homeNotifications
        accessAfterRefresh = ContentAccess.AVAILABLE
        activity.result(granted = true)

        assertEquals(2, refreshes)
        assertEquals(notifications + 1, homeNotifications)
        assertEquals(reads, listOf(accessReads, settingsReads, appReads))
        assertEquals(1, contentListeners.size)  // only the other screen, never the stopped panel
        assertNull(ShadowDialog.getLatestDialog())
        controller.restart().start().resume().visible()
        assertEquals("Available", activity.rows().first().detail())
        assertEquals(2, refreshes)
        tvContent.removeListener(homeChanged)
    }

    @Test
    fun `keeps the settings sheet's side, fade and lack of an extra dim`() {
        val graph = (RuntimeEnvironment.getApplication() as SettingsTestApplication).graph as TestSettingsGraph
        graph.appearanceSettings.appearance = Appearance(topBar = TopBarAppearance(clockSide = Side.RIGHT))
        val activity = start().get()
        assertEquals(Gravity.LEFT or Gravity.CENTER_VERTICAL, activity.window.attributes.gravity)
        assertEquals(UiR.style.Animation_Luncher_Panel, activity.window.attributes.windowAnimations)
        assertEquals(0, activity.window.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND)
    }

    @Test
    @Config(qualifiers = "ar-$TV_1080P")
    fun `mirrors the panel's content but stays beside the home gear and follows theme changes`() {
        val activity = start().get()
        assertEquals(View.LAYOUT_DIRECTION_RTL, activity.findViewById<View>(R.id.settings_content_panel).layoutDirection)
        assertEquals(Gravity.RIGHT or Gravity.CENTER_VERTICAL, activity.window.attributes.gravity)
        val graph = (RuntimeEnvironment.getApplication() as SettingsTestApplication).graph as TestSettingsGraph
        val theme = ThemeAppearance(mode = ThemeMode.LIGHT)
        graph.appearanceSettings.write(Appearance(theme = theme))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(colorRoles(theme).onSurface, activity.findViewById<TextView>(R.id.settings_content_title).currentTextColor)
        assertFalse(activity.isFinishing)
    }
}
