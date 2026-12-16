package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.DefaultSpaces
import io.github.tebben.kist.core.model.MemoryKind
import io.github.tebben.kist.core.model.Space
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class SpaceClassifierTest {

    private val classifier = EmbeddingSpaceClassifier(LocalHeuristicEmbeddingEngine())

    @Test
    fun `falls back to inbox when only inbox space exists`() = runBlocking {
        val picked = classifier.classifySpaceId(
            text = "Bought a new Bosch drill with 2-year warranty",
            kind = MemoryKind.RECEIPT,
            availableSpaces = listOf(DefaultSpaces.Inbox),
            fallbackSpaceId = DefaultSpaces.Inbox.id
        )
        assertEquals(DefaultSpaces.Inbox.id, picked)
    }

    @Test
    fun `routes memory dynamically based on user-defined space name and description`() = runBlocking {
        val cyclingSpace = Space(
            id = 10L,
            code = "CYCLING",
            name = "Cycling",
            description = "Bikes, gravel routes, tire pressure, Strava gear",
            colorHex = 0xFFE84C1EL
        )
        val cookingSpace = Space(
            id = 11L,
            code = "COOKING",
            name = "Cooking",
            description = "Recipes, sourdough hydration, pasta sauces, oven temps",
            colorHex = 0xFF2E6F4EL
        )

        val picked = classifier.classifySpaceId(
            text = "Set gravel bike tire pressure to 2,6 bar before Sunday route",
            kind = MemoryKind.FACT,
            availableSpaces = listOf(DefaultSpaces.Inbox, cyclingSpace, cookingSpace),
            fallbackSpaceId = DefaultSpaces.Inbox.id
        )
        assertEquals(10L, picked)
    }

    @Test
    fun `falls back to inbox when unrelated to custom spaces`() = runBlocking {
        val cyclingSpace = Space(
            id = 10L,
            code = "CYCLING",
            name = "Cycling",
            description = "Bikes, gravel routes, tire pressure",
            colorHex = 0xFFE84C1EL
        )

        val picked = classifier.classifySpaceId(
            text = "Renew passport before September",
            kind = MemoryKind.FACT,
            availableSpaces = listOf(DefaultSpaces.Inbox, cyclingSpace),
            fallbackSpaceId = DefaultSpaces.Inbox.id
        )
        assertEquals(DefaultSpaces.Inbox.id, picked)
    }
}
