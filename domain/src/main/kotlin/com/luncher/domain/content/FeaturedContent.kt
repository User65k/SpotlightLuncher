package com.luncher.domain.content

/**
 * New releases and unwatched channel content with artwork, interleaved by app.
 * The screen supplies hidden/own packages.
 */
fun featuredPrograms(
    catalog: ContentCatalog,
    preferences: ContentPreferences,
    excludedPackages: Set<String> = emptySet(),
): List<ContentProgram> {
    fun usable(program: ContentProgram) = program.packageName.isNotBlank() &&
        program.packageName !in excludedPackages && program.title.isNotBlank() && program.intentUri.isNotBlank()
    fun artwork(program: ContentProgram) = !program.posterUri.isNullOrBlank() || !program.thumbnailUri.isNullOrBlank()

    // Keep dismissed Watch Next entries as blockers too: removing Continue must not re-feature its show.
    val watchNext = if (preferences.watchNextEnabled) catalog.watchNext.filter {
        usable(it) && it.packageName !in preferences.disabledWatchNextSources && it.watchNextType in preferences.watchNextTypes
    } else emptyList()
    val featured = watchNext.filter {
        it.watchNextType == WatchNextType.NEW && artwork(it) && it.dismissal() !in preferences.dismissedPrograms
    }
        .distinctBy { it.packageName to it.id }
        .sortedWith(compareByDescending<ContentProgram> { it.lastEngagementTime }.thenBy { it.id })
        .take(MAX_FEATURED_PROGRAMS).toMutableList()

    if (preferences.channelsEnabled) {
        for (channel in orderedChannels(catalog.channels, preferences.channelOrder, emptyMap())) {
            if (!preferences.channelEnabled(channel.identity) || channel.packageName in excludedPackages) continue
            val candidates = channel.programs.filter {
                usable(it) && artwork(it) && it.packageName == channel.packageName && it.dismissal() !in preferences.dismissedPrograms
            }
                .distinctBy { it.id }
                .sortedWith(compareByDescending<ContentProgram> { it.weight }.thenBy { it.id })
            var added = 0
            for (program in candidates) {
                if (watchNext.any { program.sameContent(it) || program.sameShow(it) }) continue
                if (featured.any { program.sameContent(it) ||
                        (it.watchNextType == null && program.packageName == it.packageName && program.id == it.id) }) continue
                featured += program
                if (++added == MAX_FEATURED_PER_CHANNEL) break
            }
        }
    }
    val byApp = featured.groupBy { it.packageName }.values.map { it.iterator() }.toMutableList()
    return buildList(featured.size) {
        while (byApp.isNotEmpty()) {
            val remaining = byApp.iterator()
            while (remaining.hasNext()) {
                val programs = remaining.next()
                add(programs.next())
                if (!programs.hasNext()) remaining.remove()
            }
        }
    }
}

private fun ContentProgram.sameContent(other: ContentProgram): Boolean {
    if (packageName != other.packageName) return false
    // A publisher's explicit identities distinguish even same-title films (e.g. remakes).
    if (!contentId.isNullOrBlank() && !other.contentId.isNullOrBlank()) return contentId == other.contentId
    return intentUri == other.intentUri || (!episode() && !other.episode() && sameTitle(other))
}

private fun ContentProgram.sameShow(other: ContentProgram) =
    packageName == other.packageName && (episode() || other.episode()) && sameTitle(other)

private fun ContentProgram.sameTitle(other: ContentProgram) = title.trim().equals(other.title.trim(), ignoreCase = true)

private fun ContentProgram.episode() = isEpisode || !episodeTitle.isNullOrBlank() || !seasonNumber.isNullOrBlank() || !episodeNumber.isNullOrBlank()

const val MAX_FEATURED_PROGRAMS = 10
const val MAX_FEATURED_PER_CHANNEL = 4
