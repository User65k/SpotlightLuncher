package com.luncher.domain.content

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ContentFakesTest {
    @Test
    fun `settings notify only once for a change and copy the callers sets`() {
        val settings = FakeContentSettings()
        var calls = 0
        val listener = { calls++; Unit }
        settings.addListener(listener)
        val disabled = mutableSetOf("tv.movies")
        val channel = ChannelId("tv.movies", 1)
        val overrides = mutableMapOf(channel to false)
        val order = mutableListOf(channel)
        val removal = DismissedProgram("tv.movies", true, contentId = "movie:one")
        val removed = mutableSetOf(removal)
        val preferences = ContentPreferences(watchNextEnabled = true, disabledWatchNextSources = disabled,
            channelOverrides = overrides, channelOrder = order, dismissedPrograms = removed)
        settings.save(preferences)
        settings.save(preferences)
        assertEquals(1, calls)
        disabled.clear()
        overrides.clear()
        order.clear()
        removed.clear()
        assertEquals(setOf(removal), settings.read().dismissedPrograms)
        assertEquals(mapOf(channel to false), settings.read().channelOverrides)
        assertEquals(listOf(channel), settings.read().channelOrder)
        assertEquals(setOf("tv.movies"), settings.read().disabledWatchNextSources)
        settings.removeListener(listener)
        settings.save(ContentPreferences())
        assertEquals(1, calls)
        assertEquals(0, settings.listenerCount)
    }

    @Test
    fun `content refresh always notifies listeners and reads honor access and cancellation`() {
        val program = ContentProgram(1, "tv.movies", "Film", "movies://film", watchNextType = WatchNextType.CONTINUE)
        val content = FakeTvContent(ContentCatalog(listOf(program)))
        var calls = 0
        val listener = { calls++; Unit }
        content.addListener(listener)
        content.refresh()
        content.refresh()
        assertEquals(2, calls)
        assertEquals(listOf(program), content.read { false }.watchNext)
        assertTrue(content.read { true }.watchNext.isEmpty())
        content.availability = ContentAccess.PERMISSION_REQUIRED
        assertTrue(content.read { false }.watchNext.isEmpty())
        content.removeListener(listener)
        content.refresh()
        assertEquals(2, calls)
    }

    @Test
    fun `artwork retention records independent snapshots without deleting reusable fixtures`() {
        val artwork = FakeContentArtwork(mutableMapOf("poster" to "image"))
        val uris = mutableSetOf("poster")
        artwork.retain(uris) { false }
        uris.clear()
        artwork.retain(emptySet()) { false }
        artwork.retain(setOf("cancelled")) { true }
        assertEquals(listOf(setOf("poster"), emptySet<String>()), artwork.retained)
        assertEquals("image", artwork.load("poster", 160, 90) { false })
    }

    @Test
    fun `artwork and launch fakes record the request without changing its input`() {
        val artwork = FakeContentArtwork(mutableMapOf("https://example.test/film" to "image"))
        assertEquals("image", artwork.load("https://example.test/film", 160, 90) { false })
        assertNull(artwork.load("https://example.test/film", 160, 90) { true })
        assertEquals(2, artwork.requests.size)
        val launcher = FakeContentLauncher(false)
        val program = ContentProgram(1, "tv.movies", "Film", "movies://film")
        assertFalse(launcher.open(program))
        assertEquals(listOf(program), launcher.opened)
    }
}
