package com.luncher.domain.content

/** A local removal, scoped to its publisher and provider table, independent of provider row IDs. */
data class DismissedProgram(
    val packageName: String,
    val watchNext: Boolean,
    val contentId: String? = null,
    val intentUri: String? = null,
)

/** Prefer the publisher's stable identity, keeping the action only when no identity was published. */
fun ContentProgram.dismissal(): DismissedProgram {
    val identity = contentId?.takeIf { it.isNotBlank() }
    return DismissedProgram(packageName, watchNextType != null, identity, if (identity == null) intentUri else null)
}
