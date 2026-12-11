package com.luncher.launcher.home

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.ViewTreeObserver
import android.widget.LinearLayout
import com.luncher.domain.appearance.TileGeometry
import com.luncher.domain.apps.ArrangedApps
import com.luncher.domain.apps.HomeApp
import com.luncher.domain.apps.ownBanner
import com.luncher.domain.content.ChannelId
import com.luncher.domain.content.ContentAccess
import com.luncher.domain.content.ContentCatalog
import com.luncher.domain.content.ContentPreferences
import com.luncher.domain.content.ContentProgram
import com.luncher.domain.content.ContentRow
import com.luncher.domain.content.contentArtworkUris
import com.luncher.domain.content.contentRows
import com.luncher.domain.content.featuredPrograms
import com.luncher.domain.content.identity
import com.luncher.domain.content.movedChannel
import com.luncher.domain.content.toggledChannel
import com.luncher.domain.jobs.JobPriority
import com.luncher.domain.jobs.LatestRequest

/** Optional content only: with both opt-ins off, only obsolete cached artwork is cleaned up. */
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
    private var artworkRetention: LatestRequest? = null
    private enum class CatalogState { PENDING, CURRENT, EMPTY }
    private var catalogState = CatalogState.PENDING
    private data class Retention(val catalog: ContentCatalog, val preferences: ContentPreferences, val excluded: Set<String>)
    private var retaining: Retention? = null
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
    private var movingChannel: ChannelId? = null
    val reordering: Boolean get() = movingChannel != null
    private var keyUntilUp = KeyEvent.KEYCODE_UNKNOWN

    /** Source images are shared by package and card dimensions, and only while on screen. */
    private class Placeholder(val app: HomeApp, val width: Int, val height: Int, val image: Bitmap) {
        var needed = true
    }
    private val placeholders = ArrayList<Placeholder>()
    private val rowBounds = Rect()
    private val updateVisible = Runnable { updateArtwork() }
    private var rowPositions: Map<ContentRowView, Float>? = null
    private var rowOffsets: FloatArray? = null
    private val rowSlide = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 200
        addUpdateListener { animation ->
            val offsets = rowOffsets ?: return@addUpdateListener
            val progress = animation.animatedFraction
            for (index in views.indices) views[index].translationY = offsets[index] * (1f - progress)
            body.scrollContentReorder(progress)
        }
        addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                rowOffsets = null
                body.endContentReorder()
                scheduleArtwork()
            }
        })
    }
    private val slideRows = object : ViewTreeObserver.OnPreDrawListener {
        override fun onPreDraw(): Boolean {
            rows.viewTreeObserver.removeOnPreDrawListener(this)
            val positions = rowPositions ?: return true
            rowPositions = null
            rowOffsets = FloatArray(views.size) { index ->
                val row = views[index]
                ((positions[row] ?: row.top.toFloat()) - row.top).also { row.translationY = it }
            }
            rowSlide.start()
            return true
        }
    }
    private val layoutChanged = ViewTreeObserver.OnGlobalLayoutListener { featured.layout(); scheduleArtwork() }
    private val scrollChanged = ViewTreeObserver.OnScrollChangedListener { featured.layout(); scheduleArtwork() }
    private val settingsChanged: () -> Unit = { refresh() }
    private val contentChanged: () -> Unit = { refresh() }

    init {
        body.pageChanged = {
            endReordering()
            finishRowSlides()
            featured.layout()
            clearArtwork()
            scheduleArtwork()
        }
    }

    fun start() {
        if (started) return
        started = true
        // The metadata kept for focus is not a fresh provider snapshot after a return.
        catalogState = CatalogState.PENDING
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
        endReordering()
        finishRowSlides()
        keyUntilUp = KeyEvent.KEYCODE_UNKNOWN
        featured.stop()
        graph.contentSettings.removeListener(settingsChanged)
        unwatch()
        request?.stop()
        cancelArtworkRetention()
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
        finishRowSlides()
        geometry = value
        for (row in views) row.tileGeometry = value
    }

    fun accent(color: Int) {
        accent = color
        body.findViewById<FeaturedContentView>(R.id.home_featured).accent = color
        for (row in views) for (card in row.cards) card.accent(color)
    }

    /** Own the whole press, including the release after a mode change or a removed row. */
    fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == keyUntilUp) {
            if (event.action == KeyEvent.ACTION_UP) keyUntilUp = KeyEvent.KEYCODE_UNKNOWN
            return true
        }
        val moving = movingChannel
        if (moving == null) {
            if (event.keyCode != KeyEvent.KEYCODE_DPAD_LEFT || event.action != KeyEvent.ACTION_DOWN || event.repeatCount != 0) return false
            val row = views.firstOrNull { it.row.channel != null && it.cards.firstOrNull()?.isFocused == true } ?: return false
            movingChannel = row.row.channel
            row.reordering = true
            // A held Left enters once; only a fresh press may hide the channel.
            keyUntilUp = event.keyCode
            return true
        }
        if (views.none { it.row.channel == moving && it.hasFocus() } || body.gridOpen) {
            endReordering()
            return false
        }
        if (event.action != KeyEvent.ACTION_DOWN) return true
        when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                val channels = rendered.mapNotNull { row -> catalog.channels.firstOrNull { it.identity == row.channel } }
                val current = graph.contentSettings.read()
                val next = current.movedChannel(channels, moving, if (event.keyCode == KeyEvent.KEYCODE_DPAD_UP) -1 else 1)
                if (next != current) graph.contentSettings.save(next)
            }
            KeyEvent.KEYCODE_DPAD_LEFT -> if (event.repeatCount == 0) {
                keyUntilUp = event.keyCode
                endReordering()
                graph.contentSettings.save(graph.contentSettings.read().toggledChannel(moving))
            }
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_BACK -> {
                keyUntilUp = event.keyCode
                endReordering()
            }
        }
        return true
    }

    fun endReordering() {
        movingChannel = null
        for (row in views) row.reordering = false
    }

    private fun refresh() {
        if (!started) return
        preferences = graph.contentSettings.read()
        request?.stop()
        if (!preferences.watchNextEnabled && !preferences.channelsEnabled) {
            unwatch()
            catalog = ContentCatalog()
            catalogState = CatalogState.EMPTY
            render()
            return
        }
        val content = graph.tvContent
        if (!watching) {
            catalogState = CatalogState.PENDING
            cancelArtworkRetention()
            featured.show(emptyList(), emptyMap(), loadingCatalog = true)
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
            catalogState = CatalogState.EMPTY
            render()
            return
        }
        if (catalogState == CatalogState.EMPTY) catalogState = CatalogState.PENDING
        // Apply source/type filters immediately; a provider refresh must not keep opted-out cards.
        render()
        val request = request ?: LatestRequest(graph.jobs, JobPriority.CONTENT) { handler.post(it) }.also { request = it }
        request.load({ stopped -> content.read(stopped) }) {
            catalog = it
            catalogState = CatalogState.CURRENT
            render()
        }
    }

    private fun unwatch() {
        if (watching) {
            watching = false
            graph.tvContent.removeListener(contentChanged)
        }
    }

    private fun cancelArtworkRetention() {
        // Retry a cancelled cleanup when its catalog becomes current again, even if equal.
        if (artworkRetention?.stop() == true) retaining = null
    }

    private fun retainArtwork() {
        if (!started) return
        if (catalogState == CatalogState.PENDING) {
            cancelArtworkRetention()
            return
        }
        // Ordering and source labels do not change eligibility. Never use rendered rows,
        // visible cards or Featured's limited candidates as the cache's retained catalog.
        val next = Retention(catalog, preferences.copy(channelOrder = emptyList()), excluded + body.context.packageName)
        if (next == retaining) return
        retaining = next
        val request = artworkRetention ?: LatestRequest(graph.jobs, JobPriority.CONTENT) { handler.post(it) }
            .also { artworkRetention = it }
        request.load({ stopped ->
            if (!stopped()) {
                val uris = contentArtworkUris(next.catalog, next.preferences, next.excluded)
                if (!stopped()) graph.contentArtwork.retain(uris, stopped)
            }
        }) { }
    }

    private fun render() {
        retainArtwork()
        val names = sources.mapValues { it.value.name }
        val loadingCatalog = catalogState == CatalogState.PENDING && (preferences.watchNextEnabled || preferences.channelsEnabled)
        val candidates = if (loadingCatalog) emptyList() else featuredPrograms(catalog, preferences, excluded + body.context.packageName)
        featured.show(candidates, names, loadingCatalog = loadingCatalog)
        val next = contentRows(catalog, preferences, body.context.getString(R.string.home_content_watch_next), names,
            excludedPackages = excluded + body.context.packageName)
        if (next == rendered && (next.isEmpty() || sources == renderedSources)) {
            scheduleArtwork()
            return
        }
        if (reorderRows(next)) return
        finishRowSlides()
        val focused = rows.findFocus() as? ContentCardView
        val oldRow = if (focused == null) null else views.firstOrNull { focused in it.cards }
        val focusedRow = oldRow?.row?.id
        val rowIndex = views.indexOf(oldRow)
        if (movingChannel != null && next.none { it.channel == movingChannel }) endReordering()
        val focusedIndex = if (focused == null) 0 else oldRow?.cards?.indexOf(focused) ?: 0
        handler.removeCallbacks(updateVisible)
        clearArtwork()
        rows.removeAllViews()
        rendered = next
        renderedSources = sources
        views = next.map { row ->
            ContentRowView(body.context, row, names, graph, handler) { direction, column ->
                val index = views.indexOfFirst { it.row.id == row.id }
                when {
                    direction == View.FOCUS_UP && index == 0 -> body.returnToGrid() ?: settingsEntry
                    direction == View.FOCUS_UP -> views.getOrNull(index - 1)?.cardAt(column)
                    direction == View.FOCUS_DOWN -> views.getOrNull(index + 1)?.cardAt(column)
                    else -> null
                }
            }.also { view ->
                view.tileGeometry = geometry
                view.reordering = movingChannel != null && row.channel == movingChannel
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
            val neighbor = views.getOrNull(rowIndex.coerceAtMost(views.lastIndex))?.cardAt(0)
            // Editing belongs to the row's first card, even if a publisher moves another card ahead.
            val held = if (row?.reordering == true) row.cardAt(0) else null
            (held ?: same ?: row?.cardAt(focusedIndex) ?: neighbor ?: body.returnToGrid() ?: settingsEntry).requestFocus()
        }
        body.requestLayout()
        scheduleArtwork()
    }

    /** A saved order changes positions, not cards, focus, loaded images or pending image jobs. */
    private fun reorderRows(next: List<ContentRow>): Boolean {
        if (sources != renderedSources || next.size != views.size) return false
        val ordered = next.map { row -> views.firstOrNull { it.row == row } ?: return false }
        val animate = reordering && rows.isLaidOut
        if (animate) {
            // Include the in-flight translation so a fast second arrow never snaps a row back.
            rowPositions = views.associateWith { it.y }
            rowSlide.cancel()
            rows.viewTreeObserver.removeOnPreDrawListener(slideRows)
            rows.viewTreeObserver.addOnPreDrawListener(slideRows)
        } else finishRowSlides()
        views = ordered
        rendered = next
        // Moving children to the end reorders them without detaching the focused card's window.
        for (row in views) rows.bringChildToFront(row)
        if (animate) body.beginContentReorder()
        body.requestLayout()
        scheduleArtwork()
        return true
    }

    private fun finishRowSlides() {
        rows.viewTreeObserver.removeOnPreDrawListener(slideRows)
        rowPositions = null
        rowSlide.cancel()
        body.endContentReorder()
        for (row in views) row.translationY = 0f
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
