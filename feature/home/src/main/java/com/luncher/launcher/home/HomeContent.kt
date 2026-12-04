package com.luncher.launcher.home

import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewTreeObserver
import android.widget.LinearLayout
import com.luncher.domain.appearance.TileGeometry
import com.luncher.domain.apps.ArrangedApps
import com.luncher.domain.apps.HomeApp
import com.luncher.domain.apps.ownBanner
import com.luncher.domain.content.ContentAccess
import com.luncher.domain.content.ContentCatalog
import com.luncher.domain.content.ContentPreferences
import com.luncher.domain.content.ContentProgram
import com.luncher.domain.content.ContentRow
import com.luncher.domain.content.contentRows
import com.luncher.domain.content.featuredPrograms
import com.luncher.domain.jobs.JobPriority
import com.luncher.domain.jobs.LatestRequest

/** Optional content only: no work, provider observer or layout change with both opt-ins off. */
internal class HomeContent(
    private val body: HomeBody,
    private val rows: LinearLayout,
    private val settingsEntry: View,
    private val graph: HomeGraph,
    private val openMenu: (ContentProgram) -> Unit,
) {
    private val handler = Handler(Looper.getMainLooper())
    private val featured = HomeFeatured(body.findViewById(R.id.home_featured), body, graph, handler)
    private var request: LatestRequest? = null
    private var started = false
    private var watching = false

    private var resumed = false
    private var preferences = ContentPreferences()
    private var catalog = ContentCatalog()
    private var sources = emptyMap<String, HomeApp>()
    private var excluded = emptySet<String>()
    private var rendered = emptyList<ContentRow>()
    private var renderedSources = emptyMap<String, HomeApp>()
    private var views = emptyList<ContentRowView>()
    private var accent = 0
    private var geometry = TileGeometry()

    /** Source images are shared by package and card dimensions, and only while on screen. */
    private class Placeholder(val app: HomeApp, val width: Int, val height: Int, val image: Bitmap) {
        var needed = true
    }
    private val placeholders = ArrayList<Placeholder>()
    private val rowBounds = Rect()
    private val updateVisible = Runnable { updateArtwork() }
    private val layoutChanged = ViewTreeObserver.OnGlobalLayoutListener { featured.layout(); scheduleArtwork() }
    private val scrollChanged = ViewTreeObserver.OnScrollChangedListener { featured.layout(); scheduleArtwork() }
    private val settingsChanged: () -> Unit = { refresh() }
    private val contentChanged: () -> Unit = { refresh() }

    init {
        body.pageChanged = {
            featured.layout()
            clearArtwork()
            scheduleArtwork()
        }
    }

    fun start() {
        if (started) return
        started = true
        featured.start()
        resumed = false
        graph.contentSettings.addListener(settingsChanged)
        body.viewTreeObserver.addOnGlobalLayoutListener(layoutChanged)
        body.viewTreeObserver.addOnScrollChangedListener(scrollChanged)
        refresh()
    }

    /** A panel can pause home without stopping it; a grant may change while it stays visible. */
    fun resume() {
        if (!started) return
        if (!resumed) {
            resumed = true // onStart already checked: don't repeat it in the first onResume.
            return
        }
        if (watching) graph.tvContent.refresh()
    }

    fun stop() {
        if (!started) return
        started = false
        featured.stop()
        graph.contentSettings.removeListener(settingsChanged)
        unwatch()
        request?.stop()
        handler.removeCallbacks(updateVisible)
        body.viewTreeObserver.removeOnGlobalLayoutListener(layoutChanged)
        body.viewTreeObserver.removeOnScrollChangedListener(scrollChanged)
        clearArtwork()
        // Metadata and focus survive a return; no artwork or queued load does.
    }

    fun apps(arranged: ArrangedApps) {
        val next = arranged.shown.associateBy { it.launchable.packageName }
        val hidden = arranged.hidden.mapTo(HashSet()) { it.launchable.packageName } - next.keys
        if (next == sources && hidden == excluded) return
        sources = next
        excluded = hidden
        if (started) render()
    }

    fun geometry(value: TileGeometry) {
        if (geometry == value) return
        geometry = value
        for (row in views) row.tileGeometry = value
    }

    fun accent(color: Int) {
        accent = color
        body.findViewById<FeaturedContentView>(R.id.home_featured).accent = color
        for (row in views) for (card in row.cards) card.accent(color)
    }

    private fun refresh() {
        if (!started) return
        preferences = graph.contentSettings.read()
        request?.stop()
        if (!preferences.watchNextEnabled && !preferences.channelsEnabled) {
            unwatch()
            catalog = ContentCatalog()
            render()
            return
        }
        val content = graph.tvContent
        if (!watching) {
            watching = true
            content.addListener(contentChanged)
            content.refresh()
            // Refresh must notify: let that notification start the one initial read, whether
            // it arrives inside refresh or is posted to main. Don't load once more here.
            return
        }
        // Permission belongs to the settings screen. Home never opens a permission dialog.
        if (content.access() != ContentAccess.AVAILABLE) {
            catalog = ContentCatalog()
            render()
            return
        }
        // Apply source/type filters immediately; a provider refresh must not keep opted-out cards.
        render()
        val request = request ?: LatestRequest(graph.jobs, JobPriority.CONTENT) { handler.post(it) }.also { request = it }
        request.load({ stopped -> content.read(stopped) }) {
            catalog = it
            render()
        }
    }

    private fun unwatch() {
        if (watching) {
            watching = false
            graph.tvContent.removeListener(contentChanged)
        }
    }

    private fun render() {
        val names = sources.mapValues { it.value.name }
        featured.show(featuredPrograms(catalog, preferences, excluded + body.context.packageName), names)
        val next = contentRows(catalog, preferences, body.context.getString(R.string.home_content_watch_next), names,
            excludedPackages = excluded + body.context.packageName)
        if (next == rendered && (next.isEmpty() || sources == renderedSources)) {
            scheduleArtwork()
            return
        }
        val focused = rows.findFocus() as? ContentCardView
        val oldRow = if (focused == null) null else views.firstOrNull { focused in it.cards }
        val focusedRow = oldRow?.row?.id
        val focusedIndex = if (focused == null) 0 else oldRow?.cards?.indexOf(focused) ?: 0
        handler.removeCallbacks(updateVisible)
        clearArtwork()
        rows.removeAllViews()
        rendered = next
        renderedSources = sources
        views = next.mapIndexed { index, row ->
            ContentRowView(body.context, row, names, graph, handler) { direction, column ->
                when {
                    direction == View.FOCUS_UP && index == 0 -> body.returnToGrid() ?: settingsEntry
                    direction == View.FOCUS_UP -> views.getOrNull(index - 1)?.cardAt(column)
                    direction == View.FOCUS_DOWN -> views.getOrNull(index + 1)?.cardAt(column)
                    else -> null
                }
            }.also { view ->
                view.tileGeometry = geometry
                for (card in view.cards) {
                    card.accent(accent)
                    card.setOnLongClickListener { openMenu(card.program); true }
                }
                rows.addView(view)
            }
        }
        if (focused != null) {
            val row = views.firstOrNull { it.row.id == focusedRow }
            val same = row?.cards?.firstOrNull { it.program.packageName == focused.program.packageName && it.program.id == focused.program.id }
            (same ?: row?.cardAt(focusedIndex) ?: body.returnToGrid() ?: settingsEntry).requestFocus()
        }
        body.requestLayout()
        scheduleArtwork()
    }

    private fun scheduleArtwork() {
        if (!started || views.isEmpty()) return
        handler.removeCallbacks(updateVisible)
        handler.post(updateVisible)
    }

    private fun updateArtwork() {
        if (!started) return
        for (i in placeholders.indices) placeholders[i].needed = false
        for (rowIndex in views.indices) {
            val row = views[rowIndex]
            val visible = !body.gridOpen && row.isShown && row.width > 0 && row.getGlobalVisibleRect(rowBounds)
            val cards = row.cards
            for (cardIndex in cards.indices) {
                val card = cards[cardIndex]
                if (!visible || !card.isOnScreen() || card.artworkWidth <= 0 || card.artworkHeight <= 0) card.clearArtwork()
                else card.showArtwork(placeholder(card))
            }
        }
        for (i in placeholders.size - 1 downTo 0) if (!placeholders[i].needed) placeholders.removeAt(i)
    }

    private fun placeholder(card: ContentCardView): Bitmap? {
        val app = sources[card.program.packageName] ?: return null
        val width = card.artworkWidth
        val height = card.artworkHeight
        // Only a handful of sources are visible. Reuse their records too: no keys/sets made per
        // scroll frame, and no placeholder decoded for each card from the same package.
        for (i in placeholders.indices) {
            val kept = placeholders[i]
            if (kept.app == app && kept.width == width && kept.height == height) {
                kept.needed = true
                return kept.image
            }
        }
        val image = graph.appBanners.render(app, ownBanner(app), width, height)
        placeholders.add(Placeholder(app, width, height, image))
        return image
    }

    private fun clearArtwork() {
        for (rowIndex in views.indices) {
            val cards = views[rowIndex].cards
            for (cardIndex in cards.indices) cards[cardIndex].clearArtwork()
        }
        placeholders.clear()
    }
}
