package com.luncher.domain.content

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ContentArtworkUrisTest {
    private val enabled = ContentPreferences(watchNextEnabled = true, channelsEnabled = true)

    private fun program(id: Long, owner: String = "tv.movies", type: WatchNextType? = WatchNextType.CONTINUE) =
        ContentProgram(id, owner, "Film $id", "movies://play/$id", posterUri = "poster:$owner:$id",
            thumbnailUri = "thumbnail:$owner:$id", logoUri = "logo:$owner:$id", watchNextType = type)

    private fun artwork(program: ContentProgram) = setOf(program.posterUri!!, program.thumbnailUri!!, program.logoUri!!)
    private fun channel(id: Long, vararg programs: ContentProgram) = ContentChannel(id, "tv.movies", "Picks", programs.toList())

    @Test
    fun `both feeds are opt in and retain each kind of artwork independently`() {
        val watch = program(1)
        val preview = program(2, type = null)
        val catalog = ContentCatalog(listOf(watch), listOf(channel(1, preview)))
        assertTrue(contentArtworkUris(catalog, ContentPreferences()).isEmpty())
        assertEquals(artwork(watch), contentArtworkUris(catalog, enabled.copy(channelsEnabled = false)))
        assertEquals(artwork(preview), contentArtworkUris(catalog, enabled.copy(watchNextEnabled = false)))
        assertEquals(artwork(watch) + artwork(preview), contentArtworkUris(catalog, enabled))
        val logoOnly = preview.copy(posterUri = null, thumbnailUri = " ")
        assertEquals(setOf(logoOnly.logoUri), contentArtworkUris(ContentCatalog(channels = listOf(channel(1, logoOnly))), enabled))
    }

    @Test
    fun `retention includes all eligible programs past row card and Featured limits`() {
        val watch = (1L..40L).map { program(it, type = WatchNextType.NEW) }
        val channels = (1L..20L).map { id ->
            ContentChannel(id, "tv.movies", "Picks", (1L..30L).map { program(id * 100 + it, type = null) })
        }
        val catalog = ContentCatalog(watch, channels)
        val expected = (watch + channels.flatMap { it.programs }).flatMap(::artwork).toSet()
        assertEquals(expected, contentArtworkUris(catalog, enabled))
        assertTrue(expected.size > contentRows(catalog, enabled, "Watch Next", emptyMap()).flatMap { it.programs }.flatMap(::artwork).toSet().size)
        assertTrue(expected.size > featuredPrograms(catalog, enabled).flatMap(::artwork).toSet().size)
    }

    @Test
    fun `Watch Next honors source type exclusions usable fields and local removals`() {
        val keep = program(1)
        val dismissed = program(2)
        val programs = listOf(keep, dismissed, program(3, "tv.disabled"), program(4, "tv.hidden"),
            program(5, type = WatchNextType.NEW), program(6, type = null), program(7, ""),
            program(8).copy(title = " "), program(9).copy(intentUri = ""))
        val preferences = enabled.copy(disabledWatchNextSources = setOf("tv.disabled"),
            watchNextTypes = setOf(WatchNextType.CONTINUE), dismissedPrograms = setOf(dismissed.dismissal()))
        assertEquals(artwork(keep), contentArtworkUris(ContentCatalog(watchNext = programs), preferences, setOf("tv.hidden")))
        assertTrue(contentArtworkUris(ContentCatalog(watchNext = programs), preferences.copy(watchNextTypes = emptySet())).isEmpty())
    }

    @Test
    fun `channels honor ownership legacy exclusions explicit choices hidden apps and local removals`() {
        val keep = program(1, type = null)
        val dismissed = program(2, type = null)
        val foreign = program(3, owner = "tv.foreign", type = null)
        val other = program(4, owner = "tv.other", type = null)
        val catalog = ContentCatalog(channels = listOf(
            channel(1, keep, dismissed, foreign, program(5, type = null).copy(title = " "),
                program(6, type = null).copy(intentUri = "")),
            channel(2, program(7, type = null)),
            ContentChannel(1, "tv.other", "Other", listOf(other)),
            ContentChannel(1, "", "No owner", listOf(program(8, owner = "", type = null))),
        ))
        val preferences = enabled.copy(disabledChannelSources = setOf("tv.movies"),
            channelOverrides = mapOf(ChannelId("tv.movies", 1) to true), dismissedPrograms = setOf(dismissed.dismissal()))
        assertEquals(artwork(keep) + artwork(other), contentArtworkUris(catalog, preferences))
        assertEquals(artwork(keep), contentArtworkUris(catalog, preferences, setOf("tv.other")))
        assertEquals(artwork(other), contentArtworkUris(catalog,
            preferences.copy(channelOverrides = mapOf(ChannelId("tv.movies", 1) to false))))
    }

    @Test
    fun `shared URI survives removal or disabling until its last eligible program disappears`() {
        val watch = program(1).copy(posterUri = "shared", thumbnailUri = null, logoUri = null)
        val preview = program(2, type = null).copy(posterUri = null, thumbnailUri = "shared", logoUri = "shared")
        val catalog = ContentCatalog(listOf(watch), listOf(channel(1, preview), channel(2, preview.copy(id = 3))))
        assertEquals(setOf("shared"), contentArtworkUris(catalog, enabled))
        val oneChannelOff = enabled.copy(watchNextEnabled = false, channelOverrides = mapOf(ChannelId("tv.movies", 1) to false))
        assertEquals(setOf("shared"), contentArtworkUris(catalog, oneChannelOff))
        assertTrue(contentArtworkUris(catalog, oneChannelOff.copy(dismissedPrograms = setOf(preview.dismissal()))).isEmpty())
        assertEquals(setOf("shared"), contentArtworkUris(catalog.copy(channels = emptyList()), enabled))
        assertTrue(contentArtworkUris(ContentCatalog(), enabled).isEmpty())
    }

    @Test
    fun `dismissals remain scoped to their publishing app and provider table`() {
        val watch = program(1).copy(contentId = "same")
        val preview = watch.copy(id = 2, watchNextType = null)
        val other = preview.copy(packageName = "tv.other", posterUri = "other", thumbnailUri = null, logoUri = null)
        val catalog = ContentCatalog(listOf(watch), listOf(channel(1, preview), ContentChannel(1, "tv.other", "", listOf(other))))
        assertEquals(artwork(preview) + "other", contentArtworkUris(catalog,
            enabled.copy(dismissedPrograms = setOf(watch.dismissal()))))
        assertEquals(artwork(watch) + "other", contentArtworkUris(catalog,
            enabled.copy(dismissedPrograms = setOf(preview.dismissal()))))
        assertEquals(setOf("other"), contentArtworkUris(catalog,
            enabled.copy(dismissedPrograms = setOf(watch.dismissal(), preview.dismissal()))))
    }
}
