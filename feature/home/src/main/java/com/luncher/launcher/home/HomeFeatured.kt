package com.luncher.launcher.home

import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import com.luncher.domain.content.ContentProgram
import com.luncher.domain.jobs.JobPriority
import com.luncher.domain.jobs.LatestRequest
import kotlin.math.sqrt

/**
 * Owns only the decorative header's image jobs and rotation. The owner supplies already-filtered
 * candidates, and calls [layout] when the constant viewport changes or scrolls. No subscriptions
 * or provider reads live here. A fresh [show] after [start] is the access check's handover.
 */
internal class HomeFeatured(
    private val view: FeaturedContentView,
    private val body: View,
    private val graph: HomeGraph,
    private val handler: Handler = Handler(Looper.getMainLooper()),
) {
    private data class Slide(
        val program: ContentProgram,
        val sourceName: String,
        val artwork: Bitmap,
        val logo: Bitmap?,
        val geometry: Int,
    )

    private class Attempt(
        val program: ContentProgram,
        val sourceName: String,
        val uris: List<String>,
        val width: Int,
        val height: Int,
        val logoSize: Int,
        val geometry: Int,
    ) {
        var next = 0
        var poster: Bitmap? = null
    }

    private var started = false
    private var programs: List<ContentProgram> = emptyList()
    private var names: Map<String, String> = emptyMap()
    private val failed = HashSet<ContentProgram>()
    private var current: Slide? = null
    private var attempt: Attempt? = null
    private var resume: ContentProgram? = null
    private var request: LatestRequest? = null
    private var delivery: Results? = null
    private var viewportWidth = 0
    private var viewportHeight = 0
    private var artworkWidth = 0
    private var artworkHeight = 0
    private var logoSize = 0
    private var geometry = 0
    private var rotationScheduled = false
    private val rotate = Runnable {
        rotationScheduled = false
        layout()
        if (canWork() && attempt == null) {
            cancelRotation()
            next(current?.program)
        }
    }

    fun start() {
        started = true
        // Deliberately do not use the previous session's candidates before access is checked.
    }

    fun stop() {
        started = false
        cancelLoad()
        cancelRotation()
        resume = null
        programs = emptyList()
        names = emptyMap()
        failed.clear()
        current = null
        viewportWidth = 0
        viewportHeight = 0
        artworkWidth = 0
        artworkHeight = 0
        logoSize = 0
        view.clear()
    }

    fun show(programs: List<ContentProgram>, sourceNames: Map<String, String>) {
        if (!started || (this.programs == programs && names == sourceNames)) return
        cancelLoad()
        cancelRotation()
        resume = null
        failed.clear()
        val removed = this.programs.any { it !in programs }
        this.programs = programs.toList()
        names = sourceNames.toMap()
        val shown = current
        if (shown != null && shown.program !in this.programs) {
            current = null
            view.clear()
        } else if (shown != null && (removed || shown.sourceName != sourceName(shown.program))) {
            // A filtered-out slide may still be the outgoing half of the view's crossfade. Drop
            // both halves, then restore the allowed complete slide synchronously, with no fade or
            // intervening frame/layout. Never leave a forbidden poster behind the current one.
            val kept = shown.copy(sourceName = sourceName(shown.program))
            current = kept
            view.clear()
            present(kept)
        }
        if (this.programs.isEmpty()) {
            current = null
            view.clear()
            return
        }
        layout()
    }

    fun layout() {
        if (!started || programs.isEmpty()) return
        val width = body.width
        val height = body.height
        val logo = view.resources.getDimensionPixelSize(R.dimen.home_featured_logo_size).coerceIn(1, 512)
        if (width != viewportWidth || height != viewportHeight || logo != logoSize) {
            cancelLoad()
            cancelRotation()
            resume = null
            failed.clear()
            viewportWidth = width
            viewportHeight = height
            logoSize = logo
            geometry++
            artworkWidth = 0
            artworkHeight = 0
            if (width > 0 && height > 0) {
                // A GONE child is skipped by normal parent measurement, so explicitly offer the
                // whole viewport, not the header's last height (which would shrink it each time).
                view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.AT_MOST))
                val w = view.artworkWidth
                val h = view.artworkHeight
                if (w > 0 && h > 0) {
                    val scale = minOf(1.0, MAX_WIDTH.toDouble() / w, MAX_HEIGHT.toDouble() / h,
                        sqrt(MAX_PIXELS.toDouble() / (w.toDouble() * h)))
                    artworkWidth = (w * scale).toInt().coerceAtLeast(1)
                    artworkHeight = (h * scale).toInt().coerceAtLeast(1)
                }
            }
        }
        if (!canWork()) {
            resume = attempt?.program ?: resume
            cancelLoad()
            cancelRotation()
            return
        }
        if (attempt != null) return
        val deferred = resume
        resume = null
        if (deferred != null && deferred in programs && deferred !in failed && begin(deferred)) return
        val shown = current
        if (shown == null) {
            next(null)
        } else if (shown.geometry != geometry && shown.program !in failed) {
            if (!begin(shown.program)) next(shown.program)
        } else {
            scheduleRotation()
        }
    }

    private fun canWork() = started && programs.isNotEmpty() && body.scrollY == 0 && artworkWidth > 0 && artworkHeight > 0

    /** Tries each alternative at most once per input/geometry revision, never the current slide. */
    private fun next(after: ContentProgram?) {
        if (!canWork()) return
        val start = programs.indexOf(after)
        for (offset in 1..programs.size) {
            val candidate = programs[(start + offset) % programs.size]
            if (candidate == current?.program || candidate in failed) continue
            if (begin(candidate)) return
        }
        // One survivor (or no usable artwork at all): leave no retry/rotation callback behind.
        cancelRotation()
    }

    private fun begin(program: ContentProgram): Boolean {
        val uris = listOfNotNull(supported(program.posterUri), supported(program.thumbnailUri)).distinct()
        if (uris.isEmpty()) {
            failed.add(program)
            return false
        }
        val results = Results(handler)
        delivery = results
        request = LatestRequest(graph.jobs, JobPriority.FEATURED_ARTWORK, results::post)
        val loading = Attempt(program, sourceName(program), uris, artworkWidth, artworkHeight, logoSize, geometry)
        attempt = loading
        loadPoster(loading)
        return true
    }

    private fun loadPoster(loading: Attempt) {
        if (loading.next == loading.uris.size) {
            failed.add(loading.program)
            cancelLoad()
            next(loading.program)
            return
        }
        val uri = loading.uris[loading.next++]
        val width = loading.width
        val height = loading.height
        val images = graph.contentArtwork
        checkNotNull(request).load({ stopped -> images.load(uri, width, height, stopped) }) { poster ->
            if (!accept(loading)) return@load
            if (poster == null) {
                loadPoster(loading)
            } else {
                loading.poster = poster
                loadLogo(loading)
            }
        }
    }

    private fun loadLogo(loading: Attempt) {
        val uri = supported(loading.program.logoUri)
        if (uri == null) {
            loadSourceLogo(loading)
            return
        }
        val size = loading.logoSize
        val images = graph.contentArtwork
        checkNotNull(request).load({ stopped -> images.load(uri, size, size, stopped) }) { logo ->
            if (!accept(loading)) return@load
            if (logo == null) loadSourceLogo(loading) else ready(loading, logo)
        }
    }

    private fun loadSourceLogo(loading: Attempt) {
        val packageName = loading.program.packageName
        val size = loading.logoSize
        val images = graph.contentSourceImages
        checkNotNull(request).load({ stopped -> images.load(packageName, size, stopped) }) { logo ->
            if (accept(loading)) ready(loading, logo)
        }
    }

    /** A job result may arrive just before the tree delivers its layout/scroll notification. */
    private fun accept(loading: Attempt): Boolean {
        if (attempt !== loading) return false
        if (!canWork() || body.width != viewportWidth || body.height != viewportHeight) {
            layout()
            return false
        }
        return true
    }

    private fun ready(loading: Attempt, logo: Bitmap?) {
        val slide = Slide(loading.program, loading.sourceName, checkNotNull(loading.poster), logo, loading.geometry)
        cancelLoad()
        current = slide
        present(slide)
        scheduleRotation()
    }

    private fun present(slide: Slide) {
        view.show(slide.program, slide.sourceName, slide.artwork, slide.logo)
    }

    private fun sourceName(program: ContentProgram) = names[program.packageName]?.takeIf { it.isNotBlank() } ?: program.packageName

    private fun scheduleRotation() {
        if (!canWork() || attempt != null || rotationScheduled || programs.count { it !in failed } <= 1) return
        rotationScheduled = true
        handler.postDelayed(rotate, ROTATION_MILLIS)
    }

    private fun cancelRotation() {
        handler.removeCallbacks(rotate)
        rotationScheduled = false
    }

    private fun cancelLoad() {
        request?.stop()
        delivery?.stop()
        request = null
        delivery = null
        attempt?.poster = null
        attempt = null
    }

    /**
     * LatestRequest rejects stale results, but normally still posts them. This queue boundary
     * also removes already-posted bitmaps, and prevents a running job posting after cancellation.
     * Only the queue and its closed flag are shared; controller/view state remains on main.
     */
    private class Results(private val handler: Handler) {
        private var closed = false

        fun post(done: () -> Unit) {
            synchronized(this) {
                if (!closed) handler.postAtTime(Runnable { done() }, this, SystemClock.uptimeMillis())
            }
        }

        fun stop() {
            synchronized(this) {
                closed = true
                handler.removeCallbacksAndMessages(this)
            }
        }
    }

    private companion object {
        const val ROTATION_MILLIS = 8_000L
        const val MAX_WIDTH = 1_280
        const val MAX_HEIGHT = 720
        // Below the artwork adapter's 1,048,576-pixel limit, including on unusually dense TVs.
        const val MAX_PIXELS = 1_000_000L
        val SCHEMES = setOf("content", "android.resource", "http", "https")

        fun supported(value: String?): String? = value?.takeIf { it.isNotBlank() && Uri.parse(it).scheme in SCHEMES }
    }
}
