package com.luncher.launcher.content

import android.content.Context
import com.luncher.domain.content.ChannelId
import com.luncher.domain.content.ContentCatalog
import com.luncher.domain.content.ContentChannel
import com.luncher.domain.content.ContentPreferences
import com.luncher.domain.content.ContentProgram
import com.luncher.domain.content.DismissedProgram
import com.luncher.domain.content.WatchNextType
import com.luncher.domain.content.channelEnabled
import com.luncher.domain.content.contentRows
import com.luncher.domain.content.dismissal
import com.luncher.domain.content.featuredPrograms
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
                channelOverrides = mapOf(one to false, two to true), channelOrder = listOf(two, one),
                dismissedPrograms = setOf(DismissedProgram("com.a", true, contentId = "movie:one"),
                    DismissedProgram("com.a", false, contentId = "movie:one"),
                    DismissedProgram("com.b", false, intentUri = "movies://play/one")))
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
    fun `reads typed dismissal keys without its writer and keeps apps and tables independent`() {
        stored.edit().putString("dismissed_programs", """[
            {"package":"com.movies","watch_next":true,"content_id":"movie:one"},
            {"package":"com.movies","watch_next":false,"content_id":"movie:one"},
            {"package":"com.other","watch_next":true,"content_id":"movie:one","intent_uri":null},
            {"package":"com.movies","watch_next":false,"intent_uri":"movies://play/two","content_id":null},
            {"package":"com.movies","watch_next":true,"content_id":"movie:one"}
        ]""").apply()
        assertEquals(setOf(
            DismissedProgram("com.movies", true, contentId = "movie:one"),
            DismissedProgram("com.movies", false, contentId = "movie:one"),
            DismissedProgram("com.other", true, contentId = "movie:one"),
            DismissedProgram("com.movies", false, intentUri = "movies://play/two"),
        ), PreferencesContentSettings(context).read().dismissedPrograms)
    }

    @Test
    fun `dismissal identities preserve quotes slashes newlines unicode and surrounding spaces`() {
        val identity = " ID:\"a/b\"\\\n雪 "
        val action = "intent://a/b?title=\"雪\"\\\n#Intent;end"
        val value = ContentPreferences(dismissedPrograms = setOf(
            DismissedProgram("com.movies", true, contentId = identity),
            DismissedProgram("com.movies", false, intentUri = action),
        ))
        PreferencesContentSettings(context).save(value)
        assertEquals(value, PreferencesContentSettings(context).read())
    }

    @Test
    fun `malformed dismissal entries are ignored independently without coercion or ambiguous identities`() {
        stored.edit().putBoolean("channels_enabled", true).putString("dismissed_programs", """[
            null,7,"text",{},
            {"package":"valid","watch_next":true,"content_id":"kept"},
            {"package":"valid","watch_next":false,"intent_uri":"movies://kept"},
            {"watch_next":true,"content_id":"bad"},
            {"package":null,"watch_next":true,"content_id":"bad"},
            {"package":7,"watch_next":true,"content_id":"bad"},
            {"package":" ","watch_next":true,"content_id":"bad"},
            {"package":"bad","content_id":"bad"},
            {"package":"bad","watch_next":"true","content_id":"bad"},
            {"package":"bad","watch_next":1,"content_id":"bad"},
            {"package":"bad","watch_next":null,"content_id":"bad"},
            {"package":"bad","watch_next":true},
            {"package":"bad","watch_next":true,"content_id":null},
            {"package":"bad","watch_next":true,"content_id":" "},
            {"package":"bad","watch_next":true,"intent_uri":""},
            {"package":"bad","watch_next":true,"content_id":12},
            {"package":"bad","watch_next":true,"intent_uri":{}},
            {"package":"bad","watch_next":true,"content_id":"one","intent_uri":"movies://two"},
            {"package":"bad","watch_next":true,"content_id":"one","intent_uri":12},
            {"package":"bad","watch_next":true,"content_id":{},"intent_uri":"movies://two"}
        ]""").apply()
        assertEquals(ContentPreferences(channelsEnabled = true, dismissedPrograms = setOf(
            DismissedProgram("valid", true, contentId = "kept"),
            DismissedProgram("valid", false, intentUri = "movies://kept"),
        )), PreferencesContentSettings(context).read())
        for (invalid in listOf("not json", "{}", "null", "[")) {
            stored.edit().putString("dismissed_programs", invalid).apply()
            assertEquals(ContentPreferences(channelsEnabled = true), PreferencesContentSettings(context).read())
        }
        stored.edit().putInt("dismissed_programs", 7).apply()
        assertEquals(ContentPreferences(channelsEnabled = true), PreferencesContentSettings(context).read())
    }

    @Test
    fun `changing only dismissals notifies each listener once after the value is stored`() {
        val settings = PreferencesContentSettings(context)
        val dismissal = DismissedProgram("com.movies", true, contentId = "movie:one")
        val value = ContentPreferences(dismissedPrograms = setOf(dismissal))
        var calls = 0
        val listener = {
            calls++
            assertEquals(value, settings.read())
            assertEquals(value, PreferencesContentSettings(context).read())
        }
        settings.addListener(listener)
        settings.addListener(listener)
        settings.save(value)
        settings.save(value.copy(dismissedPrograms = value.dismissedPrograms.toMutableSet()))
        assertEquals(1, calls)
        settings.removeListener(listener)
        settings.save(ContentPreferences())
        assertEquals(1, calls)
        assertEquals(ContentPreferences(), PreferencesContentSettings(context).read())
    }

    @Test
    fun `persisted dismissals filter rows and featured content after settings and provider refreshes`() {
        val watch = ContentProgram(1, "com.movies", "Film", "movies://play/one", posterUri = "content://poster/one",
            watchNextType = WatchNextType.NEW, contentId = "movie:one")
        val preview = ContentProgram(2, "com.movies", "Other film", "movies://play/two", posterUri = "content://poster/two")
        val value = ContentPreferences(true, true, dismissedPrograms = setOf(watch.dismissal(), preview.dismissal()))
        PreferencesContentSettings(context).save(value)
        val preferences = PreferencesContentSettings(context).read()
        val refreshed = ContentCatalog(
            watchNext = listOf(watch.copy(id = 100, intentUri = "movies://new-action")),
            channels = listOf(ContentChannel(30, "com.movies", "Films", listOf(preview.copy(id = 200)))),
        )
        assertEquals(emptyList<ContentProgram>(), featuredPrograms(refreshed, preferences))
        assertEquals(emptyList<ContentProgram>(), contentRows(refreshed, preferences, "Watch Next", emptyMap()).flatMap { it.programs })
        val restored = preferences.copy(dismissedPrograms = emptySet())
        assertEquals(2, featuredPrograms(refreshed, restored).size)
        assertEquals(2, contentRows(refreshed, restored, "Watch Next", emptyMap()).size)
    }

    @Test
    fun `saved sets are snapshots not mutable aliases`() {
        val sources = mutableSetOf("com.movies")
        val types = mutableSetOf(WatchNextType.CONTINUE)
        val settings = PreferencesContentSettings(context)
        val channel = ChannelId("com.movies", 1)
        val overrides = mutableMapOf(channel to false)
        val order = mutableListOf(channel)
        val dismissal = DismissedProgram("com.movies", true, contentId = "movie:one")
        val dismissed = mutableSetOf(dismissal, dismissal.copy(watchNext = false))
        settings.save(ContentPreferences(disabledWatchNextSources = sources, watchNextTypes = types,
            channelOverrides = overrides, channelOrder = order, dismissedPrograms = dismissed))
        sources.clear()
        types.clear()
        overrides.clear()
        order.clear()
        dismissed.clear()
        assertEquals(setOf(dismissal, dismissal.copy(watchNext = false)), settings.read().dismissedPrograms)
        assertEquals(mapOf(channel to false), settings.read().channelOverrides)
        assertEquals(listOf(channel), settings.read().channelOrder)
        assertEquals(setOf("com.movies"), settings.read().disabledWatchNextSources)
        assertEquals(setOf(WatchNextType.CONTINUE), settings.read().watchNextTypes)
        assertEquals(settings.read(), PreferencesContentSettings(context).read())
    }
}
