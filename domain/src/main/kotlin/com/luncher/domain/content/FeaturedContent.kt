package com.luncher.domain.content

/** New Watch Next releases with artwork. The screen supplies hidden apps and Luncher's package. */
fun featuredPrograms(
    catalog: ContentCatalog,
    preferences: ContentPreferences,
    excludedPackages: Set<String> = emptySet(),
): List<ContentProgram> {
    if (!preferences.watchNextEnabled || WatchNextType.NEW !in preferences.watchNextTypes) return emptyList()
    return catalog.watchNext.filter {
        it.watchNextType == WatchNextType.NEW && it.packageName.isNotBlank() &&
            it.packageName !in excludedPackages && it.packageName !in preferences.disabledWatchNextSources &&
            it.title.isNotBlank() && it.intentUri.isNotBlank() &&
            (!it.posterUri.isNullOrBlank() || !it.thumbnailUri.isNullOrBlank())
    }.distinctBy { it.packageName to it.id }
        .sortedWith(compareByDescending<ContentProgram> { it.lastEngagementTime }.thenBy { it.id })
        .take(MAX_FEATURED_PROGRAMS)
}

const val MAX_FEATURED_PROGRAMS = 10
