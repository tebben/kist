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
        delayScript: ScriptedDelay = ScriptedDelay(),
        idleTimeoutMs: ((ModelMemoryTier) -> Long)? = null,
        evictionHold: () -> Boolean = { false },
        memoryProbe: () -> Long? = { null }
    ): Pair<DefaultModelLifecycleManager, Map<String, FakeManagedRuntime>> {
        val runtimes = ModelCatalog.defaultModels.associate { model ->
            model.id to FakeManagedRuntime(model.id, model.role, model.memoryTier)
        }
        val manager = DefaultModelLifecycleManager(
            storage = storage,
            runtimes = runtimes,
            scope = scope,
            heavyIdleTimeoutMs = 120_000L,
            idleTimeoutMs = idleTimeoutMs ?: { tier -> if (tier == ModelMemoryTier.HEAVY) 120_000L else 0L },
            evictionHold = evictionHold,
            memoryProbe = memoryProbe,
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
                install("embeddinggemma-2-text-vision-440m")
                install("gemma-4-e2b-litertlm")
                install("gemma-4-e4b-litertlm")
                install("paddleocr-v5-mobile")
            }
            val (manager, runtimes) = createManager(storage, scope, { 1_000L })

            assertTrue(manager.ensureLoaded("embeddinggemma-2-text-vision-440m"))
            assertTrue(manager.ensureLoaded("gemma-4-e2b-litertlm"))
            assertTrue(runtimes["embeddinggemma-2-text-vision-440m"]!!.isLoaded)
            assertTrue(runtimes["gemma-4-e2b-litertlm"]!!.isLoaded)

            // Loading PaddleOCR (warm) must keep Gemma 4 E2B and EmbeddingGemma 2 loaded.
            assertTrue(manager.ensureLoaded("paddleocr-v5-mobile"))
            assertTrue(runtimes["gemma-4-e2b-litertlm"]!!.isLoaded)
            assertTrue(runtimes["paddleocr-v5-mobile"]!!.isLoaded)
            assertTrue(runtimes["embeddinggemma-2-text-vision-440m"]!!.isLoaded)

            // Loading Gemma 4 E4B must evict its heavy sibling E2B, while keeping both warm models loaded.
            assertTrue(manager.ensureLoaded("gemma-4-e4b-litertlm"))
            assertFalse(runtimes["gemma-4-e2b-litertlm"]!!.isLoaded)
            assertTrue(runtimes["gemma-4-e4b-litertlm"]!!.isLoaded)
            assertTrue(runtimes["paddleocr-v5-mobile"]!!.isLoaded)
            assertTrue(runtimes["embeddinggemma-2-text-vision-440m"]!!.isLoaded)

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
                install("embeddinggemma-2-text-vision-440m")
                install("gemma-4-e2b-litertlm")
            }
            val (manager, runtimes) = createManager(storage, scope, { now }, delayScript)

            assertTrue(manager.ensureLoaded("embeddinggemma-2-text-vision-440m"))
            assertTrue(manager.ensureLoaded("gemma-4-e2b-litertlm"))
            yield()

            now = 120_000L
            delayScript.releaseNext()

            assertFalse(runtimes["gemma-4-e2b-litertlm"]!!.isLoaded)
            assertTrue(runtimes["embeddinggemma-2-text-vision-440m"]!!.isLoaded)
            assertEquals("LOCAL · EMBEDDINGGEMMA 2", manager.statusPillLabel())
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
                install("embeddinggemma-2-text-vision-440m")
                install("gemma-4-e2b-litertlm")
            }
            val (manager, runtimes) = createManager(storage, scope, { 0L })

            assertTrue(manager.ensureLoaded("embeddinggemma-2-text-vision-440m"))
            assertTrue(manager.ensureLoaded("gemma-4-e2b-litertlm"))

            manager.onMemoryPressure(MemoryPressureLevel.BACKGROUND)
            assertFalse(runtimes["gemma-4-e2b-litertlm"]!!.isLoaded)
            assertTrue(runtimes["embeddinggemma-2-text-vision-440m"]!!.isLoaded)

            assertTrue(manager.ensureLoaded("gemma-4-e2b-litertlm"))
            manager.onMemoryPressure(MemoryPressureLevel.MODERATE)
            assertFalse(runtimes["gemma-4-e2b-litertlm"]!!.isLoaded)
            assertTrue(runtimes["embeddinggemma-2-text-vision-440m"]!!.isLoaded)

            manager.onMemoryPressure(MemoryPressureLevel.CRITICAL)
            assertFalse(runtimes["embeddinggemma-2-text-vision-440m"]!!.isLoaded)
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
    fun `user idle timeout also unloads the warm embedding model`() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            var now = 0L
            val delayScript = ScriptedDelay()
            val storage = FakeModelStorage().apply { install("embeddinggemma-2-text-vision-440m") }
            val (manager, runtimes) = createManager(storage, scope, { now }, delayScript, idleTimeoutMs = { 300_000L })

            assertTrue(manager.ensureLoaded("embeddinggemma-2-text-vision-440m"))
            yield()

            now = 300_000L
            delayScript.releaseNext()

            assertFalse(runtimes["embeddinggemma-2-text-vision-440m"]!!.isLoaded)
            assertEquals(1, manager.loadStats.value["embeddinggemma-2-text-vision-440m"]!!.idleUnloadCount)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `a model in use is not unloaded until its call ends and the timeout passes again`() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            var now = 0L
            val delayScript = ScriptedDelay()
            val storage = FakeModelStorage().apply { install("gemma-4-e2b-litertlm") }
            val (manager, runtimes) = createManager(storage, scope, { now }, delayScript)
            val id = "gemma-4-e2b-litertlm"

            assertTrue(manager.ensureLoaded(id))
            yield()
            manager.beginUse(id)

            // A long caption still running at the deadline keeps the model.
            now = 120_000L
            delayScript.releaseNext()
            assertTrue(runtimes[id]!!.isLoaded)
            assertTrue(manager.loadStats.value[id]!!.inUse)

            now = 150_000L
            manager.endUse(id)
            delayScript.releaseNext() // hold re-check at 150 s: used just now, so it waits the full timeout
            assertTrue(runtimes[id]!!.isLoaded)

            now = 270_000L
            delayScript.releaseNext()
            assertFalse(runtimes[id]!!.isLoaded)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `eviction waits while the ingest queue holds models`() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            var now = 0L
            var ingestBusy = true
            val delayScript = ScriptedDelay()
            val storage = FakeModelStorage().apply { install("gemma-4-e2b-litertlm") }
            val (manager, runtimes) = createManager(
                storage, scope, { now }, delayScript, evictionHold = { ingestBusy }
            )
            val id = "gemma-4-e2b-litertlm"

            assertTrue(manager.ensureLoaded(id))
            yield()

            now = 120_000L
            delayScript.releaseNext()
            assertTrue(runtimes[id]!!.isLoaded)

            ingestBusy = false
            now = 150_000L
            delayScript.releaseNext()
            assertFalse(runtimes[id]!!.isLoaded)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `never keeps models loaded and switching back to a timeout reschedules them`() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            var now = 0L
            var timeout = 0L
            val delayScript = ScriptedDelay()
            val storage = FakeModelStorage().apply { install("gemma-4-e2b-litertlm") }
            val (manager, runtimes) = createManager(storage, scope, { now }, delayScript, idleTimeoutMs = { timeout })
            val id = "gemma-4-e2b-litertlm"

            assertTrue(manager.ensureLoaded(id))
            yield()
            now = 10_000_000L
            delayScript.releaseNext()
            assertTrue(runtimes[id]!!.isLoaded)

            timeout = 120_000L
            manager.rescheduleIdleEviction()
            yield()
            delayScript.releaseNext()
            assertFalse(runtimes[id]!!.isLoaded)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `load stats record duration and RAM growth of each load`() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val times = ArrayDeque(listOf(1_000L, 5_200L))
            val ram = ArrayDeque(listOf(500L, 2_500L))
            val storage = FakeModelStorage().apply { install("gemma-4-e2b-litertlm") }
            val (manager, _) = createManager(
                storage, scope, { times.removeFirstOrNull() ?: 5_200L }, memoryProbe = { ram.removeFirstOrNull() }
            )

            assertTrue(manager.ensureLoaded("gemma-4-e2b-litertlm"))
            val stats = manager.loadStats.value.getValue("gemma-4-e2b-litertlm")
            assertEquals(1, stats.loadCount)
            assertEquals(4_200L, stats.lastLoadDurationMs)
            assertEquals(2_000L, stats.lastLoadRamDeltaBytes)
            assertEquals(2_500L, stats.ramAfterLastLoadBytes)
            assertTrue(stats.loadedAtMs != null)

            manager.unloadModel("gemma-4-e2b-litertlm")
            assertEquals(null, manager.loadStats.value.getValue("gemma-4-e2b-litertlm").loadedAtMs)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `a runtime that lost its model is loaded again`() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val storage = FakeModelStorage().apply { install("paddleocr-v5-mobile") }
            val (manager, runtimes) = createManager(storage, scope, { 0L })
            val runtime = runtimes.getValue("paddleocr-v5-mobile")
            assertTrue(manager.ensureLoaded("paddleocr-v5-mobile"))

            runtime.isLoaded = false // Closed itself after an out-of-memory error.
            assertTrue(manager.ensureLoaded("paddleocr-v5-mobile"))
            assertTrue(runtime.isLoaded)
            assertEquals(2, runtime.loadCount)
        } finally {
            scope.cancel()
        }
    }
}
