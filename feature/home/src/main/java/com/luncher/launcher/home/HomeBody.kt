package com.luncher.launcher.home

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Scroller
import android.widget.TextView
import com.luncher.domain.apps.LaunchableApp
import com.luncher.domain.appearance.TileGeometry
import com.luncher.domain.layout.TileLayouts
import kotlin.math.roundToInt

/**
 * Favorites share the first viewport with a loading or ready Featured header; content follows below it.
 * The app grid is a separate horizontal page with the whole viewport, under the fixed top bar.
 * Only the active page participates in focus search, even while both pages are sliding.
 */
internal class HomeBody(context: Context, attrs: AttributeSet?) : ViewGroup(context, attrs) {
    private val scroller = Scroller(context)
    private val slide = Scroller(context)
    private lateinit var featured: FeaturedContentView
    private lateinit var tiles: AppTilesView
    private lateinit var favorites: AppTilesView
    private lateinit var appsEntry: TextView
    private lateinit var rows: LinearLayout
    private var artwork: View? = null
    private var gridFocus: LaunchableApp? = null
    private var gridIndex = -1
    private var gridEntry = false
    private var featuredFocus: LaunchableApp? = null
    private var featuredIndex = 0
    private var featuredEntry = false
    private var returnApp: LaunchableApp? = null
    private var returnIndex = 0
    private var returnEntry = false
    private var slideSide = -1
    private var pageOffset = 0
    private var sliding = false
    private var entryLayoutWidth = -1
    private var entryGeometry: TileGeometry? = null
    private var entryWidth = 0
    private var entryHeight = 0
    private val entryRest = GradientDrawable().apply { setColor(Color.rgb(48, 48, 48)) }
    private val entryFocused = GradientDrawable().apply { setColor(Color.rgb(48, 48, 48)) }

    private var showingGrid = false
    val gridOpen: Boolean get() = showingGrid

    private val activeTiles: AppTilesView get() = if (gridOpen) tiles else favorites
    val contentHasFocus: Boolean get() = !gridOpen && (rows.hasFocus() || featured.hasFocus())
    var scrolled: ((Int) -> Unit)? = null
    var pageChanged: (() -> Unit)? = null
    private var contentReorder = false
    private var reorderFrom = 0
    private var reorderTo = 0

    /** Rows and viewport share one animation clock, including after an image requests layout. */
    fun beginContentReorder() {
        scroller.forceFinished(true)
        contentReorder = true
        reorderFrom = scrollY
        reorderTo = scrollY
    }

    fun scrollContentReorder(progress: Float) {
        if (contentReorder) scrollTo(0, reorderFrom + ((reorderTo - reorderFrom) * progress).roundToInt())
    }

    fun endContentReorder() {
        contentReorder = false
    }

