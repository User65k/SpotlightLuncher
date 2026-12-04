package com.luncher.domain.apps

/**
 * How the user arranged the apps, as stored: the grid order, the hidden apps, and two favorites
 * lines, each ordered independently. It may name apps that aren't installed right now, so that an app that
 * comes back keeps its place; [homeApps] matches it to the installed apps.
 */
data class AppArrangement(
    /** The shown apps in the user's order; null until the user first moves one, which means by label. */
    val order: List<LaunchableApp>?,
    /** The hidden apps, most recently hidden first unless the user moved them. */
    val hidden: List<LaunchableApp>,
    /** The first favorites line, independent of the grid order; hidden favorites stay saved. */
    val favorites: List<LaunchableApp> = emptyList(),
    /** The second favorites line; an app belongs to at most one line, the first occurrence winning. */
    val secondFavorites: List<LaunchableApp> = emptyList(),
) {
    companion object {
        /** Nothing arranged yet: every app shown, by label. */
        val NONE = AppArrangement(order = null, hidden = emptyList())
    }
}
