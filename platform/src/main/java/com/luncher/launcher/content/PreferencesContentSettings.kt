package com.luncher.launcher.content

import android.content.Context
import com.luncher.domain.content.ContentPreferences
import com.luncher.domain.content.ContentSettings
import com.luncher.domain.content.WatchNextType

/** Main-thread settings, separate from the TV provider: never changes another launcher's rows. */
class PreferencesContentSettings(context: Context) : ContentSettings {

    private val preferences = context.getSharedPreferences("content", Context.MODE_PRIVATE)
    private val listeners = linkedSetOf<() -> Unit>()
    private var current: ContentPreferences? = null

    override fun read(): ContentPreferences = current ?: run {
        val stored = preferences.all
        val types = strings(stored["watch_next_types"])
        ContentPreferences(
            watchNextEnabled = stored["watch_next_enabled"] as? Boolean ?: false,
            channelsEnabled = stored["channels_enabled"] as? Boolean ?: false,
            disabledWatchNextSources = strings(stored["disabled_watch_next_sources"]).orEmpty(),
            disabledChannelSources = strings(stored["disabled_channel_sources"]).orEmpty(),
            watchNextTypes = if (types == null) WatchNextType.entries.toSet() else
                WatchNextType.entries.filterTo(linkedSetOf()) { it.name in types },
        ).also { current = it }
    }

    override fun save(preferences: ContentPreferences) {
        // Never keep a caller's mutable sets: changing one later must not change this value.
        val value = preferences.copy(
            disabledWatchNextSources = preferences.disabledWatchNextSources.toSet(),
            disabledChannelSources = preferences.disabledChannelSources.toSet(),
            watchNextTypes = preferences.watchNextTypes.toSet(),
        )
        if (value == read()) return
        current = value
        this.preferences.edit()
            .putBoolean("watch_next_enabled", value.watchNextEnabled)
            .putBoolean("channels_enabled", value.channelsEnabled)
            .putStringSet("disabled_watch_next_sources", value.disabledWatchNextSources)
            .putStringSet("disabled_channel_sources", value.disabledChannelSources)
            .putStringSet("watch_next_types", value.watchNextTypes.mapTo(linkedSetOf()) { it.name })
            .apply()
        listeners.toList().forEach { it() }
    }

    override fun addListener(listener: () -> Unit) { listeners += listener }
    override fun removeListener(listener: () -> Unit) { listeners -= listener }

    private fun strings(value: Any?): Set<String>? = (value as? Set<*>)?.filterIsInstance<String>()?.toSet()
}
