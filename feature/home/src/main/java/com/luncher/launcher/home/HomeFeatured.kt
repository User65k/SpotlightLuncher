package com.luncher.launcher.home

import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.widget.Toast
import com.luncher.domain.content.ContentProgram
import com.luncher.domain.jobs.JobPriority
import com.luncher.domain.jobs.LatestRequest
import kotlin.math.sqrt

/**
 * Owns the featured header's image jobs, navigation, rotation and content action. The owner
 * supplies already-filtered candidates, and calls [layout] when the constant viewport changes
 * or scrolls. No subscriptions or provider reads live here. A fresh [show] after [start] is
 * the access check's handover.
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
        // A caption update may arrive before these images have been refreshed.
        val artworkProgram: ContentProgram = program,
    )

    private data class Selection(
        val program: ContentProgram,
        val direction: Int = 1,
        val manual: Boolean = false,
        val refresh: Boolean = false,
    ) {
        val allowedWhileFocused: Boolean get() = manual || refresh
    }

    private class Attempt(
        val selection: Selection,
        val sourceName: String,
        val uris: List<String>,
        val width: Int,
        val height: Int,
        val logoSize: Int,
        val geometry: Int,
    ) {
        val program: ContentProgram get() = selection.program
        var next = 0
        var poster: Bitmap? = null
    }

    private var started = false
    private var loadingCatalog = false
    private var programs: List<ContentProgram> = emptyList()
    private var names: Map<String, String> = emptyMap()
    private val failed = HashSet<ContentProgram>()
    private var current: Slide? = null
    private var attempt: Attempt? = null
    private var resume: Selection? = null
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
        if (canWork() && !view.hasFocus() && attempt == null) {
            cancelRotation()
            next(current?.program)
        }
    }

    init {
        view.navigate = ::navigate
        view.activated = ::activate
        view.focusChanged = ::focusChanged
    }

    private fun navigate(direction: Int) {
        if (direction == 0 || !canWork()) return
        val shown = view.program ?: return
        val after = attempt?.takeIf { it.selection.manual }?.program ?: shown
        cancelLoad()
        cancelRotation()
        resume = null
        next(after, if (direction < 0) -1 else 1, manual = true)
    }

    private fun activate() {
        if (!started) return
        val program = view.program ?: return
        if (!graph.contentLauncher.open(program)) {
            Toast.makeText(view.context, R.string.home_content_unavailable, Toast.LENGTH_SHORT).show()
        }
    }

    private fun focusChanged(focused: Boolean) {
        if (focused) {
            cancelRotation()
            if (attempt?.selection?.allowedWhileFocused == false) cancelLoad()
            if (resume?.allowedWhileFocused == false) resume = null
        } else {
            // A manual selection may still be loading: its completion starts the full interval.
            scheduleRotation()
        }
    }

    fun start() {
        started = true
        // Deliberately do not use the previous session's candidates before access is checked.
    }

    fun stop() {
        started = false
        loadingCatalog = false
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

    fun show(programs: List<ContentProgram>, sourceNames: Map<String, String>, loadingCatalog: Boolean = false) {
        if (!started || (this.programs == programs && names == sourceNames && this.loadingCatalog == loadingCatalog)) return
        this.loadingCatalog = loadingCatalog
        val manual = manualSelection()
        cancelLoad()
        cancelRotation()
        failed.clear()
        val removed = this.programs.any { old -> programs.none { it.sameProgram(old) } }
        this.programs = programs.toList()
        names = sourceNames.toMap()
        resume = manual?.let { selection -> matching(selection.program)?.let { selection.copy(program = it) } }
        val shown = current
        val updated = shown?.let { matching(it.program) }
        if (shown != null && updated == null) {
            current = null
            view.clear()
        } else if (shown != null && updated != null &&
            (removed || shown.program != updated || shown.sourceName != sourceName(updated))) {
            // Keep focus and the ready images while captions change or replacement artwork loads.
            // A removed program may also be the outgoing slide: discard it without another fade.
            val kept = shown.copy(program = updated, sourceName = sourceName(updated))
            current = kept
            present(kept, crossfade = false)
        }
        if (this.programs.isEmpty()) {
            current = null
            view.clear()
            if (loadingCatalog) view.reserveSpace()
            return
        }
        view.reserveSpace()
        layout()
    }

    fun layout() {
        if (!started || programs.isEmpty()) return
        val width = body.width
        val height = body.height
        val logo = view.resources.getDimensionPixelSize(R.dimen.home_featured_logo_size).coerceIn(1, 512)
        if (width != viewportWidth || height != viewportHeight || logo != logoSize) {
            val manual = manualSelection()
            cancelLoad()
            cancelRotation()
            resume = manual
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
            resume = attempt?.selection ?: resume
            cancelLoad()
            cancelRotation()
            return
        }
        if (view.hasFocus()) {
            if (attempt?.selection?.allowedWhileFocused == false) cancelLoad()
            if (resume?.allowedWhileFocused == false) resume = null
            cancelRotation()
        }
        if (attempt != null) return
        val deferred = resume
        resume = null
        if (deferred != null && deferred.program in programs) {
            if (deferred.program in failed || !begin(deferred)) {
                next(deferred.program, deferred.direction, deferred.manual)
            }
            return
        }
        val shown = current
        if (shown == null) {
            next(null)
        } else if ((shown.geometry != geometry || !shown.program.sameArtwork(shown.artworkProgram)) && shown.program !in failed) {
            // This refresh keeps the same program under OK, so it may finish while focused.
            if (!begin(Selection(shown.program, refresh = true))) next(shown.program)
        } else {
            scheduleRotation()
        }
    }

    private fun canWork() = started && programs.isNotEmpty() && (body as? HomeBody)?.gridOpen != true &&
            body.scrollY == 0 && artworkWidth > 0 && artworkHeight > 0

    /** Tries each alternative at most once per input/geometry revision, never the current slide. */
    private fun next(after: ContentProgram?, direction: Int = 1, manual: Boolean = false) {
        if (!canWork() || (!manual && view.hasFocus())) return
        val start = programs.indexOfFirst { it.sameProgram(after) }.takeIf { it >= 0 } ?: if (direction > 0) -1 else 0
        for (offset in 1..programs.size) {
            val candidate = programs[(start + offset * direction + programs.size) % programs.size]
            if (candidate in failed) continue
            if (candidate.sameProgram(current?.program)) {
                // Repeated keys can return to the shown slide before a pending one is ready.
                if (manual) {
                    scheduleRotation()
                    return
                }
                continue
            }
            if (begin(Selection(candidate, direction, manual))) return
        }
        // One survivor (or no usable artwork at all): leave no retry/rotation callback behind.
        cancelRotation()
        if (current == null && view.visibility != View.GONE) view.clear()
    }

    private fun begin(selection: Selection): Boolean {
        val program = selection.program
        val uris = listOfNotNull(supported(program.posterUri), supported(program.thumbnailUri)).distinct()
        if (uris.isEmpty()) {
            failed.add(program)
            return false
        }
        view.reserveSpace()
        val results = Results(handler)
        delivery = results
        request = LatestRequest(graph.jobs, JobPriority.FEATURED_ARTWORK, results::post)
        val loading = Attempt(selection, sourceName(program), uris, artworkWidth, artworkHeight, logoSize, geometry)
        attempt = loading
        loadPoster(loading)
        return true
    }

    private fun loadPoster(loading: Attempt) {
        if (loading.next == loading.uris.size) {
            failed.add(loading.program)
            cancelLoad()
            next(loading.program, loading.selection.direction, loading.selection.manual)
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
        if (!canWork() || body.width != viewportWidth || body.height != viewportHeight ||
            (!loading.selection.allowedWhileFocused && view.hasFocus())) {
            layout()
            return false
        }
        return true
    }

    private fun ready(loading: Attempt, logo: Bitmap?) {
        val slide = Slide(loading.program, loading.sourceName, checkNotNull(loading.poster), logo, loading.geometry)
        cancelLoad()
        current = slide
        present(slide, crossfade = !loading.selection.refresh)
        scheduleRotation()
    }

    private fun present(slide: Slide, crossfade: Boolean = true) {
        view.show(slide.program, slide.sourceName, slide.artwork, slide.logo, crossfade)
    }

    private fun manualSelection() = (attempt?.selection ?: resume)?.takeIf { it.manual }

    private fun matching(program: ContentProgram) = programs.firstOrNull { it.sameProgram(program) }

    // Watch Next and preview row IDs are separate namespaces; Watch Next type updates are not.
    private fun ContentProgram.sameProgram(other: ContentProgram?) =
        other != null && packageName == other.packageName && id == other.id &&
            (watchNextType == null) == (other.watchNextType == null)

    private fun ContentProgram.sameArtwork(other: ContentProgram) =
        posterUri == other.posterUri && thumbnailUri == other.thumbnailUri && logoUri == other.logoUri

    private fun sourceName(program: ContentProgram) = names[program.packageName]?.takeIf { it.isNotBlank() } ?: program.packageName

    private fun hasAlternative(): Boolean {
        for (i in programs.indices) {
            val program = programs[i]
            if (!program.sameProgram(current?.program) && program !in failed) return true
        }
        return false
    }

    private fun scheduleRotation() {
        if (!canWork() || view.hasFocus() || current == null || attempt != null || rotationScheduled || !hasAlternative()) return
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
        const val ROTATION_MILLIS = 10_000L
        const val MAX_WIDTH = 1_280
        const val MAX_HEIGHT = 720
        // Below the artwork adapter's 1,048,576-pixel limit, including on unusually dense TVs.
        const val MAX_PIXELS = 1_000_000L
        val SCHEMES = setOf("content", "android.resource", "http", "https")

        fun supported(value: String?): String? = value?.takeIf { it.isNotBlank() && Uri.parse(it).scheme in SCHEMES }
    }
}
