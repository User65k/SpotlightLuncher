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
    fun `only new watch next entries are featured while channels are disabled`() {
        val catalog = ContentCatalog(
            watchNext = WatchNextType.entries.mapIndexed { index, type -> program(index.toLong()).copy(watchNextType = type) } +
                program(9).copy(watchNextType = null),
            channels = listOf(ContentChannel(1, "tv.movies", "New films", listOf(program(10)))),
        )
        assertEquals(listOf(WatchNextType.NEW), featuredPrograms(catalog, enabled).map { it.watchNextType })
        assertEquals(listOf(2L), featuredPrograms(catalog, enabled).map { it.id })
        assertEquals(listOf(10L), featuredPrograms(catalog.copy(watchNext = emptyList()), enabled.copy(channelsEnabled = true)).map { it.id })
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
    fun `engagement time and id rank candidates with id ties stable in catalog order`() {
        val sameId = program(1, "tv.series").copy(lastEngagementTime = 20)
        val earlierId = program(1).copy(lastEngagementTime = 20)
        val laterId = program(2).copy(lastEngagementTime = 20)
        val newest = program(3).copy(lastEngagementTime = 30)
        val oldest = program(0)
        val catalog = ContentCatalog(watchNext = listOf(laterId, oldest, sameId, newest, earlierId))
        assertEquals(listOf(newest, sameId, earlierId, laterId, oldest), featuredPrograms(catalog, enabled))
    }

    @Test
    fun `watch next releases take app turns in first candidate order until unequal groups are exhausted`() {
        val first = program(1, "tv.series").copy(lastEngagementTime = 60)
        val second = program(2, "tv.series").copy(lastEngagementTime = 50)
        val other = program(3).copy(lastEngagementTime = 40)
        val thirdApp = program(4, "tv.other").copy(lastEngagementTime = 30)
        val otherSecond = program(5).copy(lastEngagementTime = 20)
        val third = program(6, "tv.series").copy(lastEngagementTime = 10)
        val catalog = ContentCatalog(watchNext = listOf(third, otherSecond, thirdApp, other, second, first))

        assertEquals(listOf(first, other, thirdApp, second, otherSecond, third), featuredPrograms(catalog, enabled))
    }

    @Test
    fun `app turns start at the first final candidate not an earlier dismissed publication`() {
        val dismissed = program(1).copy(lastEngagementTime = 50)
        val first = program(2, "tv.series").copy(lastEngagementTime = 40)
        val other = program(3).copy(lastEngagementTime = 30)
        val otherSecond = program(4).copy(lastEngagementTime = 20)
        val second = program(5, "tv.series").copy(lastEngagementTime = 10)
        val catalog = ContentCatalog(watchNext = listOf(dismissed, first, other, otherSecond, second))
        val preferences = enabled.copy(dismissedPrograms = setOf(dismissed.dismissal()))

        assertEquals(listOf(first, other, second, otherSecond), featuredPrograms(catalog, preferences))
    }

    @Test
    fun `the ten release limit is applied before app turns without admitting older publishers`() {
        val catalog = ContentCatalog(watchNext = (1L..9L).map { program(it).copy(lastEngagementTime = 100 - it) } +
            listOf(program(10, "tv.series").copy(lastEngagementTime = 90),
                program(11, "tv.other").copy(lastEngagementTime = 89),
                program(12, "tv.series").copy(lastEngagementTime = 88)))

        assertEquals(listOf(1L, 10L) + (2L..9L).toList(), featuredPrograms(catalog, enabled).map { it.id })
    }

    @Test
    fun `ten releases at most are selected after filtering deduplication and ordering`() {
        val catalog = ContentCatalog(watchNext = listOf(program(0).copy(posterUri = null)) +
            (1L..15).flatMap { id -> List(2) { program(id).copy(lastEngagementTime = id) } })
        assertEquals((15L downTo 6L).toList(), featuredPrograms(catalog, enabled).map { it.id })
    }

    private val channelsOnly = ContentPreferences(channelsEnabled = true)

    private fun channel(id: Long, vararg programs: ContentProgram, owner: String = "tv.movies") =
        ContentChannel(id, owner, "Channel $id", programs.map { it.copy(watchNextType = null) })

    @Test
    fun `channels can feature content independently of watch next and its new filter`() {
        val first = program(1)
        val second = program(2)
        val catalog = ContentCatalog(watchNext = listOf(first), channels = listOf(channel(1, second)))
        val preview = catalog.channels.single().programs.single()
        assertEquals(listOf(preview), featuredPrograms(catalog, channelsOnly))
        assertEquals(listOf(preview), featuredPrograms(catalog, enabled.copy(channelsEnabled = true, watchNextTypes = emptySet())))
        assertEquals(listOf(first, preview), featuredPrograms(catalog, enabled.copy(channelsEnabled = true)))
    }

    @Test
    fun `channel picks take app turns combining sibling channels in saved order and keeping weighted order`() {
        val first = channel(1, program(11), program(12))
        val second = channel(2, program(21, "tv.series"), program(23, "tv.series").copy(weight = 10),
            program(22, "tv.series").copy(weight = 10), owner = "tv.series")
        val third = channel(3, program(31, "tv.other"), owner = "tv.other")
        val sibling = channel(4, program(41, "tv.series"), owner = "tv.series")
        val catalog = ContentCatalog(channels = listOf(first, second, third, sibling))
        val preferences = channelsOnly.copy(channelOrder = listOf(
            ChannelId("tv.series", 2), ChannelId("tv.movies", 1), ChannelId("tv.series", 4), ChannelId("tv.other", 3),
        ))

        assertEquals(listOf(22L, 11L, 31L, 23L, 12L, 21L, 41L), featuredPrograms(catalog, preferences).map { it.id })
    }

    @Test
    fun `watch next and channel candidates share app turns after removing copies`() {
        val fresh = program(1, "tv.series").copy(lastEngagementTime = 30, contentId = "new:one")
        val second = program(2, "tv.series").copy(lastEngagementTime = 20)
        val other = program(3).copy(lastEngagementTime = 10)
        val catalog = ContentCatalog(watchNext = listOf(fresh, second, other), channels = listOf(
            channel(1, program(4, "tv.other"), program(5, "tv.other"), owner = "tv.other"),
            channel(2, program(6)),
            channel(3, program(7, "tv.series"), program(101, "tv.series").copy(contentId = "new:one"), owner = "tv.series"),
        ))
        val preferences = enabled.copy(channelsEnabled = true, channelOrder = listOf(ChannelId("tv.other", 1)))

        assertEquals(listOf(1L, 3L, 4L, 2L, 6L, 5L, 7L), featuredPrograms(catalog, preferences).map { it.id })
    }

    @Test
    fun `channel choices legacy exclusions and hidden packages apply independently of watch next source choices`() {
        val catalog = ContentCatalog(channels = listOf(
            channel(1, program(1)), channel(2, program(2)), channel(3, program(3)),
            channel(4, program(4, "tv.hidden"), owner = "tv.hidden"),
            channel(5, program(5, "tv.luncher"), owner = "tv.luncher"),
            channel(6, program(6, "tv.series"), owner = "tv.series"),
        ))
        val preferences = channelsOnly.copy(
            disabledChannelSources = setOf("tv.movies"),
            channelOverrides = mapOf(ChannelId("tv.movies", 2) to true, ChannelId("tv.series", 6) to false),
            disabledWatchNextSources = setOf("tv.movies"),
        )
        assertEquals(listOf(2L), featuredPrograms(catalog, preferences, setOf("tv.hidden", "tv.luncher")).map { it.id })
    }

    @Test
    fun `four entries per channel follow weight and id after filtering not a per app or overall limit`() {
        val first = channel(1, *arrayOf(
            program(100).copy(weight = 100, posterUri = null),
            program(101).copy(weight = 100, title = " "),
            program(102).copy(weight = 100, intentUri = ""),
            program(103, "tv.intruder").copy(weight = 100),
            program(104).copy(weight = 100, posterUri = " ", thumbnailUri = "\t"),
            program(6).copy(weight = 10), program(2).copy(weight = 10), program(3).copy(weight = 10),
            program(1).copy(weight = 20), program(1).copy(weight = 30), program(4).copy(weight = 10),
        ))
        val second = channel(2, *(11L..16L).map { program(it) }.toTypedArray())
        val third = channel(3, *(21L..26L).map { program(it) }.toTypedArray())
        val catalog = ContentCatalog(channels = listOf(first, second, third))
        assertEquals(listOf(1L, 2L, 3L, 4L, 11L, 12L, 13L, 14L, 21L, 22L, 23L, 24L),
            featuredPrograms(catalog, channelsOnly).map { it.id })
    }

    @Test
    fun `an app keeps saved channel order after its watch next releases without using up their limit`() {
        val catalog = ContentCatalog(
            watchNext = (1L..12L).map { program(it).copy(lastEngagementTime = it) },
            channels = listOf(channel(1, program(21)), channel(2, program(22))),
        )
        val preferences = enabled.copy(channelsEnabled = true, channelOrder = listOf(ChannelId("tv.movies", 2)))
        assertEquals((12L downTo 3L).toList() + listOf(22L, 21L), featuredPrograms(catalog, preferences).map { it.id })
    }

    @Test
    fun `channel copies already in watch next are excluded by content id action or title not table row id`() {
        val watched = program(1).copy(watchNextType = WatchNextType.CONTINUE, contentId = "movie:one")
        val sameContent = program(101).copy(title = "Another label", contentId = "movie:one")
        val sameAction = program(102).copy(title = "Another title", intentUri = watched.intentUri)
        val sameTitle = program(103).copy(title = " film 1 ")
        val sameRowId = program(1).copy(title = "Unrelated movie", intentUri = "movies://other", contentId = "movie:other")
        val remake = program(104).copy(title = watched.title, contentId = "movie:remake")
        val otherPublisher = sameContent.copy(id = 105, packageName = "tv.series")
        val catalog = ContentCatalog(watchNext = listOf(watched), channels = listOf(
            channel(1, sameContent, sameAction, sameTitle, sameRowId, remake),
            channel(2, otherPublisher, owner = "tv.series"),
        ))
        assertEquals(listOf(1L, 105L, 104L), featuredPrograms(catalog, enabled.copy(channelsEnabled = true)).map { it.id })
    }

    @Test
    fun `any enabled watch next type excludes channel copies even beyond the row cap or without artwork`() {
        for (type in WatchNextType.entries) {
            val watched = program(100).copy(watchNextType = type, posterUri = null)
            val catalog = ContentCatalog(
                watchNext = (1L..MAX_PROGRAMS_PER_ROW.toLong()).map { program(it).copy(watchNextType = type) } + watched,
                channels = listOf(channel(1, program(200).copy(intentUri = watched.intentUri))),
            )
            assertTrue(featuredPrograms(catalog, enabled.copy(channelsEnabled = true)).none { it.id == 200L })
        }
    }

    @Test
    fun `channel eligibility tracks watch next master type and source filters`() {
        val watched = program(1).copy(watchNextType = WatchNextType.CONTINUE)
        val catalog = ContentCatalog(watchNext = listOf(watched), channels = listOf(channel(1, watched)))
        val preview = catalog.channels.single().programs.single()
        val both = enabled.copy(channelsEnabled = true)
        assertTrue(featuredPrograms(catalog, both).isEmpty())
        assertEquals(listOf(preview), featuredPrograms(catalog, both.copy(watchNextEnabled = false)))
        assertEquals(listOf(preview), featuredPrograms(catalog, both.copy(watchNextTypes = setOf(WatchNextType.NEW))))
        assertEquals(listOf(preview), featuredPrograms(catalog, both.copy(disabledWatchNextSources = setOf("tv.movies"))))
        val invalid = catalog.copy(watchNext = listOf(watched.copy(intentUri = "")))
        assertEquals(listOf(preview), featuredPrograms(invalid, both))
    }

    @Test
    fun `another episode or a series card is excluded when any episode of its show is in watch next`() {
        val watched = program(1).copy(title = "The Show", episodeTitle = "Pilot", seasonNumber = "1", episodeNumber = "1",
            contentId = "episode:one", watchNextType = WatchNextType.CONTINUE)
        val anotherEpisode = program(2).copy(title = " the show ", episodeTitle = "Finale", seasonNumber = "2", episodeNumber = "8",
            contentId = "episode:eight")
        val seriesCard = program(3).copy(title = "The Show", contentId = "show:one")
        val unrelated = program(4).copy(title = "Other Show", episodeTitle = "Pilot", episodeNumber = "1")
        val otherPublisher = anotherEpisode.copy(id = 5, packageName = "tv.series")
        val catalog = ContentCatalog(watchNext = listOf(watched), channels = listOf(
            channel(1, anotherEpisode, seriesCard, unrelated), channel(2, otherPublisher, owner = "tv.series"),
        ))
        assertEquals(listOf(4L, 5L), featuredPrograms(catalog, enabled.copy(channelsEnabled = true)).map { it.id })
    }

    @Test
    fun `each available episode marker can identify a channel episode of a watched show`() {
        val watched = program(1).copy(title = "The Show", contentId = "episode:one", watchNextType = WatchNextType.NEXT)
        val episodes = listOf(
            program(2).copy(episodeTitle = "Finale"), program(3).copy(seasonNumber = "Specials"),
            program(4).copy(episodeNumber = "Pilot"),
        ).map { it.copy(title = "The Show", contentId = "episode:${it.id}") }
        val catalog = ContentCatalog(watchNext = listOf(watched), channels = listOf(channel(1, *episodes.toTypedArray())))
        assertTrue(featuredPrograms(catalog, enabled.copy(channelsEnabled = true)).isEmpty())
    }

    @Test
    fun `published episode type excludes a watched show even without any optional episode labels`() {
        val watched = program(1).copy(title = "The Show", watchNextType = WatchNextType.CONTINUE, contentId = "episode:one")
        val next = program(2).copy(title = "The Show", contentId = "episode:two")
        val both = enabled.copy(channelsEnabled = true)
        for ((watch, candidate) in listOf(watched.copy(isEpisode = true) to next, watched to next.copy(isEpisode = true))) {
            assertTrue(featuredPrograms(ContentCatalog(watchNext = listOf(watch), channels = listOf(channel(1, candidate))), both).isEmpty())
        }
    }

    @Test
    fun `copies across channels and new releases do not consume the four usable entries of a later channel`() {
        val fresh = program(1).copy(contentId = "new:one")
        val first = program(2).copy(contentId = "movie:two")
        val catalog = ContentCatalog(watchNext = listOf(fresh), channels = listOf(
            channel(1, first),
            channel(2, program(101).copy(contentId = "new:one"), program(102).copy(contentId = "movie:two"),
                *(3L..8L).map { program(it) }.toTypedArray()),
        ))
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L, 6L),
            featuredPrograms(catalog, enabled.copy(channelsEnabled = true)).map { it.id })
    }

    @Test
    fun `watch next and preview row id collisions do not discard distinct featured candidates`() {
        val fresh = program(1).copy(contentId = "movie:new")
        val preview = program(1).copy(title = "Another film", intentUri = "movies://another", contentId = "movie:another")
        val catalog = ContentCatalog(watchNext = listOf(fresh), channels = listOf(channel(1, preview)))
        assertEquals(listOf(fresh, preview.copy(watchNextType = null)),
            featuredPrograms(catalog, enabled.copy(channelsEnabled = true)))
    }

    @Test
    fun `dismissed new releases and channel entries are filtered before their separate limits`() {
        val releases = (1L..11L).map { program(it) }
        val previews = (101L..105L).map { program(it).copy(watchNextType = null) }
        val catalog = ContentCatalog(releases, listOf(channel(1, *previews.toTypedArray())))
        val preferences = enabled.copy(channelsEnabled = true,
            dismissedPrograms = setOf(releases.first().dismissal(), previews.first().dismissal()))
        assertEquals(releases.drop(1) + previews.drop(1), featuredPrograms(catalog, preferences))
    }

    @Test
    fun `featured dismissals stay local to their app and table even when row ids change`() {
        for (identity in listOf(null, "movie:one")) {
            val watch = program(1).copy(contentId = identity)
            val preview = watch.copy(watchNextType = null)
            val otherWatch = watch.copy(packageName = "tv.series")
            val otherPreview = preview.copy(packageName = "tv.series")
            val refreshedWatch = watch.copy(id = 100)
            val refreshedPreview = preview.copy(id = 200)
            val watches = ContentCatalog(watchNext = listOf(refreshedWatch, otherWatch))
            assertEquals(listOf(otherWatch), featuredPrograms(watches,
                enabled.copy(dismissedPrograms = setOf(watch.dismissal()))))
            assertEquals(listOf(otherWatch, refreshedWatch), featuredPrograms(watches,
                enabled.copy(dismissedPrograms = setOf(preview.dismissal()))))
            val previews = ContentCatalog(channels = listOf(
                channel(1, refreshedPreview), channel(2, otherPreview, owner = "tv.series"),
            ))
            assertEquals(listOf(otherPreview), featuredPrograms(previews,
                channelsOnly.copy(dismissedPrograms = setOf(preview.dismissal()))))
            assertEquals(listOf(refreshedPreview, otherPreview), featuredPrograms(previews,
                channelsOnly.copy(dismissedPrograms = setOf(watch.dismissal()))))
        }
    }

    @Test
    fun `dismissed watch next content still blocks channel copies and other episodes of its show`() {
        for (type in listOf(WatchNextType.CONTINUE, WatchNextType.NEW)) {
            val watch = program(1).copy(title = "The Show", contentId = "episode:one", isEpisode = true, watchNextType = type)
            val next = program(2).copy(title = "The Show", contentId = "episode:two", isEpisode = true)
            val series = program(3).copy(title = "The Show", contentId = "show:one")
            val unrelated = program(4).copy(watchNextType = null)
            val catalog = ContentCatalog(listOf(watch), listOf(channel(1, watch.copy(id = 101), next, series, unrelated)))
            val preferences = enabled.copy(channelsEnabled = true, dismissedPrograms = setOf(watch.dismissal()))
            assertEquals(listOf(unrelated), featuredPrograms(catalog, preferences))
            assertEquals(listOf(2L, 3L, 4L, 101L),
                featuredPrograms(catalog, preferences.copy(watchNextEnabled = false)).map { it.id })
        }
    }

    @Test
    fun `no published content means no featured content`() {
        assertTrue(featuredPrograms(ContentCatalog(), enabled).isEmpty())
    }
}