    override fun onFinishInflate() {
        super.onFinishInflate()
        featured = findViewById(R.id.home_featured)
        tiles = findViewById(R.id.home_apps)
        favorites = findViewById(R.id.home_favorites)
        appsEntry = findViewById(R.id.home_apps_entry)
        rows = findViewById(R.id.home_content_rows)
        favorites.favoriteRows = 0 to 0
        favorites.aboveGrid = ::aboveGrid
        favorites.belowGrid = ::leaveGrid
        tiles.sideExit = { _, direction -> closeGrid(direction) }
        appsEntry.background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), entryFocused)
            addState(intArrayOf(), entryRest)
        }
        favoritesChanged()
        setPageFocus()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        artwork = rootView.findViewById(R.id.home_featured_artwork)
        (artwork as? FeaturedArtworkView)?.let(featured::placeArtworkIn)
        featured.scrollArtwork(scrollY)
        translatePages()
        pageVisibility()
    }

    /** Open from either horizontal edge, retaining the favorite's identity and nearest index. */
    fun openGrid(from: View?, direction: Int = FOCUS_LEFT): View? {
        if (gridOpen) return tiles.focusedChild ?: tiles.getChildAt(0)
        val departed = from ?: findFocus()
        returnEntry = departed === appsEntry || favorites.childCount == 0
        returnApp = (departed as? AppTileView)?.app?.launchable
        returnIndex = favorites.indexOfChild(departed).coerceAtLeast(0)
        if (!sliding) slideSide = if (direction == FOCUS_RIGHT) 1 else -1
        showingGrid = true
        pageChanged?.invoke()
        scroller.forceFinished(true)
        scrollTo(0, 0)
        setPageFocus()
        startSlide(-slideSide * width)
        requestLayout()
        val target = tiles.edgeOfRow(favorites.rowOf(departed), if (direction == FOCUS_LEFT) FOCUS_RIGHT else FOCUS_LEFT)
            ?: rootView.findViewById(R.id.home_settings)
        target.requestFocus()
        return target
    }

    /** Back or a horizontal edge restores the departed favorite, its neighbor, or the Apps entry. */
    fun closeGrid(direction: Int = 0): View? {
        if (!gridOpen) return favoriteReturn()
        // At rest either edge can return. During a slide, reverse it without moving either page abruptly.
        if (!sliding && (direction == FOCUS_LEFT || direction == FOCUS_RIGHT)) {
            slideSide = if (direction == FOCUS_LEFT) 1 else -1
            pageOffset = -slideSide * width
        }
        showingGrid = false
        pageChanged?.invoke()
        setPageFocus()
        startSlide(0)
        requestLayout()
        val target = favoriteReturn() ?: rootView.findViewById<View>(R.id.home_settings)
        target?.requestFocus()
        return target
    }

    /** Home always returns to the startup surface; Back keeps its separate departed favorite. */
    fun showStart() {
        closeGrid()
        (favorites.getChildAt(0) ?: appsEntry).requestFocus()
        scroller.forceFinished(true)
        scrollTo(0, 0)
    }

    private fun favoriteReturn(): View? = if (returnEntry && favorites.childCount == 0) appsEntry
        else findTile(favorites, returnApp, returnIndex) ?: appsEntry

    /** Called after the activity reconciles favorite children; no placeholder is an app tile. */
    fun favoritesChanged() {
        val entryHadFocus = appsEntry.hasFocus()
        pageVisibility()
        if (!gridOpen && entryHadFocus && favorites.childCount > 0) favorites.getChildAt(0).requestFocus()
        requestLayout()
    }

    private fun setPageFocus() {
        tiles.descendantFocusability = if (gridOpen) FOCUS_AFTER_DESCENDANTS else FOCUS_BLOCK_DESCENDANTS
        favorites.descendantFocusability = if (gridOpen) FOCUS_BLOCK_DESCENDANTS else FOCUS_AFTER_DESCENDANTS
        rows.descendantFocusability = if (gridOpen) FOCUS_BLOCK_DESCENDANTS else FOCUS_AFTER_DESCENDANTS
        appsEntry.isFocusable = !gridOpen
        appsEntry.isFocusableInTouchMode = !gridOpen
        tiles.importantForAccessibility = if (gridOpen) IMPORTANT_FOR_ACCESSIBILITY_AUTO else IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        favorites.importantForAccessibility = if (gridOpen) IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS else IMPORTANT_FOR_ACCESSIBILITY_AUTO
        rows.importantForAccessibility = favorites.importantForAccessibility
    }

    override fun addFocusables(views: ArrayList<View>, direction: Int, focusableMode: Int) {
        if (gridOpen) tiles.addFocusables(views, direction, focusableMode)
        else {
            featured.addFocusables(views, direction, focusableMode)
            favorites.addFocusables(views, direction, focusableMode)
            appsEntry.addFocusables(views, direction, focusableMode)
            rows.addFocusables(views, direction, focusableMode)
        }
    }

    /** The app from which Down left the active tiles, or its nearest surviving neighbor. */
    fun returnToGrid(): View? {
        if (!gridOpen && gridEntry && favorites.childCount == 0) return appsEntry
        return findTile(activeTiles, gridFocus, gridIndex) ?: if (!gridOpen) appsEntry else null
    }

    private fun findTile(inTiles: AppTilesView, app: LaunchableApp?, index: Int): View? {
        for (i in 0 until inTiles.childCount) {
            val tile = inTiles.getChildAt(i) as? AppTileView
            if (tile != null && tile.app.launchable == app) return tile
        }
        return inTiles.getChildAt(index.coerceIn(0, (inTiles.childCount - 1).coerceAtLeast(0)))
    }

    fun leaveGrid(from: View): View? {
        if (gridOpen || (from as? AppTileView)?.held == true) return null
        val first = firstCard() ?: return null
        gridFocus = (from as? AppTileView)?.app?.launchable
        gridIndex = activeTiles.indexOfChild(from)
        gridEntry = from === appsEntry
        return first
    }

    /** Up reaches Featured only on the favorites page, never while holding an app. */
    fun aboveGrid(from: View): View? {
        if (gridOpen || (from as? AppTileView)?.held == true || !featured.isShown || !featured.isFocusable) return null
        featuredFocus = (from as? AppTileView)?.app?.launchable
        featuredIndex = activeTiles.indexOfChild(from).coerceAtLeast(0)
        featuredEntry = from === appsEntry
        return featured
    }

    override fun focusSearch(focused: View, direction: Int): View? {
        if (!gridOpen && focused === featured && direction == FOCUS_UP) return rootView.findViewById(R.id.home_settings)
        if (!gridOpen && focused === featured && direction == FOCUS_DOWN) {
            if (featuredEntry && favorites.childCount == 0) return appsEntry
            return findTile(favorites, featuredFocus, featuredIndex) ?: appsEntry
        }
        if (!gridOpen && focused === appsEntry) {
            return when (direction) {
                FOCUS_UP -> aboveGrid(focused) ?: rootView.findViewById(R.id.home_settings)
                FOCUS_DOWN -> leaveGrid(focused) ?: focused
                FOCUS_LEFT, FOCUS_RIGHT -> openGrid(focused, direction)
                else -> super.focusSearch(focused, direction)
            }
        }
        return super.focusSearch(focused, direction)
    }

    private fun firstCard(): View? = (rows.getChildAt(0) as? ContentRowView)?.cardAt(0)

    /** Down from the bar must reach the active app page, not a nearby content card. */
    fun belowTopBar(proposed: View?): View? {
        if (activeTiles.childCount == 0) return if (gridOpen) rootView.findViewById(R.id.home_settings) else appsEntry
        return if (proposed?.parent === activeTiles) proposed else activeTiles.getChildAt(0)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        pageVisibility()
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = MeasureSpec.getSize(heightMeasureSpec)
        if (featured.visibility != GONE) featured.measure(exact(width), MeasureSpec.makeMeasureSpec(height, MeasureSpec.AT_MOST))
        val headerHeight = if (featured.visibility == GONE) 0 else featured.headerHeight
        favorites.measure(exact(width), exact((height - headerHeight).coerceAtLeast(0)))
        tiles.measure(exact(width), exact(height))
        val availableWidth = (width - favorites.paddingLeft - favorites.paddingRight).coerceAtLeast(0)
        if (availableWidth != entryLayoutWidth || favorites.tileGeometry != entryGeometry) {
            val size = TileLayouts(favorites.tileGeometry, resources.displayMetrics.density).tileSize(availableWidth)
            entryWidth = size.width
            entryHeight = size.height
            entryLayoutWidth = availableWidth
            entryGeometry = favorites.tileGeometry
        }
        appsEntry.measure(exact(entryWidth), exact(entryHeight))
        // TextView centers the text alone, but pins its top drawable to the padding.
        // Fit both into a centered block, rather than leaving the icon at the tile's top edge.
        val entryContentHeight = appsEntry.layout.height + appsEntry.compoundPaddingTop - appsEntry.paddingTop
        val entryPadding = ((entryHeight - entryContentHeight) / 2).coerceAtLeast(0)
        if (appsEntry.paddingTop != entryPadding || appsEntry.paddingBottom != entryPadding) {
            appsEntry.setPadding(appsEntry.paddingLeft, entryPadding, appsEntry.paddingRight, entryPadding)
            appsEntry.measure(exact(entryWidth), exact(entryHeight))
        }
        val radius = favorites.paints.cornerRadius(entryHeight)
        entryRest.cornerRadius = radius
        entryFocused.cornerRadius = radius
        entryFocused.setStroke((2f * resources.displayMetrics.density).toInt(), favorites.accent)
        rows.measure(exact(width), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        setMeasuredDimension(width, height)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val headerHeight = if (featured.visibility == GONE) 0 else featured.headerHeight
        featured.layout(0, 0, width, if (headerHeight == 0) 0 else height)
        favorites.layout(0, headerHeight, width, height)
        tiles.layout(0, 0, width, height)
        val entryLeft = favorites.paddingLeft
        val entryTop = headerHeight + favorites.paddingTop
        appsEntry.layout(entryLeft, entryTop, entryLeft + appsEntry.measuredWidth, entryTop + appsEntry.measuredHeight)
        rows.layout(0, height, width, height + rows.measuredHeight)
        if (!sliding) pageOffset = if (gridOpen) -slideSide * width else 0
        translatePages()
        scroller.forceFinished(true)
        val focused = findFocus()
        if (focused != null && contentReorder) reorderTo = focusScroll(focused, reorderTo) ?: reorderTo
        else if (focused != null) showFocus(focused, animate = false)
        else scrollTo(0, if (gridOpen) 0 else scrollY.coerceIn(0, rows.measuredHeight))
    }

    private fun exact(size: Int) = MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY)

    private fun startSlide(target: Int) {
        slide.forceFinished(true)
        slide.startScroll(pageOffset, 0, target - pageOffset, 0, SLIDE_DURATION_MS)
        sliding = true
        pageVisibility()
        translatePages()
        postInvalidateOnAnimation()
    }

    private fun translatePages() {
        favorites.translationX = pageOffset.toFloat()
        featured.translationX = pageOffset.toFloat()
        appsEntry.translationX = pageOffset.toFloat()
        rows.translationX = pageOffset.toFloat()
        tiles.translationX = (pageOffset + slideSide * width).toFloat()
        artwork?.translationX = pageOffset.toFloat()
        favorites.windowMoved()
        tiles.windowMoved()
    }

    private fun pageVisibility() {
        tiles.visibility = if (gridOpen || sliding) VISIBLE else INVISIBLE
        val homeVisibility = if (!gridOpen || sliding) VISIBLE else INVISIBLE
        favorites.visibility = homeVisibility
        rows.visibility = homeVisibility
        appsEntry.visibility = if (!gridOpen && favorites.childCount == 0) VISIBLE else GONE
        if (featured.visibility != GONE) featured.visibility = if (featured.program != null) homeVisibility else INVISIBLE
        artwork?.visibility = if (featured.program != null) homeVisibility else INVISIBLE
    }

    override fun requestChildFocus(child: View, focused: View) {
        super.requestChildFocus(child, focused)
        endContentReorder()
        if (!isLayoutRequested) showFocus(focused, animate = true)
    }

    private fun focusScroll(focused: View, from: Int): Int? {
        return if (gridOpen || favorites.hasFocus() || appsEntry.hasFocus() || featured.hasFocus()) {
            0
        } else {
            var row: View = focused
            while (row.parent is View && row.parent !== rows && row !== rows) row = row.parent as View
            if (row.parent !== rows) return null
            // These are body content coordinates, independent of the body's current scroll.
            val top = rows.top + row.top
            val bottom = top + row.height
            when {
                top < from -> top
                bottom > from + height -> bottom - height
                else -> from
            }.coerceIn(0, rows.measuredHeight)
        }
    }

    private fun showFocus(focused: View, animate: Boolean) {
        val target = focusScroll(focused, if (scroller.isFinished) scrollY else scroller.finalY) ?: return
        if (target == scrollY) {
            scroller.forceFinished(true)
            return
        }
        if (animate) {
            scroller.startScroll(0, scrollY, 0, target - scrollY, 200)
            postInvalidateOnAnimation()
        } else scrollTo(0, target)
    }

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            scrollTo(0, scroller.currY)
            postInvalidateOnAnimation()
        }
        if (sliding) {
            slide.computeScrollOffset()
            pageOffset = if (slide.isFinished) {
                if (gridOpen) -slideSide * width else 0
            } else slide.currX
            translatePages()
            if (slide.isFinished) {
                sliding = false
                pageVisibility()
            } else postInvalidateOnAnimation()
        }
    }

    override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
        super.onScrollChanged(l, t, oldl, oldt)
        favorites.windowMoved()
        tiles.windowMoved()
        featured.scrollArtwork(t)
        scrolled?.invoke(t)
    }

    override fun onDetachedFromWindow() {
        endContentReorder()
        scroller.forceFinished(true)
        slide.forceFinished(true)
        sliding = false
        pageOffset = if (gridOpen) -slideSide * width else 0
        translatePages()
        pageVisibility()
        super.onDetachedFromWindow()
    }

    override fun generateDefaultLayoutParams(): LayoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)

    private companion object {
        const val SLIDE_DURATION_MS = 200
    }
}
