package com.luncher.domain.content

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FeaturedContentTest {
    private val enabled = ContentPreferences(watchNextEnabled = true)

    private fun program(id: Long, owner: String = "tv.movies") = ContentProgram(
        id, owner, "Film $id", "movies://play/$id", posterUri = "content://posters/$id",
        watchNextType = WatchNextType.NEW,
    )

    @Test
    fun `both watch next and its new type must be enabled`() {
        val catalog = ContentCatalog(watchNext = listOf(program(1)))
        assertTrue(featuredPrograms(catalog, ContentPreferences()).isEmpty())
        assertTrue(featuredPrograms(catalog, enabled.copy(watchNextTypes = WatchNextType.entries.toSet() - WatchNextType.NEW)).isEmpty())
        assertTrue(featuredPrograms(catalog, enabled.copy(watchNextTypes = emptySet())).isEmpty())
        assertEquals(catalog.watchNext, featuredPrograms(catalog, enabled.copy(watchNextTypes = setOf(WatchNextType.NEW))))
    }

    @Test
    fun `only new watch next entries are featured never channel programs`() {
        val catalog = ContentCatalog(
            watchNext = WatchNextType.entries.mapIndexed { index, type -> program(index.toLong()).copy(watchNextType = type) } +
                program(9).copy(watchNextType = null),
            channels = listOf(ContentChannel(1, "tv.movies", "New films", listOf(program(10)))),
        )
        assertEquals(listOf(WatchNextType.NEW), featuredPrograms(catalog, enabled).map { it.watchNextType })
        assertEquals(listOf(2L), featuredPrograms(catalog, enabled).map { it.id })
        assertTrue(featuredPrograms(catalog.copy(watchNext = emptyList()), enabled.copy(channelsEnabled = true)).isEmpty())
    }

    @Test
    fun `source choices and screen supplied hidden and own packages are excluded`() {
        val catalog = ContentCatalog(watchNext = listOf(
            program(1, "tv.disabled"), program(2, "tv.hidden"), program(3, "tv.luncher"), program(4),
        ))
        val preferences = enabled.copy(disabledWatchNextSources = setOf("tv.disabled"))
        assertEquals(listOf(program(4)), featuredPrograms(catalog, preferences, setOf("tv.hidden", "tv.luncher")))
    }

    @Test
    fun `channel source exclusions do not hide watch next releases`() {
        val catalog = ContentCatalog(watchNext = listOf(program(1)))
        assertEquals(catalog.watchNext, featuredPrograms(catalog, enabled.copy(disabledChannelSources = setOf("tv.movies"))))
    }

    @Test
    fun `a title action publisher and at least one artwork uri are required`() {
        val valid = program(1)
        val thumbnail = program(2).copy(posterUri = " ", thumbnailUri = "content://thumb/2")
        val catalog = ContentCatalog(watchNext = listOf(
            valid, thumbnail, program(3).copy(title = "\t"), program(4).copy(intentUri = ""),
            program(5, " "), program(6).copy(posterUri = null),
            program(7).copy(posterUri = " ", thumbnailUri = "\n"),
        ))
        assertEquals(listOf(valid, thumbnail), featuredPrograms(catalog, enabled))
    }

    @Test
    fun `duplicates use package and id and keep the first usable publication`() {
        val first = program(1)
        val otherPublisher = program(1, "tv.series")
        val catalog = ContentCatalog(watchNext = listOf(
            first.copy(title = ""), first, first.copy(title = "Duplicate"), otherPublisher,
        ))
        assertEquals(listOf(first, otherPublisher), featuredPrograms(catalog, enabled))
    }

    @Test
    fun `most recent engagement comes first with id ties stable in catalog order`() {
        val sameId = program(1, "tv.series").copy(lastEngagementTime = 20)
        val earlierId = program(1).copy(lastEngagementTime = 20)
        val laterId = program(2).copy(lastEngagementTime = 20)
        val newest = program(3).copy(lastEngagementTime = 30)
        val oldest = program(0)
        val catalog = ContentCatalog(watchNext = listOf(laterId, oldest, sameId, newest, earlierId))
        assertEquals(listOf(newest, sameId, earlierId, laterId, oldest), featuredPrograms(catalog, enabled))
    }

    @Test
    fun `ten releases at most are selected after filtering deduplication and ordering`() {
        val catalog = ContentCatalog(watchNext = listOf(program(0).copy(posterUri = null)) +
            (1L..15).flatMap { id -> List(2) { program(id).copy(lastEngagementTime = id) } })
        assertEquals((15L downTo 6L).toList(), featuredPrograms(catalog, enabled).map { it.id })
    }

    @Test
    fun `no published content means no featured content`() {
        assertTrue(featuredPrograms(ContentCatalog(), enabled).isEmpty())
    }
}
