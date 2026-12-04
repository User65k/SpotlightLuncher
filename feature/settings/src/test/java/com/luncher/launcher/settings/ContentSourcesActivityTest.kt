package com.luncher.launcher.settings

import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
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
import org.robolectric.annotation.GraphicsMode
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
    private fun ContentSourcesActivity.pressWithoutFrame(key: Int) {
        dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
        dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
    }
    private fun ContentSourcesActivity.press(key: Int) {
        pressWithoutFrame(key)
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
        assertEquals(listOf("TV listings", "App channels", "Channels", "Watch Next", "Continue watching",
            "Next episode", "New content", "Watchlist", "Watch Next apps"), activity.rows().map { it.label() })
        assertEquals(listOf("Off", "Off"), listOf(activity.row(1).value(), activity.row(3).value()))
        assertTrue(activity.rows().drop(4).take(4).all { it.value() == "On" })
        assertEquals(0, provider.reads)
        assertEquals(0, jobs.pending)
        assertEquals(0, saves)
        assertEquals(0, refreshes)
        assertNull(shadowOf(activity).lastRequestedPermission)
        assertTrue(activity.findViewById<TextView>(R.id.settings_content_hint).text.contains("published by apps"))
    }

    private fun View.alphaIn(row: View): Float {
        var result = alpha
        var ancestor = if (this === row) null else parent as? View
        while (ancestor != null) {
            result *= ancestor.alpha
            if (ancestor === row) break
            ancestor = ancestor.parent as? View
        }
        return result
    }

    private fun assertRowAlpha(row: View, expected: Float) {
        for (id in listOf(R.id.settings_content_label, R.id.settings_content_detail, R.id.settings_content_value)) {
            assertEquals("${row.label()} / $id", expected, row.findViewById<View>(id).alphaIn(row), 0.001f)
        }
    }

    @Test
    fun `only granted access and children of disabled masters are nonselectable and dimmed`() {
        val activity = start().get()
        for (state in ContentAccess.entries) {
            access = state
            contentListeners.toList().forEach { it() }
            for (channels in listOf(false, true)) for (watchNext in listOf(false, true)) {
                stored.save(ContentPreferences(channelsEnabled = channels, watchNextEnabled = watchNext))
                val adapter = activity.list().adapter
                val expected = listOf(state != ContentAccess.AVAILABLE, true, channels, true) + List(5) { watchNext }
                assertFalse(adapter.areAllItemsEnabled())
                assertEquals("enabled with $state, channels=$channels, Watch Next=$watchNext",
                    expected, (0 until adapter.count).map { adapter.isEnabled(it) })
                for (position in 1 until adapter.count) {
                    val row = activity.row(position)
                    assertEquals("${row.label()} enabled", expected[position], row.isEnabled)
                    assertRowAlpha(row, if (expected[position]) 1f else 0.38f)
                }
                val accessRow = activity.row(0)
                assertEquals(expected[0], accessRow.isEnabled)
                for (id in listOf(R.id.settings_content_label, R.id.settings_content_detail)) {
                    assertEquals(if (expected[0]) 1f else 0.38f, accessRow.findViewById<View>(id).alphaIn(accessRow), 0.001f)
                }
                assertEquals(1f, accessRow.findViewById<View>(R.id.settings_content_value).alphaIn(accessRow), 0.001f)
            }
        }
        assertEquals(0, refreshes)
        assertNull(shadowOf(activity).lastRequestedPermission)
    }

    @Test
    fun `launch selects App channels only when access is granted and TV listings otherwise`() {
        for (state in ContentAccess.entries) {
            access = state
            val controller = start()
            val activity = controller.get()
            assertTrue(activity.list().requestFocusFromTouch())
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals("first selection with $state", if (state == ContentAccess.AVAILABLE) 1 else 0,
                activity.list().selectedItemPosition)
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun `granting access moves its selection to App channels without activating it`() {
        access = ContentAccess.PERMISSION_REQUIRED
        val activity = start().get()
        assertTrue(activity.list().requestFocusFromTouch())
        activity.list().setSelection(0)
        shadowOf(Looper.getMainLooper()).idle()
        access = ContentAccess.AVAILABLE
        contentListeners.toList().forEach { it() }
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(1, activity.list().selectedItemPosition)
        assertEquals(ContentPreferences(), stored.read())
        activity.click("TV listings")
        assertEquals(0, refreshes)
        assertNull(ShadowDialog.getLatestDialog())
    }

    @Test
    fun `disabled root children ignore direct clicks and Right without changing saved choices`() {
        val initial = ContentPreferences(watchNextTypes = setOf(WatchNextType.NEXT),
            disabledWatchNextSources = setOf("com.example.movies"),
            channelOverrides = mapOf(movieChannel to false), channelOrder = listOf(movieChannel))
        stored.save(initial)
        val activity = start().get()
        assertTrue(activity.list().requestFocusFromTouch())
        for (position in listOf(2, 4, 5, 6, 7, 8)) {
            activity.click(activity.row(position).label())
            activity.list().setSelection(position)
            shadowOf(Looper.getMainLooper()).idle()
            activity.press(KeyEvent.KEYCODE_DPAD_RIGHT)
            assertEquals(9, activity.list().count)
            assertEquals(initial, stored.read())
        }
        assertEquals(0, saves)
        assertEquals(0, jobs.pending)
        assertEquals(0, provider.reads)
        assertNull(shadowOf(activity).lastRequestedPermission)
    }

    @Test
    fun `access chips stay red or green at full strength through focus recycling and theme changes`() {
        access = ContentAccess.PERMISSION_REQUIRED
        val activity = start().get()
        val graph = (RuntimeEnvironment.getApplication() as SettingsTestApplication).graph as TestSettingsGraph
        var recycled: View? = null
        for (mode in ThemeMode.entries) {
            graph.appearanceSettings.write(Appearance(theme = ThemeAppearance(mode = mode)))
            shadowOf(Looper.getMainLooper()).idle()
            for (state in listOf(ContentAccess.PERMISSION_REQUIRED, ContentAccess.AVAILABLE)) {
                access = state
                contentListeners.toList().forEach { it() }
                val row = activity.list().adapter.getView(0, recycled, activity.list())
                val chip = row.findViewById<TextView>(R.id.settings_content_value)
                assertEquals(View.VISIBLE, chip.visibility)
                assertEquals(activity.getString(if (state == ContentAccess.AVAILABLE) R.string.settings_content_allowed
                    else R.string.settings_content_denied), chip.text.toString())
                assertEquals(1f, chip.alphaIn(row), 0.001f)
                for (selected in listOf(false, true)) {
                    row.isSelected = selected
                    val fill = (chip.background.current as GradientDrawable).color!!.defaultColor
                    assertTrue("$state chip keeps its status color, selected=$selected, mode=$mode",
                        listOf(chip.currentTextColor, fill).any { color ->
                            if (state == ContentAccess.AVAILABLE) Color.green(color) > maxOf(Color.red(color), Color.blue(color))
                            else Color.red(color) > maxOf(Color.green(color), Color.blue(color))
                        })
                }
                val master = activity.list().adapter.getView(1, row, activity.list())
                master.isSelected = false
                assertRowAlpha(master, 1f)
                val masterChip = master.findViewById<TextView>(R.id.settings_content_value)
                assertEquals("Off", masterChip.text.toString())
                val roles = colorRoles(ThemeAppearance(mode = mode))
                assertEquals(roles.onSurface, masterChip.currentTextColor)
                assertEquals(roles.surfaceHighest, (masterChip.background.current as GradientDrawable).color!!.defaultColor)
                master.isSelected = true
                assertEquals(roles.inverseOnSurface, masterChip.currentTextColor)
                recycled = master
            }
        }
        assertEquals(0, refreshes)
        assertNull(shadowOf(activity).lastRequestedPermission)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `only the gaps before App channels and Watch Next draw separators without adding rows or height`() {
        access = ContentAccess.PERMISSION_REQUIRED
        stored.save(ContentPreferences(watchNextEnabled = true, channelsEnabled = true))
        val activity = start().get()
        val list = activity.list()
        val width = activity.resources.getDimensionPixelSize(R.dimen.settings_sheet_width)
        // Access stacks its status instead of a supporting line. Its shared natural height
        // must still fit every horizontal row, without separators reserving any extra height.
        val probe = activity.row(0)
        probe.measure(View.MeasureSpec.makeMeasureSpec(width - list.paddingLeft - list.paddingRight, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val height = probe.measuredHeight * list.count + list.dividerHeight * (list.count - 1) + list.paddingTop + list.paddingBottom
        list.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
        list.layout(0, 0, width, height)
        assertEquals(9, list.count)
        assertEquals(9, list.childCount)
        assertEquals(probe.measuredHeight, list.getChildAt(0).height)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        try {
            list.draw(Canvas(bitmap))
            for (position in 1 until list.count) {
                val before = list.getChildAt(position - 1)
                val after = list.getChildAt(position)
                assertEquals(probe.measuredHeight, after.height)
                assertEquals("gap before ${after.label()}", list.dividerHeight, after.top - before.bottom)
                val y = (before.bottom + after.top) / 2
                assertEquals("separator before ${after.label()}", position == 1 || position == 3,
                    Color.alpha(bitmap.getPixel(width / 2, y)) > 0)
            }
        } finally {
            bitmap.recycle()
        }
    }

    @Test
    fun `turning masters off keeps their selection and every child choice for re-enabling`() {
        val initial = ContentPreferences(watchNextEnabled = true, channelsEnabled = true,
            watchNextTypes = setOf(WatchNextType.NEXT), disabledWatchNextSources = setOf("com.example.movies"),
            disabledChannelSources = setOf("absent.app"), channelOverrides = mapOf(movieChannel to false),
            channelOrder = listOf(ChannelId("com.example.news", 1), movieChannel))
        stored.save(initial)
        val activity = start().get()
        assertTrue(activity.list().requestFocusFromTouch())
        for ((position, label) in listOf(1 to "App channels", 3 to "Watch Next")) {
            activity.list().setSelection(position)
            shadowOf(Looper.getMainLooper()).idle()
            activity.click(label, "Show on home screen")
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(position, activity.list().selectedItemPosition)
            assertEquals(if (position == 1) initial.copy(channelsEnabled = false)
                else initial.copy(watchNextEnabled = false), stored.read())
            val children = if (position == 1) listOf(2) else (4..8).toList()
            for (child in children) {
                assertFalse(activity.list().adapter.isEnabled(child))
                assertRowAlpha(activity.row(child), 0.38f)
            }
            activity.click(label, "Show on home screen")
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(position, activity.list().selectedItemPosition)
            assertEquals(initial, stored.read())
            for (child in children) assertTrue(activity.list().adapter.isEnabled(child))
        }
        assertEquals(listOf("Off", "On", "Off", "Off"), activity.rows().drop(4).take(4).map { it.value() })
        activity.openSources()
        assertEquals("Off", activity.rows().first().value())
        activity.root()
        activity.openSources(channels = true)
        assertEquals(listOf("Headlines", "Picks", "Classics"), activity.rows().map { it.label() })
        assertEquals("Off", activity.rows()[1].value())
    }

    @Test
    fun `an open submenu disables its publishers when its master changes and ignores click OK and Right`() {
        val initial = ContentPreferences(watchNextEnabled = true, channelsEnabled = true,
            disabledWatchNextSources = setOf("com.example.movies"), channelOverrides = mapOf(movieChannel to false))
        stored.save(initial)
        val activity = start().get()
        for (channels in listOf(false, true)) {
            activity.openSources(channels)
            assertTrue(activity.list().requestFocusFromTouch())
            activity.list().setSelection(0)
            shadowOf(Looper.getMainLooper()).idle()
            val labels = activity.rows().map { it.label() }
            val values = activity.rows().map { it.value() }
            val disabled = if (channels) initial.copy(channelsEnabled = false) else initial.copy(watchNextEnabled = false)
            stored.save(disabled)
            shadowOf(Looper.getMainLooper()).idle()
            assertFalse(activity.list().adapter.areAllItemsEnabled())
            assertTrue((0 until activity.list().count).none { activity.list().adapter.isEnabled(it) })
            assertTrue(activity.list().selectedItemPosition < 0)
            for (row in activity.rows()) {
                assertFalse(row.isEnabled)
                assertRowAlpha(row, 0.38f)
                activity.click(row.label())
            }
            activity.press(KeyEvent.KEYCODE_DPAD_CENTER)
            activity.press(KeyEvent.KEYCODE_DPAD_RIGHT)
            activity.press(KeyEvent.KEYCODE_DPAD_DOWN)
            assertEquals(disabled, stored.read())
            assertEquals(labels, activity.rows().map { it.label() })
            assertEquals(values, activity.rows().map { it.value() })
            stored.save(initial)
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue((0 until activity.list().count).all { activity.list().adapter.isEnabled(it) })
            activity.rows().forEach { assertRowAlpha(it, 1f) }
            activity.root()
        }
        assertEquals(0, saves)
    }

    @Test
    fun `disabling a master elsewhere moves a selected child to a selectable row`() {
        stored.save(ContentPreferences(watchNextEnabled = true, channelsEnabled = true))
        val activity = start().get()
        assertTrue(activity.list().requestFocusFromTouch())
        activity.list().setSelection(2)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(2, activity.list().selectedItemPosition)
        stored.save(stored.read().copy(channelsEnabled = false))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(3, activity.list().selectedItemPosition)
        activity.list().setSelection(4)
        shadowOf(Looper.getMainLooper()).idle()
        stored.save(stored.read().copy(watchNextEnabled = false))
        shadowOf(Looper.getMainLooper()).idle()
        val selected = activity.list().selectedItemPosition
        assertTrue(selected >= 0)
        assertTrue(activity.list().adapter.isEnabled(selected))
        assertEquals(0, saves)
    }

    @Test
    fun `Down then OK immediately skips the disabled Channels folder and changes Watch Next`() {
        val activity = start().get()
        assertTrue(activity.list().requestFocusFromTouch())
        activity.list().setSelection(1)
        shadowOf(Looper.getMainLooper()).idle()
        activity.pressWithoutFrame(KeyEvent.KEYCODE_DPAD_DOWN)
        activity.pressWithoutFrame(KeyEvent.KEYCODE_DPAD_CENTER)

        assertEquals(3, activity.list().selectedItemPosition)
        assertEquals(ContentPreferences(watchNextEnabled = true), stored.read())
        assertEquals(9, activity.list().count)
        assertEquals(0, jobs.pending)
        assertNull(shadowOf(activity).lastRequestedPermission)
    }

    @Test
    fun `Up skips the granted access row without toggling or opening an explanation`() {
        val activity = start().get()
        assertTrue(activity.list().requestFocusFromTouch())
        activity.list().setSelection(3)
        shadowOf(Looper.getMainLooper()).idle()
        activity.press(KeyEvent.KEYCODE_DPAD_UP)
        assertEquals(1, activity.list().selectedItemPosition)
        activity.press(KeyEvent.KEYCODE_DPAD_UP)
        assertEquals(1, activity.list().selectedItemPosition)
        assertEquals(ContentPreferences(), stored.read())
        assertNull(ShadowDialog.getLatestDialog())
        assertEquals(0, refreshes)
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
        access = ContentAccess.PERMISSION_REQUIRED
        val activity = start().get()
        val list = activity.list()
        assertTrue(list.requestFocusFromTouch())
        list.setSelection(0)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(0, list.selectedItemPosition)

        activity.pressWithoutFrame(KeyEvent.KEYCODE_DPAD_DOWN)
        activity.pressWithoutFrame(KeyEvent.KEYCODE_DPAD_CENTER)

        assertEquals(1, list.selectedItemPosition)
        assertEquals(ContentPreferences(channelsEnabled = true), stored.read())
        assertEquals(0, refreshes)
        assertNull(ShadowDialog.getLatestDialog())
    }

    @Test
    fun `all four Watch Next types can be disabled independently and survive recreation`() {
        stored.save(ContentPreferences(watchNextEnabled = true))
        val controller = start()
        val labels = listOf("Continue watching", "Next episode", "New content", "Watchlist")
        for (label in labels) controller.get().click(label)
        assertEquals(emptySet<WatchNextType>(), stored.read().watchNextTypes)
        assertTrue(stored.read().watchNextEnabled)
        controller.recreate()
        assertTrue(controller.get().rows().drop(4).take(4).all { it.value() == "Off" })
        for (label in labels) controller.get().click(label)
        assertEquals(WatchNextType.entries.toSet(), stored.read().watchNextTypes)
    }

    @Test
    fun `source submenus list actual publishers once by device label and not every installed app`() {
        val movies = app("movies")
        val secondActivity = movies.copy(launchable = movies.launchable.copy(activityName = "com.example.movies.Other"), label = "Z movies")
        val own = app("luncher").copy(launchable = app("luncher").launchable.copy(packageName = RuntimeEnvironment.getApplication().packageName))
        apps.apps = listOf(app("news"), secondActivity, movies, own, app("unused"))
        stored.save(ContentPreferences(watchNextEnabled = true, channelsEnabled = true))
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
        stored.save(ContentPreferences(watchNextEnabled = true, channelsEnabled = true))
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
        assertEquals(ContentPreferences(watchNextEnabled = true, channelsEnabled = true,
            disabledWatchNextSources = setOf("com.example.movies"), channelOverrides = mapOf(movieChannel to false)), stored.read())
        activity.openSources()
        activity.click("Movies", "Watch Next")
        activity.root()
        activity.openSources(channels = true)
        activity.click("Picks")
        assertTrue(stored.read().channelEnabled(movieChannel))
    }

    @Test
    fun `publisher changes reload the catalog and returning sources keep their choices`() {
        stored.save(ContentPreferences(watchNextEnabled = true))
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
        assertEquals("On", controller.get().row(1).value())
        assertEquals("Channels", controller.get().row(2).label())
        assertEquals("Watch Next apps", controller.get().row(8).label())
        assertEquals("Unavailable", controller.get().rows().first().detail())
        assertEquals(listOf(1, 1, 1), listOf(contentListeners.size, settingsListeners.size, appListeners.size))
        assertEquals(0, refreshes)
    }

    @Test
    fun `changes from another screen update the toggles without overwriting unrelated preferences`() {
        val activity = start().get()
        val external = ContentPreferences(watchNextEnabled = true, channelsEnabled = true,
            disabledChannelSources = setOf("not.installed"), watchNextTypes = emptySet())
        stored.save(external)
        assertEquals("On", activity.row(1).value())
        assertTrue(activity.rows().drop(4).take(4).all { it.value() == "Off" })
        activity.openSources()
        activity.click("Movies", "Watch Next")
        assertEquals(external.copy(disabledWatchNextSources = setOf("com.example.movies")), stored.read())
    }

    @Test
    fun `legacy app exclusions show each channel off and enabling one leaves siblings off`() {
        stored.save(ContentPreferences(channelsEnabled = true, disabledChannelSources = setOf(movieChannel.packageName)))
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
        stored.save(ContentPreferences(channelsEnabled = true))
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
        stored.save(ContentPreferences(channelsEnabled = true))
        val activity = start().get()
        activity.openSources(channels = true)
        assertTrue(activity.list().requestFocusFromTouch())
        activity.list().setSelection(0)
        shadowOf(Looper.getMainLooper()).idle()
        for (key in listOf(KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_CENTER)) {
            activity.pressWithoutFrame(key)
        }
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(mapOf(movieChannel to false), stored.read().channelOverrides)
        assertEquals(listOf(ChannelId(movieChannel.packageName, 2), movieChannel, ChannelId("com.example.news", 1)), stored.read().channelOrder)
    }

    @Test
    fun `only an available submenu loads in a job and stopping drops its late result`() {
        stored.save(ContentPreferences(channelsEnabled = true))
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
        stored.save(ContentPreferences(watchNextEnabled = true, channelsEnabled = true))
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
        assertTrue(activity.list().adapter.isEnabled(0))
        activity.click("TV listings")
        assertEquals(activity.getString(R.string.settings_content_unsupported), messageText())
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
        assertTrue(activity.list().adapter.isEnabled(0))
        assertEquals("Retry", activity.row(0).value())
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
