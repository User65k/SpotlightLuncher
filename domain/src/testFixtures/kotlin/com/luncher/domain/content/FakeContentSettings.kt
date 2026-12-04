package com.luncher.domain.content

/** Stored content controls in memory, shared by every test tier. */
class FakeContentSettings(var preferences: ContentPreferences = ContentPreferences()) : ContentSettings {
    private val listeners = linkedSetOf<() -> Unit>()
    val listenerCount: Int get() = listeners.size
    var saves = 0
        private set

    override fun read(): ContentPreferences = preferences

    override fun save(preferences: ContentPreferences) {
        val next = preferences.copy(
            disabledWatchNextSources = preferences.disabledWatchNextSources.toSet(),
            disabledChannelSources = preferences.disabledChannelSources.toSet(),
            watchNextTypes = preferences.watchNextTypes.toSet(),
            channelOverrides = preferences.channelOverrides.toMap(),
            channelOrder = preferences.channelOrder.toList(),
            dismissedPrograms = preferences.dismissedPrograms.toSet(),
        )
        if (next == this.preferences) return
        this.preferences = next
        saves++
        listeners.toList().forEach { it() }
    }

    override fun addListener(listener: () -> Unit) { listeners += listener }
    override fun removeListener(listener: () -> Unit) { listeners -= listener }
}
