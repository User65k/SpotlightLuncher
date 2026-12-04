package com.luncher.launcher.settings

import android.app.Activity
import android.app.Dialog
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.ListView
import android.widget.TextView
import com.luncher.domain.apps.AppArrangement
import com.luncher.domain.apps.homeApps
import com.luncher.domain.content.ContentAccess
import com.luncher.domain.content.ContentPreferences
import com.luncher.domain.content.WatchNextType
import com.luncher.launcher.ui.DialogButton
import com.luncher.launcher.ui.MessageDialog
import com.luncher.launcher.ui.styleAll
import com.luncher.launcher.ui.stylePanel
import java.util.Locale

/** Optional published TV content, in the settings panel's place. No catalog is loaded here. */
class ContentSourcesActivity : Activity() {

    private val settings by lazy { graph.contentSettings }
    private val content by lazy { graph.tvContent }
    private val installedApps by lazy { graph.installedApps }
    private lateinit var list: ListView
    private val adapter = Rows()
    private var rows: List<Row> = emptyList()
    private var rowHeights: ContentRowHeights? = null
    private var preferences = ContentPreferences()
    private var access = ContentAccess.UNSUPPORTED
    private var started = false
    private var requestingPermission = false
    private var denied = false
    private var dialog: Dialog? = null
    private val theme by lazy {
        ScreenTheme(graph.appearanceSettings) {
            checkNotNull(window).stylePanel(it)
            list.invalidateViews()
        }
    }

    private val settingsChanged: () -> Unit = {
        preferences = settings.read()
        adapter.notifyDataSetChanged()
    }
    // A refresh notifies every listener, including this one: observing must only read, never refresh.
    private val accessChanged: () -> Unit = { readAccess() }
    private val appsChanged: () -> Unit = { readApps() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestingPermission = savedInstanceState?.getBoolean("requestingPermission") ?: false
        denied = savedInstanceState?.getBoolean("denied") ?: false
        setContentView(R.layout.settings_content_activity)
        placeAsSheet(checkNotNull(window), graph.appearanceSettings.read().topBar)
        list = findViewById(R.id.settings_content_rows)
        list.adapter = adapter
        list.setOnItemClickListener { _, _, position, _ -> change(rows[position]) }
        window.stylePanel(theme.roles)
    }

    override fun onStart() {
        super.onStart()
        started = true
        settings.addListener(settingsChanged)
        content.addListener(accessChanged)
        installedApps.addListener(appsChanged)
        preferences = settings.read()
        readAccess()
        readApps()
        theme.start()
        list.requestFocus()
    }

    // Device permissions may change while this panel was paused but never stopped.
    override fun onResume() {
        super.onResume()
        if (started) readAccess()
    }

    override fun onStop() {
        started = false
        settings.removeListener(settingsChanged)
        content.removeListener(accessChanged)
        installedApps.removeListener(appsChanged)
        theme.stop()
        dialog?.dismiss()
        dialog = null
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("requestingPermission", requestingPermission)
        outState.putBoolean("denied", denied)
        super.onSaveInstanceState(outState)
    }

    private fun readAccess() {
        access = if (Build.VERSION.SDK_INT < 26) ContentAccess.UNSUPPORTED else content.access()
        if (access == ContentAccess.AVAILABLE) denied = false
        adapter.notifyDataSetChanged()
    }

    private fun readApps() {
        val selected = rows.getOrNull(list.selectedItemPosition)?.key
        // The domain's device-label order, without home-screen names or hiding. Several launcher
        // activities from one package are one source, represented by its first label in that order.
        val apps = homeApps(installedApps.tvApps(), packageName, AppArrangement.NONE, emptyMap(), Locale.getDefault())
            .byLabel().map { it.app.installed }.distinctBy { it.launchable.packageName }
        rows = buildList {
            add(Row.Access)
            add(Row.WatchNext)
            add(Row.Channels)
            WatchNextType.entries.forEach { add(Row.Type(it)) }
            for (app in apps) add(Row.Source(app.launchable.packageName, app.label, true))
            for (app in apps) add(Row.Source(app.launchable.packageName, app.label, false))
        }
        rowHeights = null
        adapter.notifyDataSetChanged()
        val position = rows.indexOfFirst { it.key == selected }
        if (position >= 0) list.setSelection(position)
    }

