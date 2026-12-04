package com.luncher.launcher.home

import android.animation.AnimatorInflater
import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.ClipDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.StateListDrawable
import android.net.Uri
import android.os.Handler
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.Toast
import com.luncher.domain.appearance.TileGeometry
import com.luncher.domain.layout.TileLayouts
import com.luncher.domain.layout.TileSize
import com.luncher.domain.content.ContentProgram
import com.luncher.domain.content.ContentRow
import com.luncher.domain.jobs.JobPriority
import com.luncher.domain.jobs.LatestRequest
import com.luncher.launcher.ui.OkHold
import com.luncher.launcher.ui.color
import com.luncher.launcher.ui.homeTileSize
import kotlin.math.roundToInt
import com.luncher.launcher.ui.R as UiR

/** A published-content carousel, never an app arrangement. Its arrows cannot wrap at the sides. */
@SuppressLint("ViewConstructor") // Created from a published row, never inflated.
internal class ContentRowView(
    context: Context,
    val row: ContentRow,
    sources: Map<String, String>,
    graph: HomeGraph,
    handler: Handler,
    adjacent: (Int, Int) -> View?,
) : LinearLayout(context) {
    private val strip = ContentStrip(context, adjacent)
    private val rowIndicator = if (row.channel != null) ChannelRowIndicator(context) else null
    var reordering = false
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }
    var tileGeometry: TileGeometry
        get() = strip.geometry
        set(value) { strip.geometry = value }
    private val description = if (row.id != "watch_next" && row.programs.any { !it.description.isNullOrBlank() }) {
        contentText(context, "", 14f).apply {
            id = R.id.home_content_item_description
            setSingleLine(false)
            setLines(2)
            visibility = INVISIBLE
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }
    } else null
    private val cardFocusChanged: (ContentCardView, Boolean) -> Unit = { card, gainFocus ->
        showDescription(if (gainFocus) card.focusedDescription else null)
        if (rowIndicator != null) invalidate()
    }
    val cards: List<ContentCardView> = row.programs.map { program ->
        ContentCardView(context, program, sources[program.packageName] ?: program.packageName, graph, handler,
            channel = row.id != "watch_next", focused = cardFocusChanged)
    }

    init {
        tag = row.id
        orientation = VERTICAL
        clipChildren = false
        clipToPadding = false
        setPadding(0, 0, 0, resources.getDimensionPixelSize(R.dimen.home_content_row_gap))
        val margin = resources.getDimensionPixelSize(UiR.dimen.screen_padding_horizontal)
        addView(contentText(context, row.title, 20f).apply {
            id = R.id.home_content_heading
        }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            leftMargin = margin
            rightMargin = margin
        })
        for (card in cards) strip.addView(card)
        addView(strip, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        description?.let { text ->
            // setLines alone still requests layout when text wraps, cancelling the body's scroll.
            // A fixed slot uses the scaled font's line height and keeps room for the outline.
            val height = 2 * text.lineHeight + text.compoundPaddingTop + text.compoundPaddingBottom
            addView(text, LayoutParams(LayoutParams.MATCH_PARENT, height).apply {
                leftMargin = margin
                rightMargin = margin
                // Unlike the cards, this caption has no strip padding below it for TV overscan.
                bottomMargin = (resources.getDimensionPixelSize(R.dimen.home_padding_vertical) - paddingBottom).coerceAtLeast(0)
            })
        }
    }


    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        val first = cards.firstOrNull() ?: return
        if (!first.isFocused) return
        rowIndicator?.draw(canvas, strip.top + first.top + first.paddingTop + first.artworkHeight / 2, reordering)
    }

    private fun showDescription(value: String?) {
        description?.let {
            it.text = value ?: ""
            // Keep the two-line slot while moving among this row's cards, including one without
            // a description. Rows with no descriptions never create the slot.
            it.visibility = if (value == null) INVISIBLE else VISIBLE
        }
    }

    fun cardAt(index: Int): View? = cards.getOrNull(index.coerceIn(0, (cards.size - 1).coerceAtLeast(0)))
}

