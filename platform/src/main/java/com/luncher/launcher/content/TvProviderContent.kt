package com.luncher.launcher.content

import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.database.Cursor
import android.media.tv.TvContract
import android.net.Uri
import android.os.Build
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import com.luncher.domain.content.ContentAccess
import com.luncher.domain.content.ContentCatalog
import com.luncher.domain.content.ContentChannel
import com.luncher.domain.content.ContentProgram
import com.luncher.domain.content.TvContent
import com.luncher.domain.content.WatchNextType
import com.luncher.launcher.outside.OutsideCallEnded
import com.luncher.launcher.outside.OutsideCalls
import com.luncher.launcher.outside.Stop
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** Read-only TV listings. The HOME role does not grant READ_TV_LISTINGS. */
class TvProviderContent internal constructor(
    context: Context,
    private val outsideCalls: OutsideCalls,
    private val timeoutMs: Long,
) : TvContent {

    constructor(context: Context, outsideCalls: OutsideCalls) : this(context, outsideCalls, 5_000)

    private val context = context.applicationContext
    private val resolver = this.context.contentResolver
    private val listeners = linkedSetOf<() -> Unit>()
    private val handler = Handler(Looper.getMainLooper())
    private var observing = false
    private var notificationPending = false
    private val notifyListeners = Runnable {
        notificationPending = false
        listeners.toList().forEach { it() }
    }
    // Each refresh invalidates the old read's right to change access, even if it fails late.
    private class AccessState(val failed: Boolean = false)
    private val state = AtomicReference(AccessState())
    private val observer = object : ContentObserver(handler) {
        override fun onChange(selfChange: Boolean) {
            state.set(AccessState())
            changed()
        }
    }

    override fun refresh() {
        check(Looper.myLooper() == Looper.getMainLooper())
        state.set(AccessState())
        updateObservation()
        changed()
    }

    override fun access(): ContentAccess {
        val access = deviceAccess()
        return if (access == ContentAccess.AVAILABLE && state.get().failed) ContentAccess.UNAVAILABLE else access
    }

    private fun changed() {
        check(Looper.myLooper() == Looper.getMainLooper())
        if (listeners.isEmpty() || notificationPending) return
        notificationPending = true
        handler.post(notifyListeners)
    }

    private fun deviceAccess(): ContentAccess {
        if (Build.VERSION.SDK_INT < 26) return ContentAccess.UNSUPPORTED
        return try {
            when {
                context.packageManager.resolveContentProvider(TvContract.AUTHORITY, 0) == null -> ContentAccess.UNAVAILABLE
                context.checkSelfPermission(READ_LISTINGS) != PackageManager.PERMISSION_GRANTED -> ContentAccess.PERMISSION_REQUIRED
                else -> ContentAccess.AVAILABLE
            }
        } catch (_: RuntimeException) {
            ContentAccess.UNAVAILABLE
        }
    }

    override fun read(stopped: () -> Boolean): ContentCatalog {
        val before = state.get()
        if (Looper.myLooper() == Looper.getMainLooper() || stopped() || deviceAccess() != ContentAccess.AVAILABLE) return ContentCatalog()
        val stop = Stop()
        val signal = CancellationSignal()
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        val ended = { stop.isStopped || stopped() || System.nanoTime() >= deadline }
        return try {
            // CursorWindow refills and close can call the remote provider too. Keep the ENTIRE
            // traversal on the outside thread, not just ContentResolver.query.
            val result = outsideCalls.call(stop, timeoutMs, close = {}, stopped = stopped) {
                readCatalog(signal, ended)
            }
            readAccess(before, failed = false)
            if (ended()) ContentCatalog() else result
        } catch (_: OutsideCallEnded) {
            readAccess(before, failed = !stopped())
            ContentCatalog()
        } catch (_: IOException) {
            readAccess(before, failed = !stopped())
            ContentCatalog()
        } catch (_: RuntimeException) {
            readAccess(before, failed = !stopped())
            ContentCatalog()
        } finally {
            val cancelled = ended()
            stop.stop()
            if (cancelled) {
                // Cancellation itself can make a synchronous Binder call into the provider.
                // It must not hold the Jobs thread either; the shared bound still applies.
                runCatching { outsideCalls.call(Stop(), 50, close = {}) { signal.cancel() } }
            }
        }
    }

    private fun readAccess(before: AccessState, failed: Boolean) {
        // Keep the token for an unchanged result: another failing read must not invalidate
        // the first failure's notification while it is still queued on main.
        if (before.failed == failed) return
        val after = AccessState(failed)
        if (state.compareAndSet(before, after)) {
            handler.post {
                // A refresh, provider change or newer read may have superseded this result.
                if (state.get() === after) changed()
            }
        }
    }

    private fun readCatalog(signal: CancellationSignal, ended: () -> Boolean): ContentCatalog {
        val watchNext = mutableListOf<ContentProgram>()
        rows(WATCH_NEXT, WATCH_COLUMNS, signal, ended) { row ->
            if (watchNext.size < MAX_WATCH_NEXT && row.visible()) {
                val type = when (row.number("watch_next_type")) {
                    0L -> WatchNextType.CONTINUE
                    1L -> WatchNextType.NEXT
                    2L -> WatchNextType.NEW
                    3L -> WatchNextType.WATCHLIST
                    else -> null
                }
                if (type != null) row.program(type)?.let { watchNext += it }
            }
        }
        val channels = linkedMapOf<Long, ContentChannel>()
        rows(CHANNELS, CHANNEL_COLUMNS, signal, ended) { row ->
            // Channel browsable belongs to the system home screen, not Luncher's local choices.
            if (channels.size < MAX_CHANNELS && row.number("searchable") == 1L && row.text("type") == "TYPE_PREVIEW") {
                val id = row.number("_id")?.takeIf { it >= 0 }
                val owner = row.text("package_name")?.takeIf(::validContentPackage)
                if (id != null && owner != null) {
                    channels[id] = ContentChannel(id, owner, row.text("display_name").orEmpty(), emptyList())
                }
            }
        }
        val programs = mutableMapOf<Long, MutableList<ContentProgram>>()
        var programCount = 0
        rows(PREVIEW, PREVIEW_COLUMNS, signal, ended) { row ->
            val channelId = row.number("channel_id")
            val channel = channelId?.let { channels[it] }
            if (channel != null && row.visible()) {
                val entries = programs.getOrPut(channel.id) { mutableListOf() }
                if (entries.size < MAX_CHANNEL_PROGRAMS && programCount < MAX_PREVIEW_PROGRAMS) {
                    row.program(null)?.takeIf { it.packageName == channel.packageName }?.let {
                        entries += it
                        programCount++
                    }
                }
            }
        }
        return ContentCatalog(watchNext.toList(), channels.values.map { it.copy(programs = programs[it.id]?.toList().orEmpty()) })
    }

    private fun rows(uri: Uri, projection: Array<String>, signal: CancellationSignal, ended: () -> Boolean, read: (Row) -> Unit) {
        if (ended()) throw IOException("Content read ended")
        // AOSP rejects SQL selection from non-privileged readers, even with READ_TV_LISTINGS.
        // No selection, selectionArgs or sortOrder; searchable/browsable are checked locally.
        val cursor = resolver.query(uri, projection, null, null, null, signal) ?: throw IOException("No TV listings")
        cursor.use {
            val row = Row(it)
            var scanned = 0
            while (scanned < MAX_SCANNED) {
                if (ended()) throw IOException("Content read ended")
                if (!it.moveToNext()) break
                scanned++
                read(row)
            }
        }
    }

    override fun addListener(listener: () -> Unit) {
        check(Looper.myLooper() == Looper.getMainLooper())
        if (listeners.add(listener) && listeners.size == 1) updateObservation()
    }

    override fun removeListener(listener: () -> Unit) {
        check(Looper.myLooper() == Looper.getMainLooper())
        listeners -= listener
        if (listeners.isEmpty()) {
            updateObservation()
            handler.removeCallbacks(notifyListeners)
            notificationPending = false
        }
    }

    private fun updateObservation(access: ContentAccess = deviceAccess()) {
        val wanted = listeners.isNotEmpty() && access == ContentAccess.AVAILABLE
        if (observing && !wanted) {
            runCatching { resolver.unregisterContentObserver(observer) }
            observing = false
        }
        if (!wanted || observing) return
        try {
            for (uri in listOf(WATCH_NEXT, CHANNELS, PREVIEW)) resolver.registerContentObserver(uri, true, observer)
            observing = true
        } catch (_: RuntimeException) {
            runCatching { resolver.unregisterContentObserver(observer) }
        }
    }

    private class Row(private val cursor: Cursor) {
        private fun posterAspectRatio(): Float? {
            if (Build.VERSION.SDK_INT < 26) return null
            return when (number("poster_art_aspect_ratio")) {
                TvContract.PreviewPrograms.ASPECT_RATIO_16_9.toLong() -> 16f / 9f
                TvContract.PreviewPrograms.ASPECT_RATIO_3_2.toLong() -> 3f / 2f
                TvContract.PreviewPrograms.ASPECT_RATIO_4_3.toLong() -> 4f / 3f
                TvContract.PreviewPrograms.ASPECT_RATIO_1_1.toLong() -> 1f
                TvContract.PreviewPrograms.ASPECT_RATIO_2_3.toLong() -> 2f / 3f
                else -> null
            }
        }

        fun text(column: String): String? = try {
            val index = cursor.getColumnIndex(column)
            if (index < 0 || cursor.isNull(index)) null else cursor.getString(index)?.takeIf { it.length <= MAX_TEXT }
        } catch (_: RuntimeException) { null }

        private fun optionalText(column: String): String? = text(column)?.takeIf { it.isNotBlank() }

        // getLong silently turns a malformed string into 0 on some cursors. Parse strictly.
        fun number(column: String): Long? = text(column)?.toLongOrNull()
        fun visible(): Boolean = number("searchable") == 1L && number("browsable") == 1L

        fun program(type: WatchNextType?): ContentProgram? {
            val id = number("_id")?.takeIf { it >= 0 } ?: return null
            val owner = text("package_name")?.takeIf(::validContentPackage) ?: return null
            val title = text("title")?.takeIf { it.isNotBlank() } ?: return null
            val intent = text("intent_uri")?.takeIf { it.isNotBlank() } ?: return null
            return ContentProgram(
                id, owner, title, intent,
                posterUri = optionalText("poster_art_uri"),
                thumbnailUri = optionalText("thumbnail_uri"),
                watchNextType = type,
                lastEngagementTime = number("last_engagement_time_utc_millis")?.coerceAtLeast(0) ?: 0,
                weight = number("weight")?.coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong())?.toInt() ?: 0,
                playbackPositionMillis = number("last_playback_position_millis")?.coerceAtLeast(0) ?: 0,
                durationMillis = number("duration_millis")?.coerceAtLeast(0) ?: 0,
                logoUri = optionalText("logo_uri"),
                description = optionalText("short_description") ?: optionalText("long_description"),
                episodeTitle = optionalText("episode_title"),
                seasonNumber = optionalText("season_display_number"),
                episodeNumber = optionalText("episode_display_number"),
                releaseDate = optionalText("release_date"),
                contentId = optionalText("content_id"),
                isEpisode = Build.VERSION.SDK_INT >= 26 && number("type") == TvContract.PreviewPrograms.TYPE_TV_EPISODE.toLong(),
                posterAspectRatio = posterAspectRatio(),
            )
        }
    }

    private companion object {
        const val READ_LISTINGS = "android.permission.READ_TV_LISTINGS"
        const val MAX_SCANNED = 2_000
        const val MAX_WATCH_NEXT = 200
        const val MAX_CHANNELS = 60
        const val MAX_CHANNEL_PROGRAMS = 40
        const val MAX_PREVIEW_PROGRAMS = 600
        const val MAX_TEXT = 8_192
        // API 26 TvContract columns, including read-only program browsable. AOSP's channel,
        // preview and Watch Next projection maps expose each of these to ordinary readers.
        val WATCH_NEXT: Uri = Uri.parse("content://android.media.tv/watch_next_program")
        val CHANNELS: Uri = Uri.parse("content://android.media.tv/channel")
        val PREVIEW: Uri = Uri.parse("content://android.media.tv/preview_program")
        val BASE_COLUMNS = arrayOf(
            "_id", "package_name", "title", "intent_uri", "poster_art_uri", "thumbnail_uri", "searchable", "browsable",
            "last_playback_position_millis", "duration_millis", "logo_uri", "short_description", "long_description",
            "episode_title", "season_display_number", "episode_display_number", "release_date", "content_id", "type",
            "poster_art_aspect_ratio",
        )
        val WATCH_COLUMNS = BASE_COLUMNS + arrayOf("watch_next_type", "last_engagement_time_utc_millis")
        val PREVIEW_COLUMNS = BASE_COLUMNS + arrayOf("channel_id", "weight")
        val CHANNEL_COLUMNS = arrayOf("_id", "package_name", "display_name", "type", "searchable")
    }
}

internal fun validContentPackage(value: String): Boolean = value.length <= 255 &&
    value.split('.').all { part -> part.isNotEmpty() && part.first().isLetter() && part.all { it.isLetterOrDigit() || it == '_' } }
