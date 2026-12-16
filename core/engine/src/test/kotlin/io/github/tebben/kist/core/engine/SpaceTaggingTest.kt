package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.DefaultSpaces
import io.github.tebben.kist.core.model.MediaType
import io.github.tebben.kist.core.model.Space
import org.junit.Test
import org.junit.Assert.assertEquals

class SpaceTaggingTest {
    private val home = Space(id = 2, code = "HOME", name = "Home & Gear", colorHex = 0xFF2B5B84)
    private val travel = Space(id = 3, code = "TRAVEL", name = "Travel", colorHex = 0xFFE84C1E)

    @Test
    fun structuralTagsSkipInboxSpaceTag() {
        assertEquals(listOf("#receipt"), SpaceTagging.structuralTags(MediaType.RECEIPT, DefaultSpaces.Inbox))
        assertEquals(listOf("#photo", "#home"), SpaceTagging.structuralTags(MediaType.PHOTO, home))
    }

    @Test
    fun retagSwapsSpaceTagAndKeepsLlmTags() {
        val tags = listOf("#receipt", "#home", "#dishwasher", "#warranty")
        assertEquals(
            listOf("#receipt", "#travel", "#dishwasher", "#warranty"),
            SpaceTagging.retag(tags, MediaType.RECEIPT, from = home, to = travel)
        )
    }

    @Test
    fun retagToInboxDropsDeletedSpaceTag() {
        val tags = listOf("#home", "#pizza", "#napoli")
        assertEquals(
            listOf("#pizza", "#napoli"),
            SpaceTagging.retag(tags, null, from = home, to = DefaultSpaces.Inbox)
        )
    }

    @Test
    fun retagDoesNotDuplicateTags() {
        val tags = listOf("#photo", "#travel")
        assertEquals(
            listOf("#photo", "#travel"),
            SpaceTagging.retag(tags, MediaType.PHOTO, from = travel, to = travel)
        )
    }
}