@SuppressLint("ViewConstructor") // Created only by ContentRowView.
private class ContentStrip(context: Context, private val adjacent: (Int, Int) -> View?) : ViewGroup(context) {
    var geometry = TileGeometry()
        set(value) {
            if (field == value) return
            field = value
            layouts = TileLayouts(value, resources.displayMetrics.density)
            requestLayout()
        }
    private var layouts = TileLayouts(geometry, resources.displayMetrics.density)
    private val frame = resources.getDimensionPixelSize(R.dimen.home_content_frame)
    private var gap = 0
    private var end = 0
    private var cardHeight = 0

    init {
        val side = resources.getDimensionPixelSize(UiR.dimen.screen_padding_horizontal)
        val zoom = resources.getDimensionPixelSize(R.dimen.home_content_zoom_room)
        val headingGap = resources.getDimensionPixelSize(R.dimen.home_content_heading_gap)
        setPadding(side, headingGap, side, zoom)
        clipChildren = false
        clipToPadding = false
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val available = (width - paddingLeft - paddingRight).coerceAtLeast(1)
        val tileSize = layouts.tileSize(available)
        // Frames sit outside the posters: only the image-to-image gap should match the grid.
        gap = layouts.gap - 2 * frame
        cardHeight = 0
        for (i in 0 until childCount) {
            val card = getChildAt(i) as ContentCardView
            card.tileSize = tileSize
            card.measure(MeasureSpec.makeMeasureSpec(card.preferredWidth.coerceAtMost(available + 2 * frame), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
            cardHeight = maxOf(cardHeight, card.measuredHeight)
        }
        setMeasuredDimension(width, cardHeight + paddingTop + paddingBottom)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        var left = paddingLeft - frame
        for (i in 0 until childCount) {
            val card = getChildAt(i)
            // Titles share a baseline even when a row mixes landscape and portrait posters.
            val top = paddingTop + cardHeight - card.measuredHeight
            card.layout(left, top, left + card.measuredWidth, top + card.measuredHeight)
            left += card.measuredWidth + gap
        }
        end = (left - gap + paddingRight - frame - width).coerceAtLeast(0)
        scrollTo(scrollX.coerceIn(0, end), 0)
        focusedChild?.let(::showCard)
    }

    override fun focusSearch(focused: View, direction: Int): View? {
        val index = indexOfChild(focused)
        if (index < 0) return super.focusSearch(focused, direction)
        return when (direction) {
            FOCUS_LEFT -> getChildAt(index - 1) ?: focused
            FOCUS_RIGHT -> getChildAt(index + 1) ?: focused
            FOCUS_UP, FOCUS_DOWN -> adjacent(direction, index) ?: focused
            else -> super.focusSearch(focused, direction)
        }
    }

    override fun requestChildFocus(child: View, focused: View) {
        super.requestChildFocus(child, focused)
        if (!isLayoutRequested) showCard(child)
    }

    private fun showCard(card: View) {
        val target = when {
            card.left + frame - paddingLeft < scrollX -> card.left + frame - paddingLeft
            card.right - frame + paddingRight > scrollX + width -> card.right - frame + paddingRight - width
            else -> scrollX
        }
        scrollTo(target.coerceIn(0, end), 0)
    }

    override fun generateDefaultLayoutParams(): LayoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
}

/** Stays at the screen edge, outside the horizontally scrolling strip and the card's zoom. */
private class ChannelRowIndicator(context: Context) {
    private val density = context.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xD9181A20.toInt() }
    private val chevron = checkNotNull(context.getDrawable(UiR.drawable.icon_chevron_back))
    private val delete = checkNotNull(context.getDrawable(UiR.drawable.icon_trash))
    private val move = checkNotNull(context.getDrawable(UiR.drawable.expand_all))

    init {
        val size = (18 * density).roundToInt()
        chevron.setBounds(0, 0, size, size)
        delete.setBounds(0, 0, size, size)
        move.setBounds(0, 0, size, size)
    }

    fun draw(canvas: Canvas, centerY: Int, reordering: Boolean) {
        val saved = canvas.save()
        canvas.translate(0f, centerY - 18 * density)
        // The narrow pill leaves the first card's focus frame clear in the 48 dp side margin.
        val width = (if (reordering) 32 else 24) * density
        canvas.drawRoundRect(-8 * density, 0f, width, 36 * density, 8 * density, 8 * density, fill)
        if (reordering) {
            canvas.translate(-density, 9 * density)
            delete.draw(canvas)
            canvas.translate(15 * density, 0f)
            move.draw(canvas)
        } else {
            canvas.translate(3 * density, 9 * density)
            chevron.draw(canvas)
        }
        canvas.restoreToCount(saved)
    }
}

/** Keeps bitmaps only while visible. One cancellable job loads one image, never a row of them. */
@SuppressLint("ViewConstructor") // Created from a published program, never inflated.
internal class ContentCardView(
    context: Context,
    val program: ContentProgram,
    source: String,
    private val graph: HomeGraph,
    private val handler: Handler,
    private val channel: Boolean = program.watchNextType == null,
    private val focused: ((ContentCardView, Boolean) -> Unit)? = null,
) : LinearLayout(context) {
    private val image = ImageView(context)
    private val poster = FrameLayout(context)
    private val posterRatio = program.posterAspectRatio?.takeIf { it.isFinite() && it > 0f } ?: (16f / 9f)
    var tileSize: TileSize = context.homeTileSize(TileGeometry())
    private val frame = resources.getDimensionPixelSize(R.dimen.home_content_frame)
    val preferredWidth: Int get() = (if (posterRatio >= 16f / 9f) tileSize.width
        else (tileSize.height * posterRatio).roundToInt()).coerceIn(1, tileSize.width.coerceAtLeast(1)) + 2 * frame
    private val title = contentText(context, program.title, 16f).apply {
        id = R.id.home_content_title
        marqueeRepeatLimit = -1
        isFocusable = false
    }
    val focusedDescription: String? = if (channel) program.description?.takeIf { it.isNotBlank() } else null
    private val label = context.getString(R.string.home_content_description, program.title, source)
    private val focusedLabel = focusedDescription?.let { "$label. $it" } ?: label
    private val okHold = OkHold(this)
    private val progress = if (!channel && program.watchNextType != null && program.durationMillis > 0) {
        ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            id = R.id.home_content_progress
            isIndeterminate = false
            max = 10_000
            // Divide before scaling: providers can publish millisecond values close to Long.MAX_VALUE.
            progress = (program.playbackPositionMillis.coerceIn(0, program.durationMillis).toDouble() /
                program.durationMillis * max).toInt()
            minimumHeight = 0
            setPadding(0, 0, 0, 0)
            progressDrawable = LayerDrawable(arrayOf(
                GradientDrawable().apply { setColor(0xCC202020.toInt()) },
                ClipDrawable(GradientDrawable().apply { setColor(0xFFFFFFFF.toInt()) }, Gravity.START, ClipDrawable.HORIZONTAL),
            )).apply {
                setId(0, android.R.id.background)
                setId(1, android.R.id.progress)
            }
            progressBackgroundTintList = ColorStateList.valueOf(0xCC202020.toInt())
            isFocusable = false
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }
    } else null
    private val visibleBounds = Rect()
    private var artwork: LatestRequest? = null
    private var loading = false
    private var requestedWidth = 0
    private var requestedHeight = 0
    private val requests = artworkRequests(program)
    private var next = 0

