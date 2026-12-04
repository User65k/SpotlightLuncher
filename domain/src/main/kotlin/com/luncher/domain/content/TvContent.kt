package com.luncher.domain.content

/** Whether the device's TV listings can be read. HOME status alone does not grant access. */
enum class ContentAccess { UNSUPPORTED, PERMISSION_REQUIRED, AVAILABLE, UNAVAILABLE }

enum class WatchNextType { CONTINUE, NEXT, NEW, WATCHLIST }

/** A published card. Its package owns the action; URI strings are untrusted input. */
data class ContentProgram(
    /** Provider row ID, local to its table; not a cross-table content identity. */
    val id: Long,
    val packageName: String,
    val title: String,
    val intentUri: String,
    val posterUri: String? = null,
    val thumbnailUri: String? = null,
    val watchNextType: WatchNextType? = null,
    val lastEngagementTime: Long = 0,
    val weight: Int = 0,
    val playbackPositionMillis: Long = 0,
    val durationMillis: Long = 0,
    val logoUri: String? = null,
    val description: String? = null,
    val episodeTitle: String? = null,
    val seasonNumber: String? = null,
    val episodeNumber: String? = null,
    val releaseDate: String? = null,
    /** Publisher's public content identity, shared by copies; compare only within [packageName]. */
    val contentId: String? = null,
    /** Whether the publisher explicitly marks a TV episode; false also covers an unknown type. */
    val isEpisode: Boolean = false,
    /** Published poster width/height ratio when known and positive; null leaves the UI's default. */
    val posterAspectRatio: Float? = null,
)

data class ContentChannel(
    val id: Long,
    val packageName: String,
    val title: String,
    val programs: List<ContentProgram>,
)

data class ContentCatalog(
    val watchNext: List<ContentProgram> = emptyList(),
    val channels: List<ContentChannel> = emptyList(),
)

/**
 * TV apps' searchable published content, not their private catalog or viewing history.
 * [read] is slow work, called in a job; it must give up when stopped or a provider fails to answer.
 * Listeners run on the main thread, and Android is watched only while there are listeners.
 */
interface TvContent {
    fun access(): ContentAccess

    /** Rechecks access after permission changes or an explicit retry. Always notifies existing listeners on main, even if access is unchanged. */
    fun refresh()

    fun read(stopped: () -> Boolean): ContentCatalog
    fun addListener(listener: () -> Unit)
    fun removeListener(listener: () -> Unit)
}

/**
 * Decodes one untrusted local or remote artwork URI in a cancellable job.
 * The result preserves the picture's aspect ratio within the requested width and height, with
 * each side at least one pixel and no added padding; consumers choose how to fit or crop it.
 */
interface ContentArtwork<Image> {
    fun load(uri: String, width: Int, height: Int, stopped: () -> Boolean): Image?

    /**
     * Forgets cached artwork no eligible published program names any more, in a cancellable job.
     * Supply the full current catalog's [contentArtworkUris], not just the visible rows or slides.
     * Do not prune against an initial empty catalog while its first read is still pending.
     */
    fun retain(uris: Set<String>, stopped: () -> Boolean)
}

/** Loads a publisher's application logo, or its icon, fitted within a square of the requested size in a cancellable job. */
interface ContentSourceImages<Image> {
    fun load(packageName: String, size: Int, stopped: () -> Boolean): Image?
}

/** Opens a card only in the publishing app, without forwarding URI grants or arbitrary tasks. */
interface ContentLauncher {
    fun open(program: ContentProgram): Boolean
}
