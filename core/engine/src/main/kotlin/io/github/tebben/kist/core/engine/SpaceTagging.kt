package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.MemoryKind
import io.github.tebben.kist.core.model.Space

/**
 * Structural tag rules shared by capture, enrichment, manual Space assignment and Space deletion.
 * Structural tags are `#receipt` / `#photo` plus `#<space code>` for every non-Inbox Space.
 */
object SpaceTagging {
    const val INBOX_CODE = "INBOX"

    fun structuralTags(kind: MemoryKind, space: Space?): List<String> {
        val tags = linkedSetOf<String>()
        if (kind == MemoryKind.RECEIPT) tags += "#receipt"
        if (kind == MemoryKind.PHOTO) tags += "#photo"
        spaceTag(space)?.let { tags += it }
        return tags.toList()
    }

    /**
     * Moves [tags] from [from] to [to]: swaps the Space tag while keeping every other tag
     * (kind tags and LLM-derived topic tags) in its original order.
     */
    fun retag(tags: List<String>, kind: MemoryKind, from: Space?, to: Space?): List<String> {
        val oldTag = spaceTag(from)
        val kept = tags.filter { it != oldTag }
        return (structuralTags(kind, to) + kept).distinct()
    }

    private fun spaceTag(space: Space?): String? =
        space?.takeIf { it.code != INBOX_CODE }?.let { "#${it.code.lowercase()}" }
}
