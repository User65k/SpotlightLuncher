package com.luncher.launcher.content

import android.content.Context
import com.luncher.domain.content.ChannelId
import com.luncher.domain.content.ContentPreferences
import com.luncher.domain.content.channelEnabled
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
            val one = ChannelId("com.a", 9)
            val two = ChannelId("com.b", 9)
            val value = ContentPreferences(true, true, setOf("com.a", "com.b"), setOf("com.c"), types,
                channelOverrides = mapOf(one to false, two to true), channelOrder = listOf(two, one))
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
    fun `reads channel choices and ordering from the stored format and preserves legacy exclusions`() {
        stored.edit().putStringSet("disabled_channel_sources", setOf("com.movies"))
            .putString("channel_overrides", """[{"package":"com.movies","id":1,"enabled":true},{"package":"other","id":1,"enabled":false}]""")
            .putString("channel_order", """[{"package":"other","id":1},{"package":"com.movies","id":1}]""").apply()
        val value = PreferencesContentSettings(context).read()
        assertEquals(mapOf(ChannelId("com.movies", 1) to true, ChannelId("other", 1) to false), value.channelOverrides)
        assertEquals(listOf(ChannelId("other", 1), ChannelId("com.movies", 1)), value.channelOrder)
        assertEquals(true, value.channelEnabled(ChannelId("com.movies", 1)))
        assertEquals(false, value.channelEnabled(ChannelId("com.movies", 2)))
        PreferencesContentSettings(context).save(value.copy(channelsEnabled = true))
        assertEquals(value.copy(channelsEnabled = true), PreferencesContentSettings(context).read())
    }

    @Test
    fun `bad channel entries are skipped independently and corrupt fields fall back`() {
        stored.edit().putBoolean("channels_enabled", true)
            .putString("channel_order", """[{},null,{"package":"valid","id":1},{"package":"valid","id":1},{"package":"bad","id":"x"}]""")
            .putString("channel_overrides", """[{"package":"valid","id":1,"enabled":false},{"package":"bad","id":2,"enabled":"no"}]""").apply()
        assertEquals(ContentPreferences(channelsEnabled = true, channelOverrides = mapOf(ChannelId("valid", 1) to false),
            channelOrder = listOf(ChannelId("valid", 1))), PreferencesContentSettings(context).read())
        stored.edit().putString("channel_order", "not json").putInt("channel_overrides", 7).apply()
        assertEquals(ContentPreferences(channelsEnabled = true), PreferencesContentSettings(context).read())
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
        val channel = ChannelId("com.movies", 1)
        val overrides = mutableMapOf(channel to false)
        val order = mutableListOf(channel)
        settings.save(ContentPreferences(disabledWatchNextSources = sources, watchNextTypes = types,
            channelOverrides = overrides, channelOrder = order))
        sources.clear()
        types.clear()
        overrides.clear()
        order.clear()
        assertEquals(mapOf(channel to false), settings.read().channelOverrides)
        assertEquals(listOf(channel), settings.read().channelOrder)
        assertEquals(setOf("com.movies"), settings.read().disabledWatchNextSources)
        assertEquals(setOf(WatchNextType.CONTINUE), settings.read().watchNextTypes)
        assertEquals(settings.read(), PreferencesContentSettings(context).read())
    }
}
