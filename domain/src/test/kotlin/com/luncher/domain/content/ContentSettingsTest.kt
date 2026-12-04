package com.luncher.domain.content

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ContentSettingsTest {
    private fun program(id: Long, owner: String = "tv.movies", type: WatchNextType? = WatchNextType.CONTINUE) =
        ContentProgram(id, owner, "Film $id", "movies://play/$id", watchNextType = type)

    private val sources = mapOf("tv.movies" to "Movies", "tv.series" to "Series")
    private fun rows(catalog: ContentCatalog, preferences: ContentPreferences = ContentPreferences(true, true),
        excluded: Set<String> = emptySet()) = contentRows(catalog, preferences, "Watch Next", sources, excluded)

    @Test
    fun `both content streams are opt in and every Watch Next type is initially offered`() {
        val defaults = ContentPreferences()
        assertFalse(defaults.watchNextEnabled)
        assertFalse(defaults.channelsEnabled)
        assertEquals(WatchNextType.entries.toSet(), defaults.watchNextTypes)
        assertTrue(rows(ContentCatalog(listOf(program(1))), defaults).isEmpty())
    }

    @Test
    fun `Watch Next sources types and channels are filtered independently`() {
        val movies = program(1)
        val series = program(2, "tv.series", WatchNextType.NEXT)
        val catalog = ContentCatalog(listOf(movies, series), listOf(
            ContentChannel(5, "tv.movies", "Picks", listOf(movies)),
            ContentChannel(6, "tv.series", "Picks", listOf(series)),
        ))
        val preferences = ContentPreferences(true, true,
            disabledWatchNextSources = setOf("tv.movies"), disabledChannelSources = setOf("tv.series"))
        val filtered = rows(catalog, preferences)
        assertEquals(listOf("watch_next", "channel:tv.movies:5"), filtered.map { it.id })
        assertEquals(listOf(series), filtered.first().programs)
        assertEquals(listOf(movies), filtered.last().programs)
        assertEquals("Movies · Picks", filtered.last().title)
        assertEquals(listOf("channel:tv.movies:5"), rows(catalog,
            preferences.copy(watchNextTypes = setOf(WatchNextType.CONTINUE))).map { it.id })
    }

    @Test
    fun `Watch Next is ordered by last engagement with deterministic ties and duplicates removed`() {
        val first = program(1).copy(lastEngagementTime = 20)
        val second = program(2).copy(lastEngagementTime = 10)
        val third = program(3).copy(lastEngagementTime = 10)
        val otherSourceSameId = program(1, "tv.series").copy(lastEngagementTime = 5)
        assertEquals(listOf(first, second, third, otherSourceSameId), rows(ContentCatalog(
            listOf(third, second, first, first, otherSourceSameId))).single().programs)
    }

    @Test
    fun `channel cards use descending weight and do not accept a different owner`() {
        val low = program(1).copy(weight = 1)
        val high = program(2).copy(weight = 10)
        val foreign = program(3, "tv.series")
        val row = rows(ContentCatalog(channels = listOf(
            ContentChannel(1, "tv.movies", "", listOf(low, foreign, high, high)),
        ))).single()
        assertEquals("Movies", row.title)
        assertEquals(listOf(high, low), row.programs)
    }

    @Test
    fun `excluded sources missing actions and empty channels make no rows`() {
        val catalog = ContentCatalog(listOf(program(1), program(2).copy(title = " "),
            program(3).copy(intentUri = ""), program(4, "")), listOf(
            ContentChannel(1, "tv.movies", "Films", listOf(program(1))),
            ContentChannel(2, "tv.series", "Empty", emptyList()),
        ))
        assertTrue(rows(catalog, excluded = setOf("tv.movies")).isEmpty())
    }

    @Test
    fun `unknown Watch Next types do not appear but preview cards need no Watch Next type`() {
        val card = program(1, type = null)
        val result = rows(ContentCatalog(listOf(card), listOf(ContentChannel(1, "tv.movies", "Films", listOf(card)))))
        assertEquals(listOf("channel:tv.movies:1"), result.map { it.id })
    }

    @Test
    fun `each stream can be disabled without losing the other or changing stored filters`() {
        val card = program(1)
        val catalog = ContentCatalog(listOf(card), listOf(ContentChannel(1, "tv.movies", "Films", listOf(card))))
        assertEquals(listOf("watch_next"), rows(catalog, ContentPreferences(watchNextEnabled = true)).map { it.id })
        assertEquals(listOf("channel:tv.movies:1"), rows(catalog, ContentPreferences(channelsEnabled = true)).map { it.id })
        assertTrue(rows(catalog, ContentPreferences(watchNextEnabled = true, watchNextTypes = emptySet())).isEmpty())
    }

    @Test
    fun `rendered rows and card counts are bounded even with a large published catalog`() {
        val programs = (1L..100).map { program(it) }
        val catalog = ContentCatalog(programs, (1L..100).map { ContentChannel(it, "tv.movies", "Films", programs) })
        val result = rows(catalog)
        assertEquals(MAX_CONTENT_ROWS, result.size)
        assertTrue(result.all { it.programs.size == MAX_PROGRAMS_PER_ROW })
    }

    @Test
    fun `channel ids include the owner and missing source names use the package`() {
        val one = ContentChannel(1, "tv.movies", "Films", listOf(program(1)))
        val two = ContentChannel(1, "unknown.app", "Films", listOf(program(1, "unknown.app")))
        val result = rows(ContentCatalog(channels = listOf(two, one)))
        assertEquals(2, result.map { it.id }.distinct().size)
        assertEquals("unknown.app · Films", result.last().title)
    }
}