    init {
        id = R.id.home_content_card
        tag = "${program.packageName}:${program.id}"
        orientation = VERTICAL
        isFocusable = true
        isFocusableInTouchMode = true
        descendantFocusability = FOCUS_BLOCK_DESCENDANTS
        contentDescription = label
        stateListAnimator = AnimatorInflater.loadStateListAnimator(context, R.animator.home_tile_focus)
        setPadding(frame, frame, frame, frame)
        image.id = R.id.home_content_artwork
        image.scaleType = ImageView.ScaleType.FIT_CENTER
        poster.background = GradientDrawable().apply {
            setColor(0x66333333)
            cornerRadius = 8 * resources.displayMetrics.density
        }
        // One outline clips the poster and its edge-to-edge progress overlay together.
        poster.clipToOutline = true
        poster.addView(image, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        progress?.let { bar ->
            poster.addView(bar, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT,
                resources.getDimensionPixelSize(R.dimen.home_content_progress_height), Gravity.BOTTOM))
        }
        addView(poster, LayoutParams(LayoutParams.MATCH_PARENT, 1))
        addView(title, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        if (!channel) {
            addView(contentText(context, source, 12f), LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        for (i in 0 until childCount) getChildAt(i).importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        setOnClickListener {
            if (!graph.contentLauncher.open(program)) {
                Toast.makeText(context, R.string.home_content_unavailable, Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun accent(color: Int) {
        progress?.progressTintList = ColorStateList.valueOf(color)
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), GradientDrawable().apply {
                cornerRadius = 10 * resources.displayMetrics.density
                setStroke(resources.getDimensionPixelSize(R.dimen.home_content_frame), color)
            })
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val handled = super.onKeyDown(keyCode, event)
        okHold.down(keyCode, event)
        return handled
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean = okHold.up(keyCode) || super.onKeyUp(keyCode, event)

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        if (!gainFocus) okHold.cancel()
        titleMarquee(gainFocus && hasWindowFocus())
        contentDescription = if (gainFocus) focusedLabel else label
        // An ancestor switching to a sibling clears this card's focus without clearChildFocus
        // reaching its row. Follow the actual focus change, with the row's callback made once.
        focused?.invoke(this, gainFocus)
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (!hasWindowFocus) okHold.cancel()
        titleMarquee(hasWindowFocus && isFocused)
    }

    private fun titleMarquee(active: Boolean) = title.marquee(active)

    override fun onDetachedFromWindow() {
        titleMarquee(false)
        okHold.cancel()
        super.onDetachedFromWindow()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        // Fit each supplied shape inside a bounded box rather than making a portrait row tall.
        val width = (MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight).coerceAtLeast(1)
        poster.layoutParams.height = (width / posterRatio).toInt().coerceIn(1, tileSize.height.coerceAtLeast(1))
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    val artworkWidth: Int get() = image.width
    val artworkHeight: Int get() = image.height

    fun isOnScreen(): Boolean = isShown && width > 0 && getGlobalVisibleRect(visibleBounds)

    fun showArtwork(placeholder: Bitmap?) {
        if (loading && requestedWidth == artworkWidth && requestedHeight == artworkHeight) return
        clearArtwork()
        loading = true
        requestedWidth = artworkWidth
        requestedHeight = artworkHeight
        image.setImageBitmap(placeholder)
        next = 0
        loadNext()
    }

    private fun loadNext() {
        if (next >= requests.size) return
        val uri = requests[next++]
        val width = artworkWidth
        val height = artworkHeight
        val images = graph.contentArtwork
        val request = artwork ?: LatestRequest(graph.jobs, JobPriority.CONTENT_ARTWORK) { handler.post(it) }.also { artwork = it }
        request.load({ stopped -> images.load(uri, width, height, stopped) }) { bitmap ->
            if (bitmap != null) {
                image.setImageBitmap(bitmap)
            }
            // After a successful poster, don't replace it with a lower-quality remote thumbnail.
            if (uri != program.posterUri || bitmap == null) loadNext()
        }
    }

    fun clearArtwork() {
        if (!loading) return
        loading = false
        artwork?.stop()
        image.setImageDrawable(null)
    }

    private companion object {
        val LOCAL_SCHEMES = setOf("content", "android.resource")
        val REMOTE_SCHEMES = setOf("https", "http")

        /** Plan once with the card, not on each scroll into view. Never retry a local thumbnail
         * after the poster, nor ask the adapter for an unsupported file URI. */
        fun artworkRequests(program: ContentProgram): List<String> {
            val thumbnail = program.thumbnailUri?.takeIf { it.isNotBlank() }
            val thumbnailScheme = thumbnail?.let { Uri.parse(it).scheme }
            val poster = program.posterUri?.takeIf { it.isNotBlank() }
            val posterScheme = poster?.let { Uri.parse(it).scheme }
            val localThumbnail = thumbnail?.takeIf { thumbnailScheme in LOCAL_SCHEMES }
            val remoteThumbnail = thumbnail?.takeIf { thumbnailScheme in REMOTE_SCHEMES }
            val supportedPoster = poster?.takeIf { posterScheme in LOCAL_SCHEMES || posterScheme in REMOTE_SCHEMES }
            return listOfNotNull(localThumbnail, supportedPoster?.takeUnless { it == localThumbnail },
                remoteThumbnail?.takeUnless { it == supportedPoster })
        }
    }
}

private fun contentText(context: Context, value: String, size: Float) = OutlinedTextView(context, null).apply {
    text = value
    textSize = size
    setTextColor(context.color(UiR.color.text_primary))
    setSingleLine()
    ellipsize = TextUtils.TruncateAt.END
    includeFontPadding = false
}
