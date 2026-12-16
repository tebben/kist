package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.InstalledArtifactRecord
import io.github.tebben.kist.core.model.InstalledModelRecord
import io.github.tebben.kist.core.model.MemoryPressureLevel
import io.github.tebben.kist.core.model.ModelInstallSource
import io.github.tebben.kist.core.model.ModelMemoryTier
import io.github.tebben.kist.core.model.ModelRole
import io.github.tebben.kist.core.model.ModelStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelLifecycleManagerTest {

    private class FakeModelStorage : ModelStorageBackend {
        val records = mutableMapOf<String, InstalledModelRecord>()

        fun install(modelId: String, sizeBytes: Long = 1024L) {
            val spec = ModelCatalog.findById(modelId)!!
            records[modelId] = InstalledModelRecord(
                modelId = modelId,
                source = ModelInstallSource.SIDELOAD,
                installedAtIso = "2026-12-16T12:00:00",
                artifacts = spec.artifacts.map {
                    InstalledArtifactRecord(
                        localFileName = it.localFileName,
                        sizeBytes = sizeBytes,
                        sha256 = "a".repeat(64)
                    )
                }
            )
        }

        override fun getInstalledRecord(modelId: String): InstalledModelRecord? = records[modelId]
        override fun listInstalledRecords(): Map<String, InstalledModelRecord> = records.toMap()
        override fun listPartialArtifacts(modelId: String): List<String> = emptyList()
        override fun resolveModelDirPath(modelId: String): String? =
            if (modelId in records) "/tmp/fake-models/$modelId" else null

        override fun deleteModel(modelId: String): Boolean = records.remove(modelId) != null
        override fun totalInstalledModelBytes(): Long = records.values.sumOf { it.totalBytes }
    }

    private class FakeManagedRuntime(
        override val modelId: String,
        override val role: ModelRole,
        override val memoryTier: ModelMemoryTier
    ) : ManagedModelRuntime {
        override var isLoaded: Boolean = false
        var loadCount: Int = 0
        var unloadCount: Int = 0

        override suspend fun load(modelDirPath: String): Boolean {
            loadCount++
            isLoaded = true
            return true
        }

        override suspend fun unload() {
            if (isLoaded) unloadCount++
            isLoaded = false
        }
    }

    private class ScriptedDelay {
        private val gates = ArrayDeque<CompletableDeferred<Unit>>()

        suspend fun awaitDelay(@Suppress("UNUSED_PARAMETER") ms: Long) {
            val gate = CompletableDeferred<Unit>()
            gates.addLast(gate)
            gate.await()
        }

        suspend fun releaseNext() {
            yield()
            gates.removeFirstOrNull()?.complete(Unit)
            yield()
            yield()
        }
    }

    private fun createManager(
        storage: FakeModelStorage,
        scope: CoroutineScope,
        clockRef: () -> Long,
        delayScript: ScriptedDelay = ScriptedDelay()
    ): Pair<DefaultModelLifecycleManager, Map<String, FakeManagedRuntime>> {
        val runtimes = ModelCatalog.defaultModels.associate { model ->
            model.id to FakeManagedRuntime(model.id, model.role, model.memoryTier)
        }
        val manager = DefaultModelLifecycleManager(
            storage = storage,
            runtimes = runtimes,
            scope = scope,
            heavyIdleTimeoutMs = 120_000L,
            clockMs = clockRef,
            delayFn = delayScript::awaitDelay
        )
        return manager to runtimes
    }

    @Test
    fun `empty storage reports all models NOT_DOWNLOADED and fallback pill`() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val storage = FakeModelStorage()
            val (manager, _) = createManager(storage, scope, { 0L })

            val list = manager.listModels()
            assertEquals(ModelCatalog.defaultModels.size, list.size)
            assertTrue(list.all { it.status == ModelStatus.NOT_DOWNLOADED })
            assertEquals("LOCAL · FALLBACK", manager.statusPillLabel())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `ensureLoaded returns false when model is not installed`() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val storage = FakeModelStorage()
            val (manager, runtimes) = createManager(storage, scope, { 0L })

            assertFalse(manager.ensureLoaded("gemma-4-e2b-litertlm"))
            assertFalse(runtimes["gemma-4-e2b-litertlm"]!!.isLoaded)
            assertEquals(
                ModelStatus.NOT_DOWNLOADED,
                manager.listModels().first { it.id == "gemma-4-e2b-litertlm" }.status
            )
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `ensureLoaded activates installed model and updates pill`() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val storage = FakeModelStorage().apply { install("gemma-4-e2b-litertlm") }
            val (manager, runtimes) = createManager(storage, scope, { 100L })

            assertTrue(manager.ensureLoaded("gemma-4-e2b-litertlm"))
            assertTrue(runtimes["gemma-4-e2b-litertlm"]!!.isLoaded)
            assertEquals("LOCAL · GEMMA 4 E2B", manager.statusPillLabel())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `heavy models are mutually exclusive while warm embedding and OCR stay resident`() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val storage = FakeModelStorage().apply {
                install("embeddinggemma-300m-q4")
                install("gemma-4-e2b-litertlm")
                install("gemma-4-e4b-litertlm")
                install("paddleocr-v5-mobile")
            }
            val (manager, runtimes) = createManager(storage, scope, { 1_000L })

            assertTrue(manager.ensureLoaded("embeddinggemma-300m-q4"))
            assertTrue(manager.ensureLoaded("gemma-4-e2b-litertlm"))
            assertTrue(runtimes["embeddinggemma-300m-q4"]!!.isLoaded)
            assertTrue(runtimes["gemma-4-e2b-litertlm"]!!.isLoaded)

            // Loading PaddleOCR (warm) must keep Gemma 4 E2B and EmbeddingGemma loaded.
            assertTrue(manager.ensureLoaded("paddleocr-v5-mobile"))
            assertTrue(runtimes["gemma-4-e2b-litertlm"]!!.isLoaded)
            assertTrue(runtimes["paddleocr-v5-mobile"]!!.isLoaded)
            assertTrue(runtimes["embeddinggemma-300m-q4"]!!.isLoaded)

            // Loading Gemma 4 E4B must evict its heavy sibling E2B, while keeping both warm models loaded.
            assertTrue(manager.ensureLoaded("gemma-4-e4b-litertlm"))
            assertFalse(runtimes["gemma-4-e2b-litertlm"]!!.isLoaded)
            assertTrue(runtimes["gemma-4-e4b-litertlm"]!!.isLoaded)
            assertTrue(runtimes["paddleocr-v5-mobile"]!!.isLoaded)
            assertTrue(runtimes["embeddinggemma-300m-q4"]!!.isLoaded)

            // A heavy idle/pressure trim leaves PaddleOCR loaded; only CRITICAL clears it.
            manager.onMemoryPressure(MemoryPressureLevel.MODERATE)
            assertFalse(runtimes["gemma-4-e4b-litertlm"]!!.isLoaded)
            assertTrue(runtimes["paddleocr-v5-mobile"]!!.isLoaded)
            manager.onMemoryPressure(MemoryPressureLevel.CRITICAL)
            assertFalse(runtimes["paddleocr-v5-mobile"]!!.isLoaded)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `heavy model unloads automatically after idle timeout while warm model stays loaded`() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            var now = 0L
            val delayScript = ScriptedDelay()
            val storage = FakeModelStorage().apply {
                install("embeddinggemma-300m-q4")
                install("gemma-4-e2b-litertlm")
            }
            val (manager, runtimes) = createManager(storage, scope, { now }, delayScript)

            assertTrue(manager.ensureLoaded("embeddinggemma-300m-q4"))
            assertTrue(manager.ensureLoaded("gemma-4-e2b-litertlm"))
            yield()

            now = 120_000L
            delayScript.releaseNext()

            assertFalse(runtimes["gemma-4-e2b-litertlm"]!!.isLoaded)
            assertTrue(runtimes["embeddinggemma-300m-q4"]!!.isLoaded)
            assertEquals("LOCAL · EMBEDDINGGEMMA 300M", manager.statusPillLabel())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `touchModel extends heavy idle deadline and prevents premature unload`() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            var now = 0L
            val delayScript = ScriptedDelay()
            val storage = FakeModelStorage().apply { install("gemma-4-e2b-litertlm") }
            val (manager, runtimes) = createManager(storage, scope, { now }, delayScript)

            assertTrue(manager.ensureLoaded("gemma-4-e2b-litertlm"))
            yield()

            // Touch at t = 80s -> deadline shifts to t = 200s
            now = 80_000L
            manager.touchModel("gemma-4-e2b-litertlm")

            // First timeout fires at t = 120s -> must NOT unload yet
            now = 120_000L
            delayScript.releaseNext()
            assertTrue(runtimes["gemma-4-e2b-litertlm"]!!.isLoaded)

            // Remaining 80s elapses at t = 200s -> now must unload
            now = 200_000L
            delayScript.releaseNext()
            assertFalse(runtimes["gemma-4-e2b-litertlm"]!!.isLoaded)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `onMemoryPressure unloads heavy on background or moderate and all on critical`() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val storage = FakeModelStorage().apply {
                install("embeddinggemma-300m-q4")
                install("gemma-4-e2b-litertlm")
            }
            val (manager, runtimes) = createManager(storage, scope, { 0L })

            assertTrue(manager.ensureLoaded("embeddinggemma-300m-q4"))
            assertTrue(manager.ensureLoaded("gemma-4-e2b-litertlm"))

            manager.onMemoryPressure(MemoryPressureLevel.BACKGROUND)
            assertFalse(runtimes["gemma-4-e2b-litertlm"]!!.isLoaded)
            assertTrue(runtimes["embeddinggemma-300m-q4"]!!.isLoaded)

            assertTrue(manager.ensureLoaded("gemma-4-e2b-litertlm"))
            manager.onMemoryPressure(MemoryPressureLevel.MODERATE)
            assertFalse(runtimes["gemma-4-e2b-litertlm"]!!.isLoaded)
            assertTrue(runtimes["embeddinggemma-300m-q4"]!!.isLoaded)

            manager.onMemoryPressure(MemoryPressureLevel.CRITICAL)
            assertFalse(runtimes["embeddinggemma-300m-q4"]!!.isLoaded)
            assertEquals("LOCAL · STANDBY", manager.statusPillLabel())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `deleteModel unloads active runtime before removing files from storage`() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val storage = FakeModelStorage().apply { install("gemma-4-e2b-litertlm") }
            val (manager, runtimes) = createManager(storage, scope, { 0L })

            assertTrue(manager.ensureLoaded("gemma-4-e2b-litertlm"))
            assertTrue(manager.deleteModel("gemma-4-e2b-litertlm"))

            assertFalse(runtimes["gemma-4-e2b-litertlm"]!!.isLoaded)
            assertEquals(1, runtimes["gemma-4-e2b-litertlm"]!!.unloadCount)
            assertEquals(
                ModelStatus.NOT_DOWNLOADED,
                manager.listModels().first { it.id == "gemma-4-e2b-litertlm" }.status
            )
            assertEquals("LOCAL · FALLBACK", manager.statusPillLabel())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `auto selects first installed model per role and keeps second sibling unselected`() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val storage = FakeModelStorage().apply { install("gemma-4-e2b-litertlm") }
            val (manager, _) = createManager(storage, scope, { 0L })

            assertEquals("gemma-4-e2b-litertlm", manager.selectedModelId(ModelRole.LLM_VISION))
            assertTrue(manager.listModels().first { it.id == "gemma-4-e2b-litertlm" }.isSelectedForRole)

            storage.install("gemma-4-e4b-litertlm")
            manager.refreshCatalog()

            val list = manager.listModels()
            assertEquals("gemma-4-e2b-litertlm", manager.selectedModelId(ModelRole.LLM_VISION))
            assertTrue(list.first { it.id == "gemma-4-e2b-litertlm" }.isSelectedForRole)
            assertFalse(list.first { it.id == "gemma-4-e4b-litertlm" }.isSelectedForRole)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `selectModelForRole swaps active selection and unloads previous sibling`() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val storage = FakeModelStorage().apply {
                install("gemma-4-e2b-litertlm")
                install("gemma-4-e4b-litertlm")
            }
            val (manager, runtimes) = createManager(storage, scope, { 0L })

            assertTrue(manager.ensureLoaded("gemma-4-e2b-litertlm"))
            assertTrue(manager.selectModelForRole("gemma-4-e4b-litertlm"))

            assertFalse(runtimes["gemma-4-e2b-litertlm"]!!.isLoaded)
            assertTrue(runtimes["gemma-4-e4b-litertlm"]!!.isLoaded)
            val list = manager.listModels()
            assertFalse(list.first { it.id == "gemma-4-e2b-litertlm" }.isSelectedForRole)
            assertTrue(list.first { it.id == "gemma-4-e4b-litertlm" }.isSelectedForRole)
            assertEquals("LOCAL · GEMMA 4 E4B", manager.statusPillLabel())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `unload and memory pressure keep role selection intact in standby`() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val storage = FakeModelStorage().apply {
                install("gemma-4-e2b-litertlm")
                install("gemma-4-e4b-litertlm")
            }
            val (manager, _) = createManager(storage, scope, { 0L })

            assertTrue(manager.selectModelForRole("gemma-4-e4b-litertlm"))
            manager.unloadModel("gemma-4-e4b-litertlm")

            val afterUnload = manager.listModels().first { it.id == "gemma-4-e4b-litertlm" }
            assertEquals(ModelStatus.DOWNLOADED, afterUnload.status)
            assertTrue(afterUnload.isSelectedForRole)

            assertTrue(manager.ensureLoaded("gemma-4-e4b-litertlm"))
            manager.onMemoryPressure(MemoryPressureLevel.MODERATE)
            val afterTrim = manager.listModels().first { it.id == "gemma-4-e4b-litertlm" }
            assertEquals(ModelStatus.DOWNLOADED, afterTrim.status)
            assertTrue(afterTrim.isSelectedForRole)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `deleteModel promotes remaining installed sibling in the same role`() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val storage = FakeModelStorage().apply {
                install("gemma-4-e2b-litertlm")
                install("gemma-4-e4b-litertlm")
            }
            val (manager, _) = createManager(storage, scope, { 0L })

            assertTrue(manager.selectModelForRole("gemma-4-e4b-litertlm"))
            assertTrue(manager.deleteModel("gemma-4-e4b-litertlm"))

            assertEquals("gemma-4-e2b-litertlm", manager.selectedModelId(ModelRole.LLM_VISION))
            assertTrue(manager.listModels().first { it.id == "gemma-4-e2b-litertlm" }.isSelectedForRole)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `side-loading a second embedding model keeps the selected one loaded and selected`() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val storage = FakeModelStorage()
            storage.install(ModelCatalog.EMBEDDING_GEMMA_ID)
            storage.install(ModelCatalog.EMBEDDING_GEMMA_2_ID)
            val (manager, runtimes) = createManager(storage, scope, { 0L })
            assertTrue(manager.selectModelForRole(ModelCatalog.EMBEDDING_GEMMA_ID))

            val seenLoaded = manager.withSideLoaded(ModelCatalog.EMBEDDING_GEMMA_2_ID) {
                runtimes.getValue(ModelCatalog.EMBEDDING_GEMMA_2_ID).isLoaded
            }

            assertEquals(true, seenLoaded)
            assertFalse(runtimes.getValue(ModelCatalog.EMBEDDING_GEMMA_2_ID).isLoaded)
            assertTrue(runtimes.getValue(ModelCatalog.EMBEDDING_GEMMA_ID).isLoaded)
            assertEquals(ModelCatalog.EMBEDDING_GEMMA_ID, manager.selectedModelId(ModelRole.EMBEDDING))
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `side-loading refuses heavy and missing models`() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val storage = FakeModelStorage()
            storage.install(ModelCatalog.GEMMA_4_E2B_ID)
            val (manager, _) = createManager(storage, scope, { 0L })
            assertNull(manager.withSideLoaded(ModelCatalog.GEMMA_4_E2B_ID) { 1 })
            assertNull(manager.withSideLoaded(ModelCatalog.EMBEDDING_GEMMA_2_ID) { 1 })
        } finally {
            scope.cancel()
        }
    }
}