    private fun change(row: Row) {
        if (!started) return
        if (row == Row.Access) {
            if (requestingPermission) return
            when (access) {
                ContentAccess.AVAILABLE -> explainAccess(R.string.settings_content_hint, offerRetry = false)
                ContentAccess.UNSUPPORTED -> explainAccess(R.string.settings_content_unsupported, offerRetry = false)
                ContentAccess.PERMISSION_REQUIRED, ContentAccess.UNAVAILABLE -> retryAccess()
            }
            return
        }
        // Preferences can be prepared without access, including on unsupported devices. Only the
        // access action requests permission; reading at input also keeps another screen's changes.
        val stored = settings.read()
        val next = when (row) {
            Row.Access -> stored
            Row.WatchNext -> stored.copy(watchNextEnabled = !stored.watchNextEnabled)
            Row.Channels -> stored.copy(channelsEnabled = !stored.channelsEnabled)
            is Row.Type -> stored.copy(watchNextTypes = stored.watchNextTypes.toggled(row.type))
            is Row.Source -> if (row.watchNext) {
                stored.copy(disabledWatchNextSources = stored.disabledWatchNextSources.toggled(row.packageName))
            } else {
                stored.copy(disabledChannelSources = stored.disabledChannelSources.toggled(row.packageName))
            }
        }
        settings.save(next)
    }

    /** The only path to Android's permission prompt is an explicit OK on Allow or Retry. */
    private fun retryAccess(explainFailure: Boolean = true) {
        if (!started || requestingPermission) return
        if (Build.VERSION.SDK_INT >= 26) content.refresh()
        readAccess()
        when (access) {
            ContentAccess.PERMISSION_REQUIRED -> if (Build.VERSION.SDK_INT >= 26) {
                requestingPermission = true
                adapter.notifyDataSetChanged()
                try {
                    requestPermissions(arrayOf(TV_LISTINGS_PERMISSION), TV_LISTINGS_REQUEST)
                } catch (_: SecurityException) {
                    requestingPermission = false
                    denied = true
                    content.refresh()
                    readAccess()
                    explainAccess(R.string.settings_content_permission_text)
                }
            }
            ContentAccess.UNAVAILABLE -> if (explainFailure) explainAccess(R.string.settings_content_unavailable_text)
            ContentAccess.AVAILABLE, ContentAccess.UNSUPPORTED -> Unit
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        if (Build.VERSION.SDK_INT >= 23) super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != TV_LISTINGS_REQUEST) return
        requestingPermission = false
        val index = permissions.indexOf(TV_LISTINGS_PERMISSION)
        denied = grantResults.getOrNull(index) != PackageManager.PERMISSION_GRANTED
        // Complete the explicit request for other started screens too (the home screen behind
        // this sheet). A stopped panel has no listener and does no UI work below.
        if (Build.VERSION.SDK_INT >= 26) content.refresh()
        if (!started) return
        readAccess()
        when (access) {
            ContentAccess.PERMISSION_REQUIRED -> explainAccess(R.string.settings_content_permission_text)
            ContentAccess.UNAVAILABLE -> explainAccess(R.string.settings_content_unavailable_text)
            ContentAccess.AVAILABLE, ContentAccess.UNSUPPORTED -> Unit
        }
    }

    private fun explainAccess(text: Int, offerRetry: Boolean = true) {
        dialog?.dismiss()
        val buttons = if (offerRetry) listOf(
            DialogButton(getString(R.string.settings_pictures_cancel), DialogButton.Kind.TONAL) {},
            DialogButton(getString(R.string.settings_content_retry), DialogButton.Kind.FILLED) { retryAccess(explainFailure = false) },
        ) else listOf(DialogButton(getString(R.string.settings_pictures_ok), DialogButton.Kind.TONAL) {})
        dialog = MessageDialog(
            this, theme.roles, getString(R.string.settings_content_listings), getString(text), buttons,
        ).apply { show() }
    }

