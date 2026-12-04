package com.luncher.domain.content

import com.luncher.domain.apps.AppArrangement
import com.luncher.domain.apps.InstalledApp
import com.luncher.domain.apps.homeApps
import java.text.Collator
import java.util.Locale

/** Provider ids are meaningful only together with the publishing package. */
data class ChannelId(val packageName: String, val id: Long)

val ContentChannel.identity: ChannelId get() = ChannelId(packageName, id)

data class ContentSource(val packageName: String, val label: String)

/** Actual publishers, even with no TV launcher activity. Device labels never use home renames. */
fun watchNextSources(catalog: ContentCatalog, names: Map<String, String>, launcherPackage: String, locale: Locale): List<ContentSource> {
    val collator = Collator.getInstance(locale)
    return catalog.watchNext.map { it.packageName }.distinct()
        .filter { it.isNotBlank() && it != launcherPackage }
        .map { ContentSource(it, names[it] ?: it) }
        .sortedWith(Comparator<ContentSource> { a, b -> collator.compare(a.label, b.label) }.thenBy { it.packageName })
}

fun contentSourceNames(installed: List<InstalledApp>, launcherPackage: String, locale: Locale): Map<String, String> =
    homeApps(installed, launcherPackage, AppArrangement.NONE, emptyMap(), locale).byLabel()
        .map { it.app.installed }.distinctBy { it.launchable.packageName }
        .associate { it.launchable.packageName to it.label }

fun channelSources(catalog: ContentCatalog, preferences: ContentPreferences, names: Map<String, String>, launcherPackage: String): List<ContentChannel> =
    orderedChannels(catalog.channels.filter { it.packageName != launcherPackage }, preferences.channelOrder, names)

fun ContentPreferences.channelEnabled(channel: ChannelId): Boolean =
    channelOverrides[channel] ?: (channel.packageName !in disabledChannelSources)

fun ContentPreferences.toggledChannel(channel: ChannelId): ContentPreferences =
    copy(channelOverrides = channelOverrides + (channel to !channelEnabled(channel)))

/** Saved rows first, new rows in the original deterministic order; missing rows keep their place. */
fun orderedChannels(channels: List<ContentChannel>, order: List<ChannelId>, names: Map<String, String>): List<ContentChannel> {
    val positions = order.distinct().withIndex().associate { it.value to it.index }
    return channels.filter { it.packageName.isNotBlank() }.distinctBy { it.identity }
        .sortedWith(compareBy<ContentChannel> { positions[it.identity] ?: Int.MAX_VALUE }
            .thenBy { names[it.packageName] ?: it.packageName }.thenBy { it.packageName }.thenBy { it.id })
}

/** Moves across the adjacent published row, including disabled rows, without dropping absent ids. */
fun ContentPreferences.movedChannel(channels: List<ContentChannel>, channel: ChannelId, offset: Int): ContentPreferences {
    if (offset != -1 && offset != 1) return this
    val visible = channels.map { it.identity }.distinct()
    val from = visible.indexOf(channel)
    val neighbor = visible.getOrNull(from + offset) ?: return this
    if (from < 0) return this
    val order = (channelOrder + visible).distinct().toMutableList()
    val first = order.indexOf(channel)
    val second = order.indexOf(neighbor)
    order[first] = neighbor
    order[second] = channel
    return copy(channelOrder = order)
}
