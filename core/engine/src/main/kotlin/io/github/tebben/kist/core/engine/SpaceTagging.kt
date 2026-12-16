package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.MediaType
import io.github.tebben.kist.core.model.Space

/**
 * Structural tag rules shared by capture, enrichment, manual Space assignment and Space deletion.
 * Structural tags are the media-type tag (`#photo`, `#screenshot`, `#receipt`, `#document`) plus
 * `#<space code>` for every non-Inbox Space. Notes carry no type tag.
 */
object SpaceTagging {
    const val INBOX_CODE = "INBOX"

    fun structuralTags(mediaType: MediaType?, space: Space?): List<String> {
        val tags = linkedSetOf<String>()
        mediaType?.let { tags += it.tag }
        spaceTag(space)?.let { tags += it }
        return tags.toList()
    }

    /**
     * Moves [tags] from [from] to [to]: swaps the Space tag while keeping every other tag
     * (type tags and LLM-derived topic tags) in its original order.
     */
    fun retag(tags: List<String>, mediaType: MediaType?, from: Space?, to: Space?): List<String> {
        val oldTag = spaceTag(from)
        val kept = tags.filter { it != oldTag }
        return (structuralTags(mediaType, to) + kept).distinct()
    }

    private fun spaceTag(space: Space?): String? =
        space?.takeIf { it.code != INBOX_CODE }?.let { "#${it.code.lowercase()}" }
}
