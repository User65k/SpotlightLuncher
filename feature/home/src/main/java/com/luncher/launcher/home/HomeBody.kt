package com.luncher.launcher.home

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Scroller
import com.luncher.domain.apps.LaunchableApp

/**
 * A first viewport shared by a ready featured header and the app grid, followed by optional
 * content. Without a ready header the grid keeps the whole viewport. Only leaving its bottom
 * edge scrolls this body; the top bar is outside it and never moves.
 */
internal class HomeBody(context: Context, attrs: AttributeSet?) : ViewGroup(context, attrs) {
    private val scroller = Scroller(context)
    private lateinit var featured: FeaturedContentView
    private lateinit var tiles: AppTilesView
    private lateinit var rows: LinearLayout
    private var gridFocus: LaunchableApp? = null
    private var featuredFocus: LaunchableApp? = null

    val contentHasFocus: Boolean get() = rows.hasFocus() || featured.hasFocus()
    var scrolled: ((Int) -> Unit)? = null

    override fun onFinishInflate() {
        super.onFinishInflate()
        featured = findViewById(R.id.home_featured)
        tiles = findViewById(R.id.home_apps)
        rows = findViewById(R.id.home_content_rows)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        featured.placeArtworkIn(rootView.findViewById(R.id.home_featured_artwork))
        featured.scrollArtwork(scrollY)
    }

    /** The tile from which Down left the grid, or its last remaining tile after an app change. */
    fun returnToGrid(): View? {
        for (i in 0 until tiles.childCount) {
            val tile = tiles.getChildAt(i) as AppTileView
            if (tile.app.launchable == gridFocus) return tile
        }
        return tiles.getChildAt(tiles.childCount - 1)
    }

    fun leaveGrid(from: View): View? {
        val first = rows.getChildAt(0) as? ContentRowView ?: return null
        gridFocus = (from as AppTileView).app.launchable
        return first.cardAt(0)
    }

    /** Up only from the first app row, never while an app is held for moving. */
    fun aboveGrid(from: View): View? {
        if (!featured.isShown || !featured.isFocusable) return null
        featuredFocus = (from as AppTileView).app.launchable
        return featured
    }

    override fun focusSearch(focused: View, direction: Int): View? {
        if (focused === featured && direction == FOCUS_UP) return rootView.findViewById(R.id.home_settings)
        if (focused === featured && direction == FOCUS_DOWN) {
            for (i in 0 until tiles.childCount) {
                val tile = tiles.getChildAt(i) as AppTileView
                if (tile.app.launchable == featuredFocus) return tile
            }
            return tiles.getChildAt(0) ?: firstCard() ?: rootView.findViewById(R.id.home_settings)
        }
        return super.focusSearch(focused, direction)
    }

    private fun firstCard(): View? = (rows.getChildAt(0) as? ContentRowView)?.cardAt(0)

    /** Keep Android's grid choice, but never let Down from the bar skip the grid for content. */
    fun belowTopBar(proposed: View?): View? {
        if (rows.childCount == 0) return proposed
        if (tiles.childCount == 0) return firstCard()
        return if (proposed?.parent === tiles) proposed else tiles.getChildAt(0)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = MeasureSpec.getSize(heightMeasureSpec)
        if (featured.visibility != GONE) {
            featured.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(height, MeasureSpec.AT_MOST))
        }
        val headerHeight = if (featured.visibility == GONE) 0 else featured.headerHeight
        tiles.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(height - headerHeight, MeasureSpec.EXACTLY))
        rows.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        setMeasuredDimension(width, height)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val headerHeight = if (featured.visibility == GONE) 0 else featured.headerHeight
        featured.layout(0, 0, width, if (headerHeight == 0) 0 else height)
        tiles.layout(0, headerHeight, width, height)
        rows.layout(0, height, width, height + rows.measuredHeight)
        scroller.forceFinished(true)
        val focused = findFocus()
        if (focused != null) showFocus(focused, animate = false)
        else scrollTo(0, scrollY.coerceIn(0, rows.measuredHeight))
    }

    override fun requestChildFocus(child: View, focused: View) {
        super.requestChildFocus(child, focused)
        if (!isLayoutRequested) showFocus(focused, animate = true)
    }

    private fun showFocus(focused: View, animate: Boolean) {
        val target = if (tiles.hasFocus() || featured.hasFocus()) {
            0
        } else {
            // Show the whole row when possible: its heading, the zoom, and the overscan margin.
            var row: View = focused
            while (row.parent is View && row.parent !== rows && row !== rows) row = row.parent as View
            if (row.parent !== rows) return
            // Rows are direct children of the non-scrolling column: these are body content
            // coordinates, not window/viewport coordinates. Never subtract this body's scrollY.
            val top = rows.top + row.top
            val bottom = top + row.height
            val from = if (scroller.isFinished) scrollY else scroller.finalY
            when {
                top < from -> top
                bottom > from + height -> bottom - height
                else -> from
            }.coerceIn(0, rows.measuredHeight)
        }
        if (target == scrollY) {
            scroller.forceFinished(true) // Down then Up before the first scroll frame must return too.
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
    }

    override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
        super.onScrollChanged(l, t, oldl, oldt)
        // Ancestor scrolling changes a Frosted tile's backdrop and the menu/picker's tile place.
        tiles.windowMoved()
        featured.scrollArtwork(t)
        scrolled?.invoke(t)
    }

    override fun onDetachedFromWindow() {
        scroller.forceFinished(true)
        super.onDetachedFromWindow()
    }

    override fun generateDefaultLayoutParams(): LayoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
}
