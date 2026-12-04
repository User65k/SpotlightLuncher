package com.luncher.launcher.settings

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Dialog
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.ListView
import android.widget.LinearLayout
import android.widget.TextView
import android.window.OnBackInvokedDispatcher
import com.luncher.domain.content.ChannelId
import com.luncher.domain.content.ContentAccess
import com.luncher.domain.content.ContentCatalog
import com.luncher.domain.content.ContentChannel
import com.luncher.domain.content.ContentPreferences
import com.luncher.domain.content.WatchNextType
import com.luncher.domain.content.channelEnabled
import com.luncher.domain.content.channelSources
import com.luncher.domain.content.contentSourceNames
import com.luncher.domain.content.identity
import com.luncher.domain.content.movedChannel
import com.luncher.domain.content.toggledChannel
import com.luncher.domain.content.watchNextSources
import com.luncher.domain.jobs.JobPriority
import com.luncher.domain.jobs.LatestRequest
import com.luncher.launcher.ui.DialogButton
import com.luncher.launcher.ui.MessageDialog
import com.luncher.launcher.ui.styleAll
import com.luncher.launcher.ui.stylePanel
import java.util.Locale

/** Optional published TV content, with catalog-backed source submenus in the same side sheet. */
class ContentSourcesActivity : Activity() {

    private val settings by lazy { graph.contentSettings }
    private val content by lazy { graph.tvContent }
    private val installedApps by lazy { graph.installedApps }
    private lateinit var list: ContentSourcesList
    private val adapter = Rows()
    private var rows: List<Row> = emptyList()
    private var rowHeights: ContentRowHeights? = null
    private var preferences = ContentPreferences()
    private var page = Page.ROOT
    private var moving: ChannelId? = null
    private var catalog = ContentCatalog()
    private var sourceNames: Map<String, String> = emptyMap()
    private var loading = false
    private var request: LatestRequest? = null
    private val handler = Handler(Looper.getMainLooper())
    private var access = ContentAccess.UNSUPPORTED
    private var started = false
    private var requestingPermission = false
    private var denied = false
    private var dialog: Dialog? = null
    private val theme by lazy {
        ScreenTheme(graph.appearanceSettings) {
            checkNotNull(window).stylePanel(it)
            list.style(it)
            list.invalidateViews()
        }
    }