    private fun title(row: Row): String = when (row) {
        Row.Access -> getString(R.string.settings_content_listings)
        Row.WatchNext -> getString(R.string.settings_content_watch_next)
        Row.Channels -> getString(R.string.settings_content_channels)
        is Row.Source -> row.label
        is Row.Type -> getString(when (row.type) {
            WatchNextType.CONTINUE -> R.string.settings_content_continue
            WatchNextType.NEXT -> R.string.settings_content_next
            WatchNextType.NEW -> R.string.settings_content_new
            WatchNextType.WATCHLIST -> R.string.settings_content_watchlist
        })
    }

    private fun detail(row: Row): Int = when (row) {
        Row.Access -> when (access) {
            ContentAccess.UNSUPPORTED -> R.string.settings_content_unsupported
            ContentAccess.PERMISSION_REQUIRED -> if (denied) R.string.settings_content_denied else R.string.settings_content_permission
            ContentAccess.AVAILABLE -> R.string.settings_content_available
            ContentAccess.UNAVAILABLE -> R.string.settings_content_unavailable
        }
        Row.WatchNext, Row.Channels -> R.string.settings_content_show
        is Row.Type -> R.string.settings_content_watch_next
        is Row.Source -> if (row.watchNext) R.string.settings_content_watch_next else R.string.settings_content_channels
    }

    private fun checked(row: Row): Boolean = when (row) {
        Row.Access -> false
        Row.WatchNext -> preferences.watchNextEnabled
        Row.Channels -> preferences.channelsEnabled
        is Row.Type -> row.type in preferences.watchNextTypes
        is Row.Source -> row.packageName !in (if (row.watchNext) preferences.disabledWatchNextSources else preferences.disabledChannelSources)
    }

    private inner class Rows : BaseAdapter() {
        override fun getCount() = rows.size
        override fun getItem(position: Int) = rows[position]
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val view = convertView ?: layoutInflater.inflate(R.layout.settings_content_row, parent, false)
            val heights = rowHeights ?: ContentRowHeights(view, rows.map { title(it) }.distinct(), list.dividerHeight)
                .also { rowHeights = it }
            heights.apply(view)
            val row = rows[position]
            view.findViewById<TextView>(R.id.settings_content_label).text = title(row)
            view.findViewById<TextView>(R.id.settings_content_detail).setText(detail(row))
            view.findViewById<TextView>(R.id.settings_content_value).apply {
                visibility = if (row == Row.Access && access != ContentAccess.PERMISSION_REQUIRED && access != ContentAccess.UNAVAILABLE) View.GONE else View.VISIBLE
                setText(if (row == Row.Access) {
                    if (access == ContentAccess.PERMISSION_REQUIRED) R.string.settings_content_allow else R.string.settings_content_retry
                } else if (checked(row)) R.string.settings_appearance_on else R.string.settings_appearance_off)
            }
            view.styleAll(theme.roles)
            return view
        }
    }

    private sealed interface Row {
        val key: String
        data object Access : Row { override val key = "access" }
        data object WatchNext : Row { override val key = "watch_next" }
        data object Channels : Row { override val key = "channels" }
        data class Type(val type: WatchNextType) : Row { override val key = "type:$type" }
        data class Source(val packageName: String, val label: String, val watchNext: Boolean) : Row {
            override val key = "source:$watchNext:$packageName"
        }
    }

    private companion object {
        const val TV_LISTINGS_PERMISSION = "android.permission.READ_TV_LISTINGS"
        const val TV_LISTINGS_REQUEST = 1
    }
}

private fun <T> Set<T>.toggled(value: T): Set<T> = if (value in this) this - value else this + value
