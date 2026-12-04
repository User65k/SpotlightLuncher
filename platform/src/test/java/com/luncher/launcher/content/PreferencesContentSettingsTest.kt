package com.luncher.launcher.content

import android.content.Context
import com.luncher.domain.content.ContentPreferences
import com.luncher.domain.content.WatchNextType
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class PreferencesContentSettingsTest {

    private val context = RuntimeEnvironment.getApplication()
    private val stored = context.getSharedPreferences("content", Context.MODE_PRIVATE)

    @Test
    fun `both feeds are opt-in and all watch next types default on`() {
        assertEquals(ContentPreferences(), PreferencesContentSettings(context).read())
    }

    @Test
    fun `round trips every typed field including an empty type set`() {
        for (types in listOf(WatchNextType.entries.toSet(), setOf(WatchNextType.NEXT, WatchNextType.WATCHLIST), emptySet())) {
            val value = ContentPreferences(true, true, setOf("com.a", "com.b"), setOf("com.c"), types)
            PreferencesContentSettings(context).save(value)
            assertEquals(value, PreferencesContentSettings(context).read())
        }
    }

    @Test
    fun `reads the released storage format without relying on its writer`() {
        stored.edit()
            .putBoolean("watch_next_enabled", true)
            .putBoolean("channels_enabled", true)
            .putStringSet("disabled_watch_next_sources", setOf("com.movies"))
            .putStringSet("disabled_channel_sources", setOf("com.sports"))
            .putStringSet("watch_next_types", setOf("CONTINUE", "NEW", "FUTURE_TYPE"))
            .apply()
        assertEquals(
            ContentPreferences(true, true, setOf("com.movies"), setOf("com.sports"), setOf(WatchNextType.CONTINUE, WatchNextType.NEW)),
            PreferencesContentSettings(context).read(),
        )
    }

    @Test
    fun `wrong stored types fall back independently without losing other values`() {
        stored.edit().putString("watch_next_enabled", "true").putBoolean("channels_enabled", true)
            .putInt("watch_next_types", 1).putString("disabled_channel_sources", "wrong").apply()
        assertEquals(ContentPreferences(channelsEnabled = true), PreferencesContentSettings(context).read())
    }

    @Test
    fun `tells each listener once only for a changed value and removes it`() {
        val settings = PreferencesContentSettings(context)
        var calls = 0
        val listener = { calls++; assertEquals(true, settings.read().watchNextEnabled) }
        settings.addListener(listener)
        settings.addListener(listener)
        settings.save(ContentPreferences())
        settings.save(ContentPreferences(watchNextEnabled = true))
        settings.save(ContentPreferences(watchNextEnabled = true))
        assertEquals(1, calls)
        settings.removeListener(listener)
        settings.save(ContentPreferences())
        assertEquals(1, calls)
    }

    @Test
    fun `saved sets are snapshots not mutable aliases`() {
        val sources = mutableSetOf("com.movies")
        val types = mutableSetOf(WatchNextType.CONTINUE)
        val settings = PreferencesContentSettings(context)
        settings.save(ContentPreferences(disabledWatchNextSources = sources, watchNextTypes = types))
        sources.clear()
        types.clear()
        assertEquals(setOf("com.movies"), settings.read().disabledWatchNextSources)
        assertEquals(setOf(WatchNextType.CONTINUE), settings.read().watchNextTypes)
        assertEquals(settings.read(), PreferencesContentSettings(context).read())
    }
}
