package com.luncher.domain.content

import com.luncher.domain.apps.FakeInstalledApps.Companion.app
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class ContentSourcesTest {
    private val one = ContentChannel(1, "com.example.movies", "Picks", emptyList())
    private val two = one.copy(id = 2, title = "Classics")
    private val three = one.copy(packageName = "com.example.news")
    private val channels = listOf(one, two, three)

    @Test
    fun `sources list only publishers once including those with no launcher activity`() {
        val movies = app("movies")
        val names = contentSourceNames(listOf(app("news"), movies,
            movies.copy(label = "Z Movies", launchable = movies.launchable.copy(activityName = "Other"))), "luncher", Locale.US)
        val card = ContentProgram(1, movies.launchable.packageName, "Film", "movies://film")
        val catalog = ContentCatalog(watchNext = listOf(card, card, card.copy(packageName = "no.launcher"),
            card.copy(packageName = "luncher"), card.copy(packageName = "")))
        assertEquals(listOf(ContentSource(movies.launchable.packageName, "Movies"), ContentSource("no.launcher", "no.launcher")),
            watchNextSources(catalog, names, "luncher", Locale.US))
    }

    @Test
    fun `channel submenu keeps empty disabled channels but excludes the launcher and duplicate identities`() {
        val catalog = ContentCatalog(channels = channels + one + one.copy(packageName = "luncher") + one.copy(packageName = ""))
        val preferences = ContentPreferences(disabledChannelSources = setOf(one.packageName), channelOrder = listOf(three.identity))
        assertEquals(listOf(three, one, two), channelSources(catalog, preferences, emptyMap(), "luncher"))
    }

    @Test
    fun `moving a disabled channel stores its new position without altering choices`() {
        val preferences = ContentPreferences(channelOverrides = mapOf(two.identity to false))
        val moved = preferences.movedChannel(channels, two.identity, -1)
        assertEquals(listOf(two.identity, one.identity, three.identity), moved.channelOrder)
        assertEquals(preferences.channelOverrides, moved.channelOverrides)
        assertEquals(listOf(two, one, three), orderedChannels(channels, moved.channelOrder, emptyMap()))
    }

    @Test
    fun `moves keep absent identities for their return and append newly published channels`() {
        val absent = ChannelId("absent", 10)
        val preferences = ContentPreferences(channelOrder = listOf(one.identity, absent, two.identity, three.identity))
        val moved = preferences.movedChannel(channels, two.identity, -1)
        assertEquals(listOf(two.identity, absent, one.identity, three.identity), moved.channelOrder)
        val returned = ContentChannel(absent.id, absent.packageName, "Returned", emptyList())
        val new = one.copy(id = 9)
        assertEquals(listOf(two, returned, one, three, new), orderedChannels(channels + new + returned, moved.channelOrder, emptyMap()))
    }

    @Test
    fun `moving among home rows skips unshown channels without dropping their saved positions`() {
        val preferences = ContentPreferences(channelOrder = listOf(one.identity, two.identity, three.identity),
            channelOverrides = mapOf(two.identity to false))
        val moved = preferences.movedChannel(listOf(one, three), one.identity, 1)
        assertEquals(listOf(three.identity, two.identity, one.identity), moved.channelOrder)
        assertEquals(preferences.channelOverrides, moved.channelOverrides)
        assertEquals(preferences, moved.movedChannel(listOf(three, one), one.identity, -1))
    }

    @Test
    fun `moves stop at either edge and ignore unknown rows or directions`() {
        val preferences = ContentPreferences()
        assertSame(preferences, preferences.movedChannel(channels, one.identity, -1))
        assertSame(preferences, preferences.movedChannel(channels, three.identity, 1))
        assertSame(preferences, preferences.movedChannel(channels, ChannelId("missing", 1), 1))
        assertSame(preferences, preferences.movedChannel(channels, two.identity, 2))
    }
}
