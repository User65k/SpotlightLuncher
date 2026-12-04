package com.luncher.launcher.settings

import android.graphics.Color
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import com.luncher.domain.apps.FakeInstalledApps
import com.luncher.domain.apps.FakeInstalledApps.Companion.app
import com.luncher.domain.content.ContentAccess
import com.luncher.domain.content.ContentCatalog
import com.luncher.domain.content.ContentChannel
import com.luncher.domain.content.ContentProgram
import com.luncher.domain.content.ContentPreferences
import com.luncher.domain.content.FakeTvContent
import com.luncher.domain.content.TvContent
import com.luncher.launcher.testing.TV_SCREENS_IN_EVERY_LANGUAGE
import com.luncher.launcher.testing.TvScreen
import com.luncher.launcher.testing.assertApart
import com.luncher.launcher.testing.assertDialogFits
import com.luncher.launcher.testing.assertWhole
import com.luncher.launcher.testing.bounds
import com.luncher.launcher.ui.LookAheadListView
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The content side sheet and recovery messages, at every supported size, font and language. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33, Config.TARGET_SDK])
class ContentSourcesLayoutTest(private val screen: TvScreen) {

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun screens() = TV_SCREENS_IN_EVERY_LANGUAGE.map { arrayOf<Any>(it) }
    }

    private val defaultLocale = Locale.getDefault()
    private var access = ContentAccess.PERMISSION_REQUIRED

    @After
    fun restoreLocale() = Locale.setDefault(defaultLocale)

    @Before
    fun useScreenAndFakes() {
        RuntimeEnvironment.setFontScale(screen.fontScale)
        RuntimeEnvironment.setQualifiers(screen.qualifiers)
        val application = RuntimeEnvironment.getApplication() as SettingsTestApplication
        Locale.setDefault(application.resources.configuration.locales[0])
        application.graph = object : TestSettingsGraph() {
            override val installedApps = FakeInstalledApps((1..20).map {
                app("app%02d".format(it)).let { source ->
                    source.copy(label = when (it % 3) {
                        0 -> "电影"
                        1 -> "App %02d".format(it)
                        else -> "أفلام"
                    })
                }
            })
            override val tvContent = object : TvContent by FakeTvContent() {
                override fun access() = access
                override fun read(stopped: () -> Boolean) = ContentCatalog(
                    watchNext = (1L..20).map { ContentProgram(it, "com.example.app%02d".format(it), "Film", "app://film") },
                    channels = (1L..20).map { ContentChannel(it, "com.example.app%02d".format(it), when (it % 3) {
                        0L -> "电影"
                        1L -> "Picks $it"
                        else -> "أفلام"
                    }, emptyList()) },
                )
            }
        }
    }

    private fun start() = Robolectric.buildActivity(ContentSourcesActivity::class.java).setup()
    private fun ContentSourcesActivity.list() = findViewById<ListView>(R.id.settings_content_rows)

    private fun ContentSourcesActivity.layOutSheet(): ViewGroup {
        val sheet = window.attributes
        val panel = findViewById<ViewGroup>(R.id.settings_content_panel)
        panel.measure(
            View.MeasureSpec.makeMeasureSpec(sheet.width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(sheet.height, View.MeasureSpec.EXACTLY),
        )
        panel.layout(0, 0, sheet.width, sheet.height)
        return panel
    }

    private fun assertRowFits(row: View) {
        val label = row.findViewById<TextView>(R.id.settings_content_label)
        assertWhole(screen, label)
        val detail = row.findViewById<TextView>(R.id.settings_content_detail)
        val accessStatus = label.text.toString() == row.resources.getString(R.string.settings_content_listings) &&
            access != ContentAccess.UNSUPPORTED
        assertEquals("supporting line visibility for ${label.text} on $screen",
            if (accessStatus) View.GONE else View.VISIBLE, detail.visibility)
        if (detail.visibility == View.VISIBLE) assertWhole(screen, detail)
        assertEquals("row orientation for ${label.text} on $screen",
            if (accessStatus) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL, (row as LinearLayout).orientation)
        val names = label.parent as View
        assertTrue("labels at ${names.top}..${names.bottom} in a row ${row.height} px tall on $screen",
            names.top >= 0 && names.bottom <= row.height)
        val value = row.findViewById<TextView>(R.id.settings_content_value)
        if (value.visibility == View.VISIBLE) {
            assertWhole(screen, value)
            assertTrue("value at ${value.top}..${value.bottom} in a row ${row.height} px tall on $screen",
                value.top >= 0 && value.bottom <= row.height)
        }
        if (accessStatus) {
            assertEquals("access status is visible on $screen", View.VISIBLE, value.visibility)
            assertTrue("access status below title on $screen: title ends at ${names.bottom}, status starts at ${value.top}",
                names.bottom <= value.top)
            assertApart(screen, "TV listings title and status", bounds(label), bounds(value))
            assertEquals("access title takes the row width on $screen",
                row.width - row.paddingLeft - row.paddingRight, names.width)
        }
    }

    private fun assertFittedRows(list: ListView) {
        assertTrue("list shows rows on $screen", list.childCount > 0)
        // A list that fits every row keeps natural heights (rowHeight == 0).
        val expectedHeight = (list as LookAheadListView).rowHeight.takeIf { it > 0 } ?: list.getChildAt(0).height
        for (i in 0 until list.childCount) {
            val row = list.getChildAt(i)
            assertRowFits(row)
            assertEquals("uniform row height on $screen", expectedHeight, row.height)
        }
    }

    @Test
    fun `the sheet fits, all static labels and states are whole and all rows have one height`() {
        val controller = start()
        val activity = controller.get()
        val sheet = activity.window.attributes
        val panel = activity.layOutSheet()
        val metrics = activity.resources.displayMetrics
        val margin = activity.resources.getDimensionPixelSize(R.dimen.settings_sheet_margin)
        assertTrue("sheet width on $screen", sheet.width <= metrics.widthPixels - 2 * margin)
        assertEquals(metrics.heightPixels - 2 * margin, sheet.height)
        assertWhole(screen, activity.findViewById(R.id.settings_content_title))
        assertWhole(screen, activity.findViewById(R.id.settings_content_hint))
        val list = activity.list()
        assertTrue("list has room on $screen", list.height > list.paddingTop + list.paddingBottom)
        assertEquals(panel.height - panel.paddingBottom, (list.parent as View).bottom)
        assertApart(screen, "hint and list", bounds(activity.findViewById(R.id.settings_content_hint)), bounds(list.parent as View))
        assertTrue("root entries are all visible or can scroll on $screen",
            list.childCount == list.count || list.canScrollVertically(1))
        // Check the fitted rows too: measuring a row alone cannot catch content taller than the
        // height the whole-row list gives it on a short screen.
        assertFittedRows(list)

        val graph = (RuntimeEnvironment.getApplication() as SettingsTestApplication).graph
        val heights = mutableSetOf<Int>()
        for (enabled in listOf(false, true)) {
            graph.contentSettings.save(ContentPreferences(watchNextEnabled = enabled, channelsEnabled = enabled,
                disabledWatchNextSources = if (enabled) emptySet() else setOf("com.example.app01"),
                disabledChannelSources = if (enabled) emptySet() else setOf("com.example.app01")))
            for (state in ContentAccess.entries) {
                access = state
                controller.pause().resume()
                activity.layOutSheet()
                assertFittedRows(list)
                // Measure recycled rows apart, before the list fits them to whole rows.
                var recycled: View? = null
                for (i in 0 until list.count) {
                    val row = list.adapter.getView(i, recycled, list)
                    recycled = row
                    row.measure(
                        View.MeasureSpec.makeMeasureSpec(list.width - list.paddingLeft - list.paddingRight, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                    )
                    row.layout(0, 0, row.measuredWidth, row.measuredHeight)
                    heights += row.height
                    assertRowFits(row)
                }
            }
        }
        assertEquals("uniform row heights on $screen: $heights", 1, heights.size)
        assertTrue(list.requestFocusFromTouch())
        for (position in listOf(2, 8)) {
            list.setSelection(position)
            activity.layOutSheet()
            assertFittedRows(list)
        }
        controller.pause().stop().destroy()
    }

    @Test
    fun `granted access stays visible above the initially selected App channels row`() {
        access = ContentAccess.AVAILABLE
        // Leave touch mode before launch: a later focus request could hide a selection that
        // scrolled the access row away before the list had measured its whole-row window.
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        val controller = start()
        val activity = controller.get()
        activity.layOutSheet()
        val list = activity.list()
        assertEquals("initial selection on $screen", 1, list.selectedItemPosition)
        assertEquals(activity.getString(R.string.settings_content_channels),
            list.selectedView.findViewById<TextView>(R.id.settings_content_label).text.toString())
        assertFittedRows(list)
        val rowHeight = list.getChildAt(0).height
        val rowsShown = (list.height - list.paddingTop - list.paddingBottom + list.dividerHeight) /
            (rowHeight + list.dividerHeight)
        if (rowsShown >= 3) {
            assertEquals("TV listings remains at the top on $screen", 0, list.firstVisiblePosition)
            val accessRow = list.getChildAt(0)
            assertTrue("TV listings is wholly visible on $screen", accessRow.top >= list.paddingTop &&
                accessRow.bottom <= list.height - list.paddingBottom)
            assertEquals(activity.getString(R.string.settings_content_listings),
                accessRow.findViewById<TextView>(R.id.settings_content_label).text.toString())
            val chip = accessRow.findViewById<TextView>(R.id.settings_content_value)
            assertEquals(View.VISIBLE, chip.visibility)
            assertEquals(activity.getString(R.string.settings_content_allowed), chip.text.toString())
            assertWhole(screen, chip)
            assertTrue("Allowed stays green on $screen",
                Color.green(chip.currentTextColor) > maxOf(Color.red(chip.currentTextColor), Color.blue(chip.currentTextColor)))
        }
        controller.pause().stop().destroy()
    }

    @Test
    fun `publisher submenus and reorder hints leave fitted whole rows in every language`() {
        access = ContentAccess.AVAILABLE
        val graph = (RuntimeEnvironment.getApplication() as SettingsTestApplication).graph as TestSettingsGraph
        graph.contentSettings.save(ContentPreferences(watchNextEnabled = true, channelsEnabled = true))
        val controller = start()
        val activity = controller.get()
        val list = activity.list()
        for (folder in listOf(R.string.settings_content_watch_next_sources, R.string.settings_content_channel_rows)) {
            val position = (0 until list.count).first {
                list.adapter.getView(it, null, list).findViewById<TextView>(R.id.settings_content_label).text == activity.getString(folder)
            }
            list.performItemClick(list.adapter.getView(position, null, list), position, position.toLong())
            graph.jobs.runAll()
            shadowOf(Looper.getMainLooper()).idle()
            activity.layOutSheet()
            assertWhole(screen, activity.findViewById(R.id.settings_content_title))
            assertWhole(screen, activity.findViewById(R.id.settings_content_hint))
            assertEquals(20, list.count)
            assertTrue("published sources can scroll on $screen", list.canScrollVertically(1))
            assertFittedRows(list)
            assertTrue(list.requestFocusFromTouch())
            list.setSelection(0)
            activity.layOutSheet()
            if (folder == R.string.settings_content_channel_rows) {
                activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT))
                activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_RIGHT))
                activity.layOutSheet()
                assertWhole(screen, activity.findViewById(R.id.settings_content_hint))
                assertFittedRows(list)
                activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT))
                activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_LEFT))
            }
            list.setSelection(list.count - 1)
            activity.layOutSheet()
            assertFittedRows(list)
            activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT))
            activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_LEFT))
            activity.layOutSheet()
        }
        controller.pause().stop().destroy()
    }

    @Test
    fun `the no provider recovery message fits`() {
        access = ContentAccess.UNAVAILABLE
        val controller = start()
        val activity = controller.get()
        activity.list().performItemClick(activity.list().adapter.getView(0, null, activity.list()), 0, 0)
        assertDialogFits(screen, activity)
        controller.pause().stop().destroy()
    }

    @Test
    fun `the permission recovery message fits`() {
        val controller = start()
        val activity = controller.get()
        activity.list().performItemClick(activity.list().adapter.getView(0, null, activity.list()), 0, 0)
        val request = checkNotNull(shadowOf(activity).lastRequestedPermission)
        activity.onRequestPermissionsResult(request.requestCode, request.requestedPermissions, intArrayOf(android.content.pm.PackageManager.PERMISSION_DENIED))
        activity.layOutSheet()
        assertFittedRows(activity.list())
        assertDialogFits(screen, activity)
        controller.pause().stop().destroy()
    }
}
