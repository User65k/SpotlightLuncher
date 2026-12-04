package com.luncher.domain.content

/** Published listings and access in memory, with explicit change notifications. */
class FakeTvContent(
    var catalog: ContentCatalog = ContentCatalog(),
    var availability: ContentAccess = ContentAccess.AVAILABLE,
) : TvContent {
    private val listeners = linkedSetOf<() -> Unit>()
    val listenerCount: Int get() = listeners.size
    var reads = 0
        private set
    var refreshes = 0
        private set

    override fun access(): ContentAccess = availability
    override fun refresh() { refreshes++; changed() }
    override fun read(stopped: () -> Boolean): ContentCatalog {
        reads++
        return if (stopped() || availability != ContentAccess.AVAILABLE) ContentCatalog() else catalog
    }
    fun changed() { listeners.toList().forEach { it() } }
    override fun addListener(listener: () -> Unit) { listeners += listener }
    override fun removeListener(listener: () -> Unit) { listeners -= listener }
}
