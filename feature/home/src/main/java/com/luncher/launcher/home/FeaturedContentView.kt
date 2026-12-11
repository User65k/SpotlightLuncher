package com.luncher.launcher.home

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.TextUtils
import android.util.AttributeSet
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import com.luncher.domain.content.ContentProgram
import com.luncher.launcher.ui.R as UiR

/**
 * A focusable Watch Next slideshow. The owner supplies complete slides and handles navigation
 * and activation; while loading, an invisible caption slot keeps favorites in place.
 *
 * Only the caption reserves space in the body. [FeaturedArtworkView] draws the same slides behind
 * the whole home screen, including the fixed top bar, without moving the caption or grid viewport.
 * In isolation, a slide draws its own artwork instead.
 *
 * Measure explicitly, even while GONE, with the body's whole viewport to obtain [artworkWidth]
 * and [artworkHeight]. [headerHeight] alone is reserved above the grid. [clear] drops references,
 * not the caller's bitmaps, which may be shared with cards.
 */
internal class FeaturedContentView(context: Context, attrs: AttributeSet? = null) : ViewGroup(context, attrs) {
    private val slides = arrayOf(FeaturedSlide(context), FeaturedSlide(context))
    private var front = 0
    private val fade = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 600L
        addUpdateListener {
            slides[front].alpha = it.animatedFraction
            slides[1 - front].alpha = 1f - it.animatedFraction
            artworkView?.invalidate()
        }
        addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                slides[front].alpha = 1f
                slides[1 - front].clear()
                artworkView?.invalidate()
            }
        })
    }

    var program: ContentProgram? = null
        private set

    var navigate: ((Int) -> Unit)? = null
    var activated: (() -> Unit)? = null
    var focusChanged: ((Boolean) -> Unit)? = null
    var accent: Int = Color.WHITE
        set(value) {
            field = value
            focusPaint.color = value
            invalidate()
        }

    private val focusPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = accent
        style = Paint.Style.STROKE
        strokeWidth = resources.displayMetrics.density * 2
    }
    private val focusBounds = RectF()
    private val inset = resources.getDimensionPixelSize(R.dimen.home_featured_caption_inset).toFloat()

    private var artworkView: FeaturedArtworkView? = null

    fun placeArtworkIn(view: FeaturedArtworkView) {
        artworkView = view
        view.featured = this
        view.visibility = if (program == null) INVISIBLE else VISIBLE
        for (slide in slides) slide.separateArtwork = true
        requestLayout()
    }

    fun scrollArtwork(scrollY: Int) {
        artworkView?.translationY = -scrollY.toFloat()
    }

    fun drawArtwork(canvas: Canvas) {
        // Match the caption's drawing order throughout a crossfade, without another bitmap.
        for (index in 0 until childCount) {
            val slide = getChildAt(index) as FeaturedSlide
            if (slide.visibility == VISIBLE && slide.alpha > 0f) slide.drawArtwork(canvas)
        }
    }

    val artworkWidth: Int get() = (measuredWidth * ARTWORK_FRACTION).toInt()
    var artworkHeight: Int = 0
        private set
    var headerHeight: Int = 0
        private set

    init {
        visibility = GONE
        isFocusable = false
        descendantFocusability = FOCUS_BLOCK_DESCENDANTS
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        setOnClickListener { activated?.invoke() }
        for (slide in slides) addView(slide)
    }

    fun reserveSpace() {
        if (program == null) visibility = INVISIBLE
    }

    /** Shows all caption and image changes together; only subsequent complete slides crossfade. */
    fun show(program: ContentProgram, sourceName: String, artwork: Bitmap, logo: Bitmap?, crossfade: Boolean = true) {
        if (fade.isStarted) fade.end()
        val replacing = this.program != null && crossfade
        if (replacing) front = 1 - front
        slides[front].bind(program, sourceName, artwork, logo)
        bringChildToFront(slides[front])
        this.program = program
        contentDescription = listOf(sourceName, program.title, program.episodeTitle).filterNotNull().filter { it.isNotBlank() }.joinToString(", ")
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        isFocusable = true
        visibility = VISIBLE
        artworkView?.visibility = VISIBLE
        artworkView?.invalidate()
        if (replacing) {
            slides[front].alpha = 0f
            fade.start()
        } else {
            slides[front].alpha = 1f
        }
    }

    fun clear() {
        if (hasFocus()) focusSearch(FOCUS_DOWN)?.takeUnless { it === this }?.requestFocus()
        fade.cancel()
        for (slide in slides) slide.clear()
        program = null
        contentDescription = null
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        visibility = GONE
        artworkView?.visibility = INVISIBLE
    }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        // Stop an automatic crossfade on entry so the content under OK is unambiguous.
        if (gainFocus && fade.isStarted) fade.end()
        focusChanged?.invoke(gainFocus)
        invalidate()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
            navigate?.invoke(if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1)
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) return true
        return super.onKeyUp(keyCode, event)
    }

    override fun focusSearch(direction: Int): View? =
        if (direction == FOCUS_LEFT || direction == FOCUS_RIGHT) this else super.focusSearch(direction)

    override fun getFocusedRect(rect: Rect) {
        focusBounds.roundOut(rect)
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        if (isFocused && !focusBounds.isEmpty) canvas.drawRoundRect(focusBounds, inset / 2, inset / 2, focusPaint)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val maximum = resources.getDimensionPixelSize(R.dimen.home_featured_max_height)
        val height = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED) maximum
            else minOf(maximum, (MeasureSpec.getSize(heightMeasureSpec) * .4f).toInt())
        headerHeight = height
        val viewportHeight = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED) maximum
            else MeasureSpec.getSize(heightMeasureSpec)
        val screenHeight = artworkView?.measuredHeight?.takeIf { it > 0 } ?: viewportHeight
                artworkHeight = (screenHeight * ARTWORK_HEIGHT_FRACTION).toInt()
        for (slide in slides) {
            slide.headerHeight = height
            slide.artworkSize(width, artworkHeight)
            slide.measure(exact(width), exact(viewportHeight))
        }
        setMeasuredDimension(width, viewportHeight)
        artworkView?.invalidate()
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        for (slide in slides) slide.layout(0, 0, width, height)
        focusBounds.set(slides[front].identityBounds)
        if (!focusBounds.isEmpty) focusBounds.inset(-inset / 2, -inset / 2)
    }

    override fun generateDefaultLayoutParams(): LayoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)

    private companion object {
        const val ARTWORK_FRACTION = .7f
                const val ARTWORK_HEIGHT_FRACTION = .8f
    }
}

