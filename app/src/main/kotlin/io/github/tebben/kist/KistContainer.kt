package io.github.tebben.kist

import android.content.Context
import io.github.tebben.kist.core.data.KistDatabaseHelper
import io.github.tebben.kist.core.data.KistRepository
import io.github.tebben.kist.core.data.MediaStoreManager
import io.github.tebben.kist.core.engine.EmbeddingSpaceClassifier
import io.github.tebben.kist.core.engine.HybridRecallPipeline
import io.github.tebben.kist.core.engine.LocalHeuristicEmbeddingEngine
import io.github.tebben.kist.core.engine.ModelCatalog
import io.github.tebben.kist.core.engine.StubLlmEngine
import io.github.tebben.kist.core.engine.StubOcrEngine
import io.github.tebben.kist.core.model.LocalModelInfo
import java.io.File

/**
 * Manual constructor DI container keeping dependency wiring explicit and fast
 * without Hilt/Dagger/KSP build overhead.
 */
class KistContainer(context: Context) {
    private val appContext = context.applicationContext

    val dbHelper = KistDatabaseHelper(appContext)
    val mediaManager = MediaStoreManager(appContext)
    val embeddingEngine = LocalHeuristicEmbeddingEngine()
    val ocrEngine = StubOcrEngine()
    val llmEngine = StubLlmEngine()
    val spaceClassifier = EmbeddingSpaceClassifier(embeddingEngine)

    val repository = KistRepository(
        context = appContext,
        dbHelper = dbHelper,
        mediaManager = mediaManager,
        embeddingEngine = embeddingEngine,
        ocrEngine = ocrEngine,
        spaceClassifier = spaceClassifier
    )

    val recallPipeline = HybridRecallPipeline(
        searchSource = repository,
        embeddingEngine = embeddingEngine,
        llmEngine = llmEngine
    )

    val modelCatalog: List<LocalModelInfo> = ModelCatalog.defaultModels

    fun resolveMediaFile(relPath: String?): File? = mediaManager.resolveMediaFile(relPath)
}
