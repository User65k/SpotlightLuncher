package com.luncher.launcher.home

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.Scroller
import com.luncher.domain.appearance.TileGeometry
import com.luncher.domain.appearance.TileStyle
import com.luncher.domain.layout.Direction
import com.luncher.domain.layout.TileFocus
import com.luncher.domain.layout.TileFavorites
import com.luncher.domain.layout.TileGrid
import com.luncher.domain.layout.TileLayout
import com.luncher.domain.layout.TileLayouts
import com.luncher.domain.layout.TileMoves
import com.luncher.domain.layout.TilePlace
import com.luncher.launcher.ui.TileFrost
import com.luncher.launcher.ui.screenSize

/**
 * The home screen's app tiles, placed where a [TileLayout] says, scrolled so the focused tile stays
 * in view. The arrangement itself (grid, columns, alignment, placement) is the layout's decision,
 * made in :domain, where [TileLayouts] picks it for the [tileGeometry]. How each tile is drawn
 * ([tileStyle]) is in [paints], which all the tiles share.
 *
 * While names show, the focused tile, or every tile, draws its app's name below itself, in the
 * room the layout leaves below each row; this view doesn't clip its tiles (clipChildren, in home_activity.xml),
 * so the name and a zoomed or lifted tile's shadow show past a tile's bounds.
 *
 * D-pad focus goes where the layout's [TileFocus] says, a rule of :domain: Android's own search
 * would go to the nearest view that way anywhere, past the end of a row to another row or to the
 * top bar, and pick one of two tiles as near by itself. Up out of the first row reaches a ready
 * slideshow through [aboveGrid], otherwise Android finds the top bar. [requestChildFocus] then
 * scrolls to the focused tile.
 * Padding is the TV's overscan margin, and leaves room for the focused tile's zoom.
 */
internal class AppTilesView(context: Context, attrs: AttributeSet?) : ViewGroup(context, attrs) {

    private val pixelsPerDp = resources.displayMetrics.density
    private val scroller = Scroller(context)

    /** Optional content below the grid; null keeps every existing edge unchanged. */
    var belowGrid: ((View) -> View?)? = null

    /** A ready slideshow above the grid; null leaves Up to the top bar. */
    var aboveGrid: ((View) -> View?)? = null

    /** Horizontal row edges can switch pages; never while holding a tile. */
    var sideExit: ((View, Int) -> View?)? = null

    private var firstFavorites = -1
    private var secondFavorites = 0
    private var appsIndicator: FavoriteAppsIndicator? = null
    // A sibling taking focus can bypass this group's clearChildFocus.
    private val indicatorFocusChanged = ViewTreeObserver.OnGlobalFocusChangeListener { _, _ ->
        indicatorFocus(animate = true)
    }

    /** First then second line, flattened in child order; null keeps the ordinary app grid. */
    var favoriteRows: Pair<Int, Int>?
        get() = if (firstFavorites < 0) null else firstFavorites to secondFavorites
        set(value) {
            val first = value?.first ?: -1
            val second = value?.second ?: 0
            require(first >= 0 && second >= 0 || value == null)
            if (first == firstFavorites && second == secondFavorites) return
            firstFavorites = first
            secondFavorites = second
            if (value != null && appsIndicator == null) {
                appsIndicator = FavoriteAppsIndicator(context)
                if (isAttachedToWindow) viewTreeObserver.addOnGlobalFocusChangeListener(indicatorFocusChanged)
            }
            tileFocus.forget()
            requestLayout()
            invalidate()
        }

    /** Editing keeps both logical lines, including empty drop targets, in the domain layout. */
    var editingFavorites = false
        set(value) {
            if (field == value) return
            field = value
            tileFocus.forget()
            requestLayout()
            invalidate()
        }