/** A non-focusable root layer; its owner retains the slides, images and crossfade lifecycle. */
internal class FeaturedArtworkView(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    var featured: FeaturedContentView? = null

    init {
        visibility = INVISIBLE // Still measured before the body, even while its first load is pending.
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onDraw(canvas: Canvas) {
        featured?.drawArtwork(canvas)
    }
}

/** A whole slide fades as one, so a new poster never appears under the previous caption. */
private class FeaturedSlide(context: Context) : ViewGroup(context) {
    var headerHeight = 0
    var separateArtwork = false
    val identityBounds = RectF()
    private var artwork: Bitmap? = null
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val leftMask = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
    private val bottomMask = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
    private val crop = Rect()
    private val imageBounds = RectF()
    private val logo = ImageView(context).apply {
        id = R.id.home_featured_logo
        scaleType = ImageView.ScaleType.FIT_CENTER
        isFocusable = false
    }
    private val source = caption(R.id.home_featured_source, 12f)
    private val title = caption(R.id.home_featured_title, 26f).apply { setTypeface(typeface, Typeface.BOLD) }
    private val episode = caption(R.id.home_featured_episode, 14f)
    private val details = caption(R.id.home_featured_details, 12f)
    private val description = caption(R.id.home_featured_description, 14f)
    private val lines = arrayOf(title, episode, details, description)
    private val side = resources.getDimensionPixelSize(UiR.dimen.screen_padding_horizontal)
    private val inset = resources.getDimensionPixelSize(R.dimen.home_featured_caption_inset)
    private val gap = resources.getDimensionPixelSize(R.dimen.home_featured_caption_gap)
    private val logoSize = resources.getDimensionPixelSize(R.dimen.home_featured_logo_size)
    private var sourceHeight = 0
    private var captionHeight = 0
    private var hasLogo = false

    init {
        visibility = GONE
        setWillNotDraw(false)
        isFocusable = false
        descendantFocusability = FOCUS_BLOCK_DESCENDANTS
        addView(logo)
        addView(source)
        for (line in lines) addView(line)
    }

    private fun caption(viewId: Int, size: Float) = OutlinedTextView(context, null).apply {
        id = viewId
        textSize = size
        setTextColor(Color.WHITE)
        includeFontPadding = true
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        isFocusable = false
        // The home screen's physical arrangement never mirrors, but provider text may be RTL.
        textDirection = TEXT_DIRECTION_FIRST_STRONG
        textAlignment = TEXT_ALIGNMENT_VIEW_START
    }

    fun bind(program: ContentProgram, sourceName: String, image: Bitmap, appLogo: Bitmap?) {
        artwork = image
        hasLogo = appLogo != null
        logo.setImageBitmap(appLogo)
        source.text = sourceName
        title.text = program.title
        episode.text = program.episodeTitle?.trim()?.takeUnless { it == program.title }.orEmpty()
        val metadata = ArrayList<String>(4)
        program.seasonNumber?.takeIf { it.isNotBlank() }?.let {
            metadata.add(context.getString(R.string.home_featured_season, it))
        }
        program.episodeNumber?.takeIf { it.isNotBlank() }?.let {
            metadata.add(context.getString(R.string.home_featured_episode, it))
        }
        program.releaseDate?.takeIf { it.isNotBlank() }?.let { metadata.add(it) }
        if (program.durationMillis > 0) {
            metadata.add(context.getString(R.string.home_featured_duration, (program.durationMillis / 60_000).coerceAtLeast(1)))
        }
        details.text = metadata.joinToString(" · ")
        description.text = program.description?.trim().orEmpty()
        visibility = VISIBLE
        updateCrop()
        requestLayout()
        invalidate()
    }

    fun clear() {
        artwork = null
        logo.setImageDrawable(null)
        hasLogo = false
        source.text = ""
        for (line in lines) line.text = ""
        alpha = 1f
        visibility = GONE
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = MeasureSpec.getSize(heightMeasureSpec)
        val captionWidth = (width * .5f).toInt().coerceAtMost(width - side * 2).coerceAtLeast(0)
        val room = (headerHeight - inset * 2).coerceAtLeast(0)
        logo.measure(exact(logoSize), exact(logoSize))
        source.measure(exact((captionWidth - if (hasLogo) logoSize + gap else 0).coerceAtLeast(0)), unbounded())
        source.visibility = VISIBLE
        logo.visibility = if (hasLogo) VISIBLE else GONE
        sourceHeight = maxOf(source.measuredHeight, if (hasLogo) logoSize else 0)
        title.maxLines = 2
        description.maxLines = 2
        for (line in lines) {
            line.visibility = if (line.text.isNotBlank()) VISIBLE else GONE
            line.measure(exact(captionWidth), unbounded())
        }
        captionHeight = contentHeight()
        // Never vertically clip a line. Prefer the title/source to optional metadata, and shorten
        // the title to one ellipsized line before giving up the source on exceptionally short TVs.
        for (optional in arrayOf(description, details, episode)) {
            if (captionHeight <= room) break
            optional.visibility = GONE
            captionHeight = contentHeight()
        }
        if (captionHeight > room) {
            title.maxLines = 1
            title.measure(exact(captionWidth), unbounded())
            captionHeight = contentHeight()
        }
        if (captionHeight > room) {
            source.visibility = GONE
            logo.visibility = GONE
            sourceHeight = 0
            captionHeight = contentHeight()
        }
        if (captionHeight > room) {
            title.visibility = GONE
            captionHeight = 0
        }
        setMeasuredDimension(width, height)
    }

    private fun contentHeight(): Int {
        var result = sourceHeight
        for (line in lines) if (line.visibility == VISIBLE) {
            if (result > 0) result += if (line !== title && line === firstOptional()) inset else gap
            result += line.measuredHeight
        }
        return result
    }

    private fun firstOptional(): View? {
        for (index in 1 until lines.size) if (lines[index].visibility == VISIBLE) return lines[index]
        return null
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        var top = ((headerHeight - captionHeight) / 2).coerceAtLeast(inset)
        if (sourceHeight > 0) {
            logo.layout(side, top + (sourceHeight - logoSize) / 2, side + logoSize, top + (sourceHeight + logoSize) / 2)
            val sourceLeft = side + if (hasLogo) logoSize + gap else 0
            val sourceTop = top + (sourceHeight - source.measuredHeight) / 2
            source.layout(sourceLeft, sourceTop, sourceLeft + source.measuredWidth, sourceTop + source.measuredHeight)
            top += sourceHeight + gap
        }
        for (line in lines) if (line.visibility == VISIBLE) {
            if (line === firstOptional()) top += inset - gap
            line.layout(side, top, side + line.measuredWidth, top + line.measuredHeight)
            top += line.measuredHeight + gap
        }
        identityBounds.setEmpty()
        if (logo.visibility == VISIBLE) identityBounds.union(logo.left.toFloat(), logo.top.toFloat(), logo.right.toFloat(), logo.bottom.toFloat())
        includeIdentity(source)
        includeIdentity(title)
    }

    private fun includeIdentity(text: OutlinedTextView) {
        if (text.visibility != VISIBLE || text.text.isBlank()) return
        val layout = text.layout ?: return
        for (line in 0 until layout.lineCount) {
            val left = text.left + text.compoundPaddingLeft + layout.getLineLeft(line)
            val right = text.left + text.compoundPaddingLeft + layout.getLineRight(line)
            identityBounds.union(left, text.top.toFloat(), right, text.bottom.toFloat())
        }
    }

    fun artworkSize(w: Int, h: Int) {
        if (imageBounds.right == w.toFloat() && imageBounds.bottom == h.toFloat()) return
        val imageWidth = (w * .7f).toInt()
        imageBounds.set((w - imageWidth).toFloat(), 0f, w.toFloat(), h.toFloat())
        if (imageWidth > 0 && h > 0) {
            leftMask.shader = LinearGradient(imageBounds.left, 0f, imageBounds.left + imageWidth * .65f, 0f,
                intArrayOf(Color.TRANSPARENT, 0x24FFFFFF, 0xA6FFFFFF.toInt(), Color.WHITE),
                floatArrayOf(0f, .3f, .7f, 1f), Shader.TileMode.CLAMP)
            // Finish before the TV's bottom overscan margin, not at an edge it may hide.
            val bottom = (h - resources.getDimensionPixelSize(R.dimen.home_padding_vertical)).coerceAtLeast(1).toFloat()
            bottomMask.shader = LinearGradient(0f, bottom * .6f, 0f, bottom,
                intArrayOf(Color.WHITE, 0xBFFFFFFF.toInt(), Color.TRANSPARENT), floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP)
        }
        updateCrop()
    }

    private fun updateCrop() {
        val image = artwork ?: return
        if (imageBounds.width() <= 0f || imageBounds.height() <= 0f) return
        val scale = maxOf(imageBounds.width() / image.width, imageBounds.height() / image.height)
        val cropWidth = (imageBounds.width() / scale).toInt().coerceIn(1, image.width)
        val cropHeight = (imageBounds.height() / scale).toInt().coerceIn(1, image.height)
        // Keep the publisher's right edge flush with the screen; the left side feathers away.
                val left = image.width - cropWidth
        val top = (image.height - cropHeight) / 2
        crop.set(left, top, left + cropWidth, top + cropHeight)
    }

    override fun onDraw(canvas: Canvas) {
        if (!separateArtwork) drawArtwork(canvas, 1f)
    }

    fun drawArtwork(canvas: Canvas, opacity: Float = alpha) {
        val image = artwork ?: return
        if (imageBounds.isEmpty) return
        // Separate DST_IN passes avoid nested same-type ComposeShaders (broken on API 26/27).
        // Only the artwork is masked: its transparent edges reveal the actual wallpaper, while
        // the caption and logo stay crisp and readable on it.
        val layer = canvas.saveLayer(imageBounds, null)
        bitmapPaint.alpha = (opacity * 255).toInt()
        canvas.drawBitmap(image, crop, imageBounds, bitmapPaint)
        canvas.drawRect(imageBounds, leftMask)
        canvas.drawRect(imageBounds, bottomMask)
        canvas.restoreToCount(layer)
    }

    override fun generateDefaultLayoutParams(): LayoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
}

private fun exact(size: Int) = View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY)
private fun unbounded() = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
