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
        assertTrue(defaults.dismissedPrograms.isEmpty())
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
    fun `only channel rows carry their publishers channel identity even for programs in both streams`() {
        val shared = program(1)
        val catalog = ContentCatalog(listOf(shared), listOf(
            ContentChannel(7, "tv.movies", "Picks", listOf(shared)),
            ContentChannel(7, "tv.series", "Picks", listOf(program(2, "tv.series"))),
        ))
        assertEquals(listOf(null, ChannelId("tv.movies", 7), ChannelId("tv.series", 7)), rows(catalog).map { it.channel })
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
    fun `individual channels override a legacy app exclusion without enabling siblings or new channels`() {
        val first = ContentChannel(1, "tv.movies", "First", listOf(program(1)))
        val second = first.copy(id = 2, title = "Second")
        val third = first.copy(id = 3, title = "New")
        val other = first.copy(packageName = "tv.series", programs = listOf(program(1, "tv.series")))
        val catalog = ContentCatalog(channels = listOf(first, second, third, other))
        val legacy = ContentPreferences(channelsEnabled = true, disabledChannelSources = setOf("tv.movies"))
        assertEquals(listOf("channel:tv.series:1"), rows(catalog, legacy).map { it.id })
        val enabled = legacy.toggledChannel(first.identity)
        assertEquals(setOf("tv.movies"), enabled.disabledChannelSources)
        assertEquals(listOf("channel:tv.movies:1", "channel:tv.series:1"), rows(catalog, enabled).map { it.id })
        assertFalse(enabled.channelEnabled(second.identity))
        assertFalse(enabled.channelEnabled(third.identity))
        assertTrue(enabled.channelEnabled(other.identity))
        assertFalse(enabled.toggledChannel(first.identity).channelEnabled(first.identity))
    }

    @Test
    fun `saved channel order applies before row limits and never moves Watch Next`() {
        val channels = (1L..20).map { ContentChannel(it, "tv.movies", "Films", listOf(program(it))) }
        val preferences = ContentPreferences(true, true, channelOrder = listOf(channels.last().identity, channels.first().identity))
        val result = rows(ContentCatalog(listOf(program(1)), channels.reversed()), preferences)
        assertEquals(listOf("watch_next", "channel:tv.movies:20", "channel:tv.movies:1", "channel:tv.movies:2"), result.take(4).map { it.id })
        assertEquals(MAX_CONTENT_ROWS, result.size)
    }

    @Test
    fun `channel order and choices are scoped to owner and duplicate channels make one row`() {
        val one = ContentChannel(1, "tv.movies", "Movies", listOf(program(1)))
        val two = one.copy(packageName = "tv.series", programs = listOf(program(1, "tv.series")))
        val catalog = ContentCatalog(channels = listOf(one, two, one))
        val preferences = ContentPreferences(channelsEnabled = true, channelOrder = listOf(two.identity),
            channelOverrides = mapOf(one.identity to false))
        assertEquals(listOf("channel:tv.series:1"), rows(catalog, preferences).map { it.id })
        assertEquals(listOf(two, one), orderedChannels(catalog.channels, preferences.channelOrder, sources))
    }

    @Test
    fun `dismissals are isolated by publishing app and table for content ids and fallback actions`() {
        for (identity in listOf(null, "movie:one")) {
            val watch = program(1).copy(contentId = identity)
            val preview = watch.copy(watchNextType = null)
            val otherWatch = watch.copy(packageName = "tv.series")
            val otherPreview = preview.copy(packageName = "tv.series")
            val catalog = ContentCatalog(listOf(watch, otherWatch), listOf(
                ContentChannel(1, "tv.movies", "Films", listOf(preview)),
                ContentChannel(1, "tv.series", "Films", listOf(otherPreview)),
            ))
            val enabled = ContentPreferences(true, true)
            val removedWatch = rows(catalog, enabled.copy(dismissedPrograms = setOf(watch.dismissal())))
            assertEquals(listOf(otherWatch, preview, otherPreview), removedWatch.flatMap { it.programs })
            val removedPreview = rows(catalog, enabled.copy(dismissedPrograms = setOf(preview.dismissal())))
            assertEquals(listOf(watch, otherWatch, otherPreview), removedPreview.flatMap { it.programs })
            assertEquals(listOf(watch, otherWatch, preview, otherPreview), rows(catalog, enabled).flatMap { it.programs })
        }
    }

    @Test
    fun `dismissals survive republished row ids and changed actions when a content id exists`() {
        val watch = program(1).copy(contentId = "movie:one")
        val preview = watch.copy(watchNextType = null)
        val preferences = ContentPreferences(true, true, dismissedPrograms = setOf(watch.dismissal(), preview.dismissal()))
        val refreshed = watch.copy(id = 500, title = "Republished", intentUri = "movies://new-action", watchNextType = WatchNextType.NEXT)
        val catalog = ContentCatalog(listOf(refreshed), listOf(
            ContentChannel(20, "tv.movies", "New channel", listOf(refreshed.copy(id = 900, watchNextType = null))),
        ))
        assertTrue(rows(catalog, preferences).isEmpty())
        assertEquals(2, rows(catalog).size)
    }

    @Test
    fun `fallback dismissals survive refreshed rows with the same intent and leave other intents visible`() {
        val watch = program(1).copy(contentId = " ")
        val preview = watch.copy(watchNextType = null)
        val preferences = ContentPreferences(true, true, dismissedPrograms = setOf(watch.dismissal(), preview.dismissal()))
        val refreshed = watch.copy(id = 100, title = "Republished", contentId = null)
        val different = refreshed.copy(id = 101, intentUri = "movies://different")
        val catalog = ContentCatalog(listOf(refreshed, different), listOf(ContentChannel(1, "tv.movies", "Films", listOf(
            refreshed.copy(watchNextType = null), different.copy(watchNextType = null),
        ))))
        assertEquals(listOf(different, different.copy(watchNextType = null)), rows(catalog, preferences).flatMap { it.programs })
    }

    @Test
    fun `dismissals are removed before card limits and empty rows are omitted`() {
        val programs = (1L..21L).map { program(it) }
        val preferences = ContentPreferences(true, true, dismissedPrograms = setOf(programs.first().dismissal()))
        assertEquals(programs.drop(1), rows(ContentCatalog(programs), preferences).single().programs)
        val preview = program(100, type = null)
        val catalog = ContentCatalog(channels = listOf(
            ContentChannel(1, "tv.movies", "Removed", listOf(preview)),
            ContentChannel(2, "tv.movies", "Kept", listOf(program(101, type = null))),
        ))
        assertEquals(listOf("channel:tv.movies:2"), rows(catalog,
            preferences.copy(dismissedPrograms = setOf(preview.dismissal()))).map { it.id })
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