    private val emptyLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f * pixelsPerDp
    }

    /** What every tile draws with: give it to each new tile. */
    val paints = TilePaints(context)

    /**
     * Where the tiles go and how big they are, from the home screen's appearance. Its default is
     * the home screen without settings. Whether the tiles' names show is part of it: the rows
     * leave the names room ([TilePaints.nameHeight]), so it changes the layout.
     */
    var tileGeometry: TileGeometry = TileGeometry()
        set(value) {
            if (field == value) return
            field = value
            layouts = TileLayouts(value, pixelsPerDp, paints.nameHeight)
            paints.names = value.appName
            for (i in 0 until childCount) getChildAt(i).invalidate()
            requestLayout()
        }

    private var layouts = TileLayouts(tileGeometry, pixelsPerDp, paints.nameHeight)

    /** The focus's color, its frame's or its band's around a picture's shape: the theme's accent, as the home screen shows it. */
    var accent: Int = paints.painter.accent
        set(value) {
            if (field == value) return
            field = value
            paints.painter.accent = value
            for (i in 0 until childCount) getChildAt(i).invalidate()
        }

    /** Where this view is in the window, found as it's laid out: the views around it don't move it on the home screen otherwise. */
    private val placeInWindow = IntArray(2)

    /**
     * Where the tiles' origin is in the window, this view's place less its scroll: a tile at
     * (left, top) shows that much further. Kept as this view is laid out and scrolled, so a Frosted
     * tile, drawn, knows where it is without asking Android up the views at each frame.
     */
    val origin = IntArray(2)

    /**
     * The Frosted tiles' backdrop, the wallpaper's frosted copy; none without a wallpaper, when
     * they're drawn as Light glass. A new one redraws them, and their outline's shadow.
     */
    var frost: TileFrost?
        get() = paints.painter.frost
        set(value) {
            if (value === paints.painter.frost) return
            paints.painter.frost = value
            for (i in 0 until childCount) (getChildAt(i) as AppTileView).frostChanged()
        }

    /**
     * How the tiles are drawn, from the home screen's appearance: a new one changes [paints] and
     * restyles the tiles, with the places and images they have.
     */
    var tileStyle: TileStyle = TileStyle()
        set(value) {
            if (field == value) return
            field = value
            paints.corners = value.corners
            paints.framed = value.focusFrame
            for (i in 0 until childCount) (getChildAt(i) as AppTileView).restyle()
        }

    /**
     * Where the tiles go, kept while what it's made from stays the same: the width and height,
     * the number of tiles and [tileGeometry], each compared in [onMeasure] with the value the
     * layout was made from. Moving an app changes none of them, only which tile is where, so it
     * lays the tiles out again without allocating (docs/ARCHITECTURE.md, rule 5).
     * Anything a layout comes to depend on is compared there too.
     */
    private var tileLayout: TileLayout = layouts.tiles(childCount, width = 0, height = 0)
    private var layoutWidth = 0
    private var layoutHeight = 0
    private var layoutTileCount = 0
    private var layoutGeometry = tileGeometry
    private var layoutFirstFavorites = -1
    private var layoutSecondFavorites = 0
    private var layoutEditingFavorites = false

    // A held tile may cross lines on every key. Prepare every partition once, rather than
    // allocating a new layout/focus (or growing a list) for each arrow.
    private var editingLayouts: Array<TileFavorites>? = null
    private var editingFocus: Array<TileFocus>? = null

    /** Where the D-pad takes the focus among the tiles as [tileLayout] places them: made with it. */
    private var tileFocus: TileFocus = layouts.focus(childCount, width = 0)

    /**
     * Where [tile], one of these tiles, shows on the screen now, scrolled as it is, before its zoom:
     * its place in the window, which covers the screen, as the wallpaper and its frost do.
     */
    fun placeOf(tile: View): TilePlace {
        val screen = context.screenSize()
        return TilePlace(origin[0] + tile.left, origin[1] + tile.top, screen.width, screen.height)
    }

    /** How tiles move among [tileCount] of them, in the arrangement this view shows them in. */
    fun movesFor(tileCount: Int): TileMoves = if (firstFavorites < 0) {
        layouts.moves(tileCount, width - paddingLeft - paddingRight)
    } else {
        layouts.favorites(firstFavorites, secondFavorites, (width - paddingLeft - paddingRight).coerceAtLeast(0),
            (height - paddingTop - paddingBottom).coerceAtLeast(0), editingFavorites)
    }

    /** The layout's logical row, even when an empty favorites line is compacted. */
    fun rowOf(tile: View?): Int {
        val index = indexOfChild(tile)
        return if (index < 0) 0 else (tileLayout as? TileMoves)?.row(index) ?: 0
    }

    /** A grid row's outer tile, or the nearest existing row when it is absent. */
    fun edgeOfRow(row: Int, direction: Int): View? {
        val grid = tileLayout as? TileGrid ?: return null
        val arrow = if (direction == FOCUS_LEFT) Direction.LEFT else Direction.RIGHT
        return grid.edge(row, arrow)?.let { getChildAt(it) }
    }

    /** Moves the tile at [from] to [to], the others shifting to make room. Focus stays on it. */
    fun moveTile(from: Int, to: Int) {
        if (from == to) return
        val tile = getChildAt(from)
        // Detached, not removed: removing would take the focus away from it.
        detachViewFromParent(from)
        attachViewToParent(tile, to, tile.layoutParams)
        tileFocus.forget()   // the tile the focus came from may have moved
        requestLayout()
        invalidate()
    }

    /** Moves an existing favorite without rebuilding its image or giving up its focus. */
    fun moveFavoriteTile(from: Int, to: Int, firstCount: Int, secondCount: Int) {
        require(firstCount >= 0 && secondCount >= 0 && firstCount + secondCount == childCount)
        moveTile(from, to)
        // Store counts in place: an arrow must not allocate a Pair.
        firstFavorites = firstCount
        secondFavorites = secondCount
        tileFocus.forget()
        requestLayout()
        invalidate()
    }

    // Allocate only when geometry/count changes or editing starts; all line partitions are kept
    // so moving a held tile, including across lines, only selects an existing layout and focus.
    @SuppressLint("DrawAllocation")
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = MeasureSpec.getSize(heightMeasureSpec)
        val tilesWidth = (width - paddingLeft - paddingRight).coerceAtLeast(0)
        val tilesHeight = (height - paddingTop - paddingBottom).coerceAtLeast(0)
        val geometryChanged = tilesWidth != layoutWidth || tilesHeight != layoutHeight ||
            childCount != layoutTileCount || tileGeometry != layoutGeometry
        if (geometryChanged) {
            editingLayouts = null
            editingFocus = null
        }
        if (geometryChanged || firstFavorites != layoutFirstFavorites || secondFavorites != layoutSecondFavorites ||
            editingFavorites != layoutEditingFavorites
        ) {
            if (firstFavorites < 0) {
                tileLayout = layouts.tiles(childCount, tilesWidth, tilesHeight)
                tileFocus = layouts.focus(childCount, tilesWidth)
            } else if (editingFavorites) {
                val count = firstFavorites + secondFavorites
                val partitions = editingLayouts ?: Array(count + 1) { first ->
                    layouts.favorites(first, count - first, tilesWidth, tilesHeight, editing = true)
                }.also { editingLayouts = it }
                val focus = editingFocus ?: Array(count + 1) { TileFocus(partitions[it], count) }
                    .also { editingFocus = it }
                tileLayout = partitions[firstFavorites]
                tileFocus = focus[firstFavorites]
                tileFocus.forget()
            } else {
                val favorites = layouts.favorites(firstFavorites, secondFavorites, tilesWidth, tilesHeight)
                tileLayout = favorites
                tileFocus = TileFocus(favorites, childCount)
            }
            layoutWidth = tilesWidth
            layoutHeight = tilesHeight
            layoutTileCount = childCount
            layoutGeometry = tileGeometry
            layoutFirstFavorites = firstFavorites
            layoutSecondFavorites = secondFavorites
            layoutEditingFavorites = editingFavorites
        }
        val tileWidth = MeasureSpec.makeMeasureSpec(tileLayout.tileWidth, MeasureSpec.EXACTLY)
        val tileHeight = MeasureSpec.makeMeasureSpec(tileLayout.tileHeight, MeasureSpec.EXACTLY)
        for (i in 0 until childCount) getChildAt(i).measure(tileWidth, tileHeight)
        setMeasuredDimension(width, height)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        // It may have moved in the window (the top bar's height changed, say), its tiles with it.
        getLocationInWindow(placeInWindow)
        origin[0] = placeInWindow[0] - scrollX
        origin[1] = placeInWindow[1] - scrollY
        if (changed) placesChanged()
        for (i in 0 until childCount) {
            val left = paddingLeft + tileLayout.left(i)
            val top = paddingTop + tileLayout.top(i)
            getChildAt(i).layout(left, top, left + tileLayout.tileWidth, top + tileLayout.tileHeight)
        }
        appsIndicator?.size(tileLayout.tileHeight)
        // Position the first frame; later layouts must not snap an ongoing focus slide.
        indicatorFocus(animate = isLaidOut)
        // Tiles may have moved or gone: show the focused one at once, without animating.
        scroller.forceFinished(true)
        val focused = focusedChild
        if (focused != null) {
            scrollTo(targetScrollX(focused, scrollX), targetScrollY(focused, scrollY))
        } else {
            scrollTo(scrollX.coerceIn(0, maxScrollX()), scrollY.coerceIn(0, maxScrollY()))
        }
    }

    override fun focusSearch(focused: View, direction: Int): View? {
        val arrow = when (direction) {
            FOCUS_LEFT -> Direction.LEFT
            FOCUS_RIGHT -> Direction.RIGHT
            FOCUS_UP -> Direction.UP
            FOCUS_DOWN -> Direction.DOWN
            else -> null
        }
        val index = indexOfChild(focused)
        // Until the next measure, tiles added or removed, or a new geometry, aren't in tileFocus yet.
        val current = childCount == layoutTileCount && tileGeometry == layoutGeometry &&
            firstFavorites == layoutFirstFavorites && secondFavorites == layoutSecondFavorites &&
            editingFavorites == layoutEditingFavorites
        if (arrow != null && index >= 0 && !current && firstFavorites >= 0) return focused
        if (arrow != null && index >= 0 && current) {
            val favorites = tileLayout as? TileFavorites
            val atEdge = favorites?.atEdge(index, arrow) ?: (tileLayout as? TileGrid)?.atEdge(index, arrow) == true
            if (atEdge && (arrow == Direction.LEFT || arrow == Direction.RIGHT) &&
                (focused as? AppTileView)?.held != true
            ) {
                sideExit?.invoke(focused, direction)?.let { next ->
                    tileFocus.forget()
                    return next
                }
                if (favorites != null) return focused
            }
            // The focused tile itself where the focus stays, which moves nothing.
            tileFocus.toward(index, arrow)?.let {
                if (arrow == Direction.DOWN && it == index && (focused as? AppTileView)?.held != true) {
                    belowGrid?.invoke(focused)?.let { next ->
                        tileFocus.forget()
                        return next
                    }
                }
                return getChildAt(it)
            }
            if (arrow == Direction.UP && (focused as? AppTileView)?.held != true) {
                aboveGrid?.invoke(focused)?.let { next ->
                    tileFocus.forget()
                    return next
                }
            }
        }
        return super.focusSearch(focused, direction)
    }

    override fun dispatchDraw(canvas: Canvas) {
        val favorites = tileLayout as? TileFavorites
        if (editingFavorites && favorites != null) {
            emptyLinePaint.color = accent
            val inset = emptyLinePaint.strokeWidth / 2f
            val left = paddingLeft.toFloat() + scrollX
            val right = width - paddingRight.toFloat() + scrollX
            val radius = paints.cornerRadius(favorites.tileHeight)
            for (row in 0..1) {
                if ((if (row == 0) favorites.firstCount else favorites.secondCount) != 0) continue
                val top = paddingTop + row * (favorites.tileHeight + layouts.nameRoom + layouts.gap)
                canvas.drawRoundRect(left + inset, top + inset, right - inset,
                    top + favorites.tileHeight - inset, radius, radius, emptyLinePaint)
            }
        }
        super.dispatchDraw(canvas)
        val focusedIndex = indexOfChild(focusedChild)
        if (!editingFavorites && favorites != null && focusedIndex >= 0) {
            // Cancel only horizontal scroll: the pill stays on the screen edge at the focused row's height.
            appsIndicator?.draw(canvas, scrollX, paddingTop + favorites.top(focusedIndex))
        }
    }

    private fun indicatorFocus(animate: Boolean) {
        val indicator = appsIndicator ?: return
        val index = indexOfChild(focusedChild)
        indicator.focus(!editingFavorites && index >= 0 && (index == 0 || index == firstFavorites), animate)
        postInvalidateOnAnimation()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (appsIndicator != null) viewTreeObserver.addOnGlobalFocusChangeListener(indicatorFocusChanged)
    }

    override fun onDetachedFromWindow() {
        if (appsIndicator != null) viewTreeObserver.removeOnGlobalFocusChangeListener(indicatorFocusChanged)
        super.onDetachedFromWindow()
    }

    override fun requestChildFocus(child: View, focused: View) {
        super.requestChildFocus(child, focused)
        if (isLayoutRequested) return   // positions aren't known yet; onLayout scrolls
        // From where a running scroll is heading, so fast key presses don't fall behind.
        val fromX = if (scroller.isFinished) scrollX else scroller.finalX
        val fromY = if (scroller.isFinished) scrollY else scroller.finalY
        val dx = targetScrollX(child, fromX) - scrollX
        val dy = targetScrollY(child, fromY) - scrollY
        if (dx == 0 && dy == 0) return
        scroller.startScroll(scrollX, scrollY, dx, dy, SCROLL_DURATION_MS)
        postInvalidateOnAnimation()
    }

    override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
        super.onScrollChanged(l, t, oldl, oldt)
        origin[0] = placeInWindow[0] - l
        origin[1] = placeInWindow[1] - t
        // Scrolling moves the tiles without drawing them again.
        placesChanged()
    }

    /** An ancestor scrolled: both the frost and a menu/picker must use the tile's new window place. */
    fun windowMoved() {
        getLocationInWindow(placeInWindow)
        origin[0] = placeInWindow[0] - scrollX
        origin[1] = placeInWindow[1] - scrollY
        placesChanged()
    }

    /** Tells every tile it moved on the screen: the Frosted ones draw again. */
    private fun placesChanged() {
        for (i in 0 until childCount) (getChildAt(i) as AppTileView).placeChanged()
    }

    override fun computeScroll() {
        if (appsIndicator?.computeScroll() == true) postInvalidateOnAnimation()
        if (scroller.computeScrollOffset()) {
            scrollTo(scroller.currX, scroller.currY)
            postInvalidateOnAnimation()
        }
    }

    private fun targetScrollX(child: View, from: Int) =
        scrollToShow(child.left - paddingLeft, child.right + paddingRight, from, width, maxScrollX())

    // The focused tile's name too, below it, while names show.
    private fun targetScrollY(child: View, from: Int) =
        scrollToShow(child.top - paddingTop, child.bottom + layouts.nameRoom + paddingBottom, from, height, maxScrollY())

    /** The scroll position nearest to [from] that shows [start] to [end] within [size], if it fits. */
    private fun scrollToShow(start: Int, end: Int, from: Int, size: Int, max: Int): Int {
        val scroll = when {
            start < from -> start
            end > from + size -> end - size
            else -> from
        }
        return scroll.coerceIn(0, max)
    }

    private fun maxScrollX() = (paddingLeft + tileLayout.contentWidth + paddingRight - width).coerceAtLeast(0)

    private fun maxScrollY() = (paddingTop + tileLayout.contentHeight + paddingBottom - height).coerceAtLeast(0)

    private companion object {
        const val SCROLL_DURATION_MS = 200
    }
}
