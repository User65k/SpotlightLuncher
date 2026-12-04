package com.luncher.domain.content

/** Separate opt-ins, Watch Next source filters and individual channel choices. */
data class ContentPreferences(
    val watchNextEnabled: Boolean = false,
    val channelsEnabled: Boolean = false,
    val disabledWatchNextSources: Set<String> = emptySet(),
    val disabledChannelSources: Set<String> = emptySet(),
    val watchNextTypes: Set<WatchNextType> = WatchNextType.entries.toSet(),
    // Explicit channel choices override the legacy package exclusion without enabling its siblings.
    val channelOverrides: Map<ChannelId, Boolean> = emptyMap(),
    val channelOrder: List<ChannelId> = emptyList(),
    val dismissedPrograms: Set<DismissedProgram> = emptySet(),
)

interface ContentSettings {
    fun read(): ContentPreferences
    fun save(preferences: ContentPreferences)
    fun addListener(listener: () -> Unit)
    fun removeListener(listener: () -> Unit)
}

data class ContentRow(val id: String, val title: String, val programs: List<ContentProgram>, val channel: ChannelId? = null)

/** Keeps source controls local: nothing changes another launcher's channels or Watch Next. */
fun contentRows(
    catalog: ContentCatalog,
    preferences: ContentPreferences,
    watchNextTitle: String,
    sourceNames: Map<String, String>,
    excludedPackages: Set<String> = emptySet(),
): List<ContentRow> {
    fun usable(program: ContentProgram) = program.packageName !in excludedPackages &&
        program.packageName.isNotBlank() && program.title.isNotBlank() && program.intentUri.isNotBlank() &&
        program.dismissal() !in preferences.dismissedPrograms
    val rows = mutableListOf<ContentRow>()
    if (preferences.watchNextEnabled) {
        val programs = catalog.watchNext.filter {
            usable(it) && it.packageName !in preferences.disabledWatchNextSources &&
                it.watchNextType in preferences.watchNextTypes
        }.distinctBy { it.packageName to it.id }
            .sortedWith(compareByDescending<ContentProgram> { it.lastEngagementTime }.thenBy { it.id })
            .take(MAX_PROGRAMS_PER_ROW)
        if (programs.isNotEmpty()) rows += ContentRow("watch_next", watchNextTitle, programs)
    }
    if (preferences.channelsEnabled) {
        for (channel in orderedChannels(catalog.channels, preferences.channelOrder, sourceNames)) {
            if (!preferences.channelEnabled(channel.identity) || channel.packageName in excludedPackages) continue
            val programs = channel.programs.filter { usable(it) && it.packageName == channel.packageName }
                .distinctBy { it.id }
                .sortedWith(compareByDescending<ContentProgram> { it.weight }.thenBy { it.id })
                .take(MAX_PROGRAMS_PER_ROW)
            if (programs.isNotEmpty()) {
                val source = sourceNames[channel.packageName] ?: channel.packageName
                val title = if (channel.title.isBlank()) source else "$source · ${channel.title}"
                rows += ContentRow("channel:${channel.packageName}:${channel.id}", title, programs, channel.identity)
            }
            if (rows.size >= MAX_CONTENT_ROWS) break
        }
    }
    return rows
}

const val MAX_PROGRAMS_PER_ROW = 20
const val MAX_CONTENT_ROWS = 12