    private val settingsChanged: () -> Unit = {
        preferences = settings.read()
        showRows()
    }
    // A refresh notifies every listener, including this one: observing must only read, never refresh.
    private val accessChanged: () -> Unit = { readAccess(); loadCatalog() }
    private val appsChanged: () -> Unit = { readApps() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestingPermission = savedInstanceState?.getBoolean("requestingPermission") ?: false
        denied = savedInstanceState?.getBoolean("denied") ?: false
        page = Page.entries.firstOrNull { it.name == savedInstanceState?.getString("page") } ?: Page.ROOT
        setContentView(R.layout.settings_content_activity)
        placeAsSheet(checkNotNull(window), graph.appearanceSettings.read().topBar)
        list = findViewById(R.id.settings_content_rows)
        list.adapter = adapter
        list.setOnItemClickListener { _, _, position, _ -> change(rows[position]) }
        window.stylePanel(theme.roles)
        list.style(theme.roles)
        // Android 16 sends Back here instead of onBackPressed for apps targeting it.
        if (Build.VERSION.SDK_INT >= 36) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) { back() }
        }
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
        loadCatalog()
        theme.start()
        list.requestFocus()
    }

    // Device permissions may change while this panel was paused but never stopped.
    override fun onResume() {
        super.onResume()
        if (started) {
            val previous = access
            readAccess()
            if (previous != access) loadCatalog()
        }
    }

    override fun onStop() {
        started = false
        settings.removeListener(settingsChanged)
        content.removeListener(accessChanged)
        installedApps.removeListener(appsChanged)
        theme.stop()
        request?.stop()
        loading = false
        moving = null
        dialog?.dismiss()
        dialog = null
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("requestingPermission", requestingPermission)
        outState.putBoolean("denied", denied)
        outState.putString("page", page.name)
        super.onSaveInstanceState(outState)
    }

    private fun readAccess() {
        access = if (Build.VERSION.SDK_INT < 26) ContentAccess.UNSUPPORTED else content.access()
        if (access == ContentAccess.AVAILABLE) denied = false
        showRows()
    }

    private fun readApps() {
        sourceNames = contentSourceNames(installedApps.tvApps(), packageName, Locale.getDefault())
        showRows()
    }

    private fun channels(): List<ContentChannel> = channelSources(catalog, preferences, sourceNames, packageName)

    private fun loadCatalog() {
        request?.stop()
        if (!started || page == Page.ROOT) return
        if (access != ContentAccess.AVAILABLE) {
            loading = false
            catalog = ContentCatalog()
            showRows()
            return
        }
        loading = true
        showRows()
        val load = request ?: LatestRequest(graph.jobs, JobPriority.CONTENT) { handler.post(it) }.also { request = it }
        load.load({ stopped -> content.read(stopped) }) {
            catalog = it
            loading = false
            // A provider read can discover lost access. Observing that never refreshes the port.
            readAccess()
            showRows()
        }
    }

    private fun showRows(selected: String? = rows.getOrNull(list.selectedItemPosition)?.key) {
        val pageRows: List<Row> = when (page) {
            Page.ROOT -> buildList<Row> {
                add(Row.Access)
                add(Row.Channels)
                add(Row.Folder(Page.CHANNELS))
                add(Row.WatchNext)
                WatchNextType.entries.forEach { add(Row.Type(it)) }
                add(Row.Folder(Page.WATCH_NEXT))
            }
            Page.WATCH_NEXT -> watchNextSources(catalog, sourceNames, packageName, Locale.getDefault())
                .map { Row.Source(it.packageName, it.label) }
            Page.CHANNELS -> channels().map { Row.Channel(it) }
        }
        rows = pageRows.ifEmpty { listOf(Row.Empty) }
        if (!preferences.channelsEnabled || rows.none { it is Row.Channel && it.channel.identity == moving }) moving = null
        list.showSections = page == Page.ROOT
        findViewById<TextView>(R.id.settings_content_title).setText(when (page) {
            Page.ROOT -> R.string.settings_content
            Page.WATCH_NEXT -> R.string.settings_content_watch_next_sources
            Page.CHANNELS -> R.string.settings_content_channel_rows
        })
        findViewById<TextView>(R.id.settings_content_hint).setText(when {
            moving != null -> R.string.settings_content_moving_hint
            page == Page.CHANNELS -> R.string.settings_content_channels_hint
            else -> R.string.settings_content_hint
        })
        rowHeights = null
        adapter.notifyDataSetChanged()
        val key = moving?.let { "channel:${it.packageName}:${it.id}" } ?: selected
        val position = rows.indexOfFirst { it.key == key }
        val from = position.coerceAtLeast(0)
        val selection = (from until rows.size).firstOrNull { enabled(rows[it]) }
            ?: (from - 1 downTo 0).firstOrNull { enabled(rows[it]) }
            ?: ListView.INVALID_POSITION
        if (moving != null) list.selectMoved(selection) else list.setSelection(selection)
    }

    private fun open(page: Page) {
        this.page = page
        moving = null
        showRows()
        loadCatalog()
    }

    // Matches the editors: legacy Back up to API 35, the callback above from API 36 on.
    @SuppressLint("GestureBackNavigation")
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = back()

    private fun back() {
        when {
            moving != null -> {
                val selected = checkNotNull(moving)
                moving = null
                showRows("channel:${selected.packageName}:${selected.id}")
            }
            page != Page.ROOT -> {
                val folder = Row.Folder(page).key
                request?.stop()
                page = Page.ROOT
                showRows(folder)
            }
            else -> finish()
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (!started || dialog?.isShowing == true) return super.dispatchKeyEvent(event)
        val key = event.keyCode
        val channel = moving
        val horizontal = key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_DPAD_RIGHT
        val vertical = key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN
        if (channel != null && (horizontal || vertical || key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER)) {
            if (event.action == KeyEvent.ACTION_DOWN) {
                when (key) {
                    KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                        preferences = settings.read()
                        settings.save(preferences.movedChannel(channels(), channel, if (key == KeyEvent.KEYCODE_DPAD_UP) -1 else 1))
                    }
                    KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> back()
                }
            }
            return true
        }
        if (horizontal) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                if (key == KeyEvent.KEYCODE_DPAD_LEFT && page != Page.ROOT) back()
                else if (key == KeyEvent.KEYCODE_DPAD_RIGHT) {
                    when (val row = rows.getOrNull(list.selectedItemPosition)) {
                        is Row.Folder -> if (enabled(row, settings.read())) open(row.page)
                        is Row.Channel -> if (enabled(row, settings.read())) { moving = row.channel.identity; showRows() }
                        else -> Unit
                    }
                }
            }
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    private fun change(row: Row) {
        if (!started) return
        val stored = settings.read()
        if (!enabled(row, stored)) return
        if (row is Row.Folder) { open(row.page); return }
        if (row == Row.Empty) return
        if (row == Row.Access) {
            if (requestingPermission) return
            when (access) {
                ContentAccess.AVAILABLE -> Unit
                ContentAccess.UNSUPPORTED -> explainAccess(R.string.settings_content_unsupported, offerRetry = false)
                ContentAccess.PERMISSION_REQUIRED, ContentAccess.UNAVAILABLE -> retryAccess()
            }
            return
        }
        // Masters can be prepared without access. Only the access action requests permission;
        // reading at input also keeps another screen's changes.
        val next = when (row) {
            Row.Access -> stored
            Row.WatchNext -> stored.copy(watchNextEnabled = !stored.watchNextEnabled)
            Row.Channels -> stored.copy(channelsEnabled = !stored.channelsEnabled)
            is Row.Type -> stored.copy(watchNextTypes = stored.watchNextTypes.toggled(row.type))
            is Row.Source -> stored.copy(disabledWatchNextSources = stored.disabledWatchNextSources.toggled(row.packageName))
            is Row.Channel -> stored.toggledChannel(row.channel.identity)
            is Row.Folder, Row.Empty -> stored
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
        is Row.Channel -> row.channel.title.ifBlank { sourceNames[row.channel.packageName] ?: row.channel.packageName }
        is Row.Folder -> getString(if (row.page == Page.WATCH_NEXT) R.string.settings_content_watch_next_sources else R.string.settings_content_channel_rows)
        Row.Empty -> getString(if (loading) R.string.settings_content_loading else R.string.settings_content_no_sources)
        is Row.Type -> getString(when (row.type) {
            WatchNextType.CONTINUE -> R.string.settings_content_continue
            WatchNextType.NEXT -> R.string.settings_content_next
            WatchNextType.NEW -> R.string.settings_content_new
            WatchNextType.WATCHLIST -> R.string.settings_content_watchlist
        })
    }

    private fun detail(row: Row): String = when (row) {
        is Row.Channel -> sourceNames[row.channel.packageName] ?: row.channel.packageName
        else -> getString(detailLabel(row))
    }

    private fun detailLabel(row: Row): Int = when (row) {
        Row.Access, Row.Empty -> when (access) {
            ContentAccess.UNSUPPORTED -> R.string.settings_content_unsupported
            ContentAccess.PERMISSION_REQUIRED -> if (denied) R.string.settings_content_denied else R.string.settings_content_permission
            ContentAccess.AVAILABLE -> R.string.settings_content_available
            ContentAccess.UNAVAILABLE -> R.string.settings_content_unavailable
        }
        Row.WatchNext, Row.Channels -> R.string.settings_content_show
        is Row.Type -> R.string.settings_content_watch_next
        is Row.Source -> R.string.settings_content_watch_next
        is Row.Folder -> R.string.settings_content_sources
        is Row.Channel -> R.string.settings_content_channels
    }

    private fun checked(row: Row): Boolean = when (row) {
        Row.Access -> false
        Row.WatchNext -> preferences.watchNextEnabled
        Row.Channels -> preferences.channelsEnabled
        is Row.Type -> row.type in preferences.watchNextTypes
        is Row.Source -> row.packageName !in preferences.disabledWatchNextSources
        is Row.Channel -> preferences.channelEnabled(row.channel.identity)
        is Row.Folder, Row.Empty -> false
    }

    private fun enabled(row: Row, stored: ContentPreferences = preferences): Boolean = when (row) {
        Row.Access -> access != ContentAccess.AVAILABLE
        Row.WatchNext, Row.Channels -> true
        is Row.Type, is Row.Source -> stored.watchNextEnabled
        is Row.Channel -> stored.channelsEnabled
        is Row.Folder -> if (row.page == Page.CHANNELS) stored.channelsEnabled else stored.watchNextEnabled
        Row.Empty -> false
    }

    private inner class Rows : BaseAdapter() {
        override fun areAllItemsEnabled() = false
        override fun isEnabled(position: Int) = enabled(rows[position])
        override fun getCount() = rows.size
        override fun getItem(position: Int) = rows[position]
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val view = convertView ?: layoutInflater.inflate(R.layout.settings_content_row, parent, false)
            val heights = rowHeights ?: ContentRowHeights(view, rows.map { title(it) }.distinct(), list.dividerHeight, rows.map { detail(it) })
                .also { rowHeights = it }
            heights.apply(view)
            val row = rows[position]
            val enabled = enabled(row)
            view.isEnabled = enabled
            val textAlpha = if (enabled) 1f else DISABLED_ALPHA
            val accessStatus = row == Row.Access && access != ContentAccess.UNSUPPORTED
            val label = view.findViewById<TextView>(R.id.settings_content_label)
            label.text = title(row)
            label.alpha = textAlpha
            // Status replaces the supporting line, rather than squeezing the title beside a
            // long translated badge. Keep one row height and reset this when a row is recycled.
            (view as LinearLayout).orientation = if (accessStatus) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            (label.parent as View).layoutParams = (label.parent as View).layoutParams.let {
                (it as LinearLayout.LayoutParams).apply {
                    width = if (accessStatus) ViewGroup.LayoutParams.MATCH_PARENT else 0
                    weight = if (accessStatus) 0f else 1f
                }
            }
            view.findViewById<TextView>(R.id.settings_content_detail).apply {
                text = detail(row)
                alpha = textAlpha
                visibility = if (accessStatus) View.GONE else View.VISIBLE
            }
            view.findViewById<Chip>(R.id.settings_content_value).apply {
                (layoutParams as LinearLayout.LayoutParams).marginStart = if (accessStatus) 0
                    else resources.getDimensionPixelSize(R.dimen.settings_appearance_value_gap)
                alpha = if (row == Row.Access) 1f else textAlpha
                status = if (row != Row.Access) null else when (access) {
                    ContentAccess.PERMISSION_REQUIRED -> Chip.Status.NOT_GRANTED
                    ContentAccess.AVAILABLE -> Chip.Status.ALLOWED
                    else -> null
                }
                visibility = if (row == Row.Empty || (row == Row.Access && access == ContentAccess.UNSUPPORTED)) View.GONE else View.VISIBLE
                setText(if (row is Row.Folder) R.string.settings_content_open
                else if (row is Row.Channel && row.channel.identity == moving) R.string.settings_content_move
                else if (row == Row.Access) {
                    when (access) {
                        ContentAccess.PERMISSION_REQUIRED -> R.string.settings_content_denied
                        ContentAccess.AVAILABLE -> R.string.settings_content_allowed
                        else -> R.string.settings_content_retry
                    }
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
        data class Source(val packageName: String, val label: String) : Row {
            override val key = "source:$packageName"
        }
        data class Channel(val channel: ContentChannel) : Row {
            override val key = "channel:${channel.packageName}:${channel.id}"
        }
        data class Folder(val page: Page) : Row { override val key = "folder:$page" }
        data object Empty : Row { override val key = "empty" }
    }

    private enum class Page { ROOT, WATCH_NEXT, CHANNELS }

    private companion object {
        const val TV_LISTINGS_PERMISSION = "android.permission.READ_TV_LISTINGS"
        const val TV_LISTINGS_REQUEST = 1
        const val DISABLED_ALPHA = 0.38f
    }
}

private fun <T> Set<T>.toggled(value: T): Set<T> = if (value in this) this - value else this + value
