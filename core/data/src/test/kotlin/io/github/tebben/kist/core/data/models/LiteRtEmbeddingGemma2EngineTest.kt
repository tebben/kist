package io.github.tebben.kist.core.data.models

import com.google.ai.edge.litertlm.Backend
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LiteRtEmbeddingGemma2EngineTest {

    @Test
    fun buildEngineConfig_usesCpuBackendForTextAndVision() {
        val cacheDir = File("/tmp/kist-litert-cache")
        val modelFile = File("/tmp/models/embeddinggemma-2-text-vision-440m.litertlm")

        val config = LiteRtEmbeddingGemma2Engine(cacheDir).buildEngineConfig(modelFile)

        assertEquals(modelFile.absolutePath, config.modelPath)
        assertTrue("text backend must be CPU", config.backend is Backend.CPU)
        assertFalse("text backend must not be GPU", config.backend is Backend.GPU)
        assertEquals(Backend.CPU(LiteRtEmbeddingGemma2Engine.CPU_THREADS), config.backend)
        assertTrue("vision backend must be CPU", config.visionBackend is Backend.CPU)
        assertFalse("vision backend must not be GPU", config.visionBackend is Backend.GPU)
        assertEquals(Backend.CPU(LiteRtEmbeddingGemma2Engine.CPU_THREADS), config.visionBackend)
        assertNull("audio backend must be unset", config.audioBackend)
        assertEquals(LiteRtEmbeddingGemma2Engine.MAX_INPUT_TOKENS, config.maxInputLength)
        assertEquals(cacheDir.absolutePath, config.cacheDir)
    }

    @Test
    fun initialState_isUnloadedWithNullBackend() {
        val engine = LiteRtEmbeddingGemma2Engine(File("/tmp/kist-litert-cache"))

        assertFalse(engine.isLoaded)
        assertFalse(engine.isReady)
        assertNull(engine.activeBackend)
    }
}
