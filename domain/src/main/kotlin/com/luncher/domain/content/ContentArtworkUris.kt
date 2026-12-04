package com.luncher.domain.content

/** Artwork still named by eligible published programs, before any row, card or Featured limits. */
fun contentArtworkUris(
    catalog: ContentCatalog,
    preferences: ContentPreferences,
    excludedPackages: Set<String> = emptySet(),
): Set<String> {
    fun usable(program: ContentProgram) = program.packageName.isNotBlank() &&
        program.packageName !in excludedPackages && program.title.isNotBlank() && program.intentUri.isNotBlank() &&
        program.dismissal() !in preferences.dismissedPrograms

    return buildSet {
        fun keep(program: ContentProgram) {
            for (uri in listOf(program.posterUri, program.thumbnailUri, program.logoUri)) {
                if (!uri.isNullOrBlank()) add(uri)
            }
        }
        if (preferences.watchNextEnabled) {
            for (program in catalog.watchNext) {
                if (usable(program) && program.packageName !in preferences.disabledWatchNextSources &&
                    program.watchNextType in preferences.watchNextTypes) keep(program)
            }
        }
        if (preferences.channelsEnabled) {
            val channels = catalog.channels.filter { it.packageName.isNotBlank() }.distinctBy { it.identity }
            for (channel in channels) {
                if (!preferences.channelEnabled(channel.identity) || channel.packageName in excludedPackages) continue
                for (program in channel.programs) {
                    if (program.packageName == channel.packageName && usable(program)) keep(program)
                }
            }
        }
    }
}
