package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.DefaultSpaces
import io.github.tebben.kist.core.model.MediaType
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
            mediaType = MediaType.RECEIPT,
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
            mediaType = null,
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
            mediaType = null,
            availableSpaces = listOf(DefaultSpaces.Inbox, cyclingSpace),
            fallbackSpaceId = DefaultSpaces.Inbox.id
        )
        assertEquals(DefaultSpaces.Inbox.id, picked)
    }

    @Test
    fun `uses higher cosine threshold for EmbeddingGemma 2 so unrelated notes still fall back to inbox`() = runBlocking {
        val eg2Fake = object : EmbeddingEngine {
            override val modelId: String = ModelCatalog.EMBEDDING_GEMMA_2_ID
            override val dimensions: Int = 2
            override val isReady: Boolean = true
            override suspend fun embedDocument(text: String): FloatArray = when {
                "Cycling" in text -> floatArrayOf(1f, 0f)
                "bike" in text -> floatArrayOf(0.74f, 0.6726f) // cos = 0,74 -> above 0,65
                else -> floatArrayOf(0.60f, 0.80f) // cos = 0,60 -> below 0,65 (typical EG2 unrelated floor)
            }
            override suspend fun embedQuery(query: String): FloatArray = embedDocument(query)
        }
        val cyclingSpace = Space(
            id = 10L,
            code = "CYCLING",
            name = "Cycling",
            description = "Bikes and routes",
            colorHex = 0xFFE84C1EL
        )
        val eg2Classifier = EmbeddingSpaceClassifier(eg2Fake)

        assertEquals(
            10L,
            eg2Classifier.classifySpaceId("New bike chain", null, listOf(DefaultSpaces.Inbox, cyclingSpace), DefaultSpaces.Inbox.id)
        )
        assertEquals(
            DefaultSpaces.Inbox.id,
            eg2Classifier.classifySpaceId("Renew passport", null, listOf(DefaultSpaces.Inbox, cyclingSpace), DefaultSpaces.Inbox.id)
        )
    }
}
