package com.luncher.launcher.content

import android.content.Context
import com.luncher.domain.content.ChannelId
import com.luncher.domain.content.ContentPreferences
import com.luncher.domain.content.ContentSettings
import com.luncher.domain.content.DismissedProgram
import com.luncher.domain.content.WatchNextType
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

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
            channelOverrides = objects(stored["channel_overrides"]).mapNotNull { item ->
                val id = item.channel() ?: return@mapNotNull null
                val enabled = item.opt("enabled") as? Boolean ?: return@mapNotNull null
                id to enabled
            }.toMap(),
            channelOrder = objects(stored["channel_order"]).mapNotNull { it.channel() }.distinct(),
            dismissedPrograms = objects(stored["dismissed_programs"]).mapNotNull { it.dismissal() }.toSet(),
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
            channelOverrides = preferences.channelOverrides.toMap(),
            channelOrder = preferences.channelOrder.toList(),
            dismissedPrograms = preferences.dismissedPrograms.toSet(),
        )
        if (value == read()) return
        current = value
        this.preferences.edit()
            .putBoolean("watch_next_enabled", value.watchNextEnabled)
            .putBoolean("channels_enabled", value.channelsEnabled)
            .putStringSet("disabled_watch_next_sources", value.disabledWatchNextSources)
            .putStringSet("disabled_channel_sources", value.disabledChannelSources)
            .putStringSet("watch_next_types", value.watchNextTypes.mapTo(linkedSetOf()) { it.name })
            .putString("channel_overrides", JSONArray(value.channelOverrides.map { (id, enabled) ->
                id.json().put("enabled", enabled)
            }).toString())
            .putString("channel_order", JSONArray(value.channelOrder.map { it.json() }).toString())
            .putString("dismissed_programs", JSONArray(value.dismissedPrograms.map { it.json() }).toString())
            .apply()
        listeners.toList().forEach { it() }
    }

    override fun addListener(listener: () -> Unit) { listeners += listener }
    override fun removeListener(listener: () -> Unit) { listeners -= listener }

    private fun strings(value: Any?): Set<String>? = (value as? Set<*>)?.filterIsInstance<String>()?.toSet()

    private fun objects(value: Any?): List<JSONObject> = try {
        val array = JSONArray(value as? String ?: "[]")
        (0 until array.length()).mapNotNull { array.optJSONObject(it) }
    } catch (_: JSONException) { emptyList() }

    private fun JSONObject.channel(): ChannelId? {
        val owner = opt("package") as? String ?: return null
        val id = opt("id") as? Number ?: return null
        return if (owner.isBlank() || id.toLong() < 0) null else ChannelId(owner, id.toLong())
    }

    private fun JSONObject.dismissal(): DismissedProgram? {
        val owner = (opt("package") as? String)?.takeIf { it.isNotBlank() } ?: return null
        val watchNext = opt("watch_next") as? Boolean ?: return null
        val identity = opt("content_id")
        val action = opt("intent_uri")
        // Exactly one typed, nonblank identity; never coerce numbers or objects into strings.
        return when {
            identity is String && identity.isNotBlank() && (action == null || action == JSONObject.NULL) ->
                DismissedProgram(owner, watchNext, contentId = identity)
            action is String && action.isNotBlank() && (identity == null || identity == JSONObject.NULL) ->
                DismissedProgram(owner, watchNext, intentUri = action)
            else -> null
        }
    }

    private fun ChannelId.json(): JSONObject = JSONObject().put("package", packageName).put("id", id)

    private fun DismissedProgram.json(): JSONObject = JSONObject().put("package", packageName)
        .put("watch_next", watchNext).put("content_id", contentId).put("intent_uri", intentUri)
}
