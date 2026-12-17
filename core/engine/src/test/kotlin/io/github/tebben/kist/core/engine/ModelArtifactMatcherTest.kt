package io.github.tebben.kist.core.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelArtifactMatcherTest {

    @Test
    fun `matches single litertlm artifact by extension and rejects unrelated files`() {
        val gemmaE2b = ModelCatalog.findById("gemma-4-e2b-litertlm")!!

        val exact = ModelArtifactMatcher.match(gemmaE2b, "gemma-4-E2B-it.litertlm")
        assertTrue(exact is ArtifactMatchResult.Matched)
        assertEquals("gemma-4-E2B-it.litertlm", (exact as ArtifactMatchResult.Matched).spec.localFileName)

        val renamed = ModelArtifactMatcher.match(gemmaE2b, "custom-quant-gemma4.litertlm")
        assertTrue(renamed is ArtifactMatchResult.Matched)
        assertEquals("gemma-4-E2B-it.litertlm", (renamed as ArtifactMatchResult.Matched).spec.localFileName)

        assertTrue(ModelArtifactMatcher.match(gemmaE2b, "receipt.jpg") is ArtifactMatchResult.Rejected)
        assertTrue(ModelArtifactMatcher.match(gemmaE2b, "model.onnx") is ArtifactMatchResult.Rejected)
    }

    @Test
    fun `matches EmbeddingGemma 2 single litertlm bundle artifact`() {
        val embedding = ModelCatalog.findById(ModelCatalog.EMBEDDING_GEMMA_2_ID)!!

        val exact = ModelArtifactMatcher.match(embedding, "embeddinggemma-2-text-vision-440m.litertlm")
        assertEquals("embeddinggemma-2-text-vision-440m.litertlm", (exact as ArtifactMatchResult.Matched).spec.localFileName)

        val renamed = ModelArtifactMatcher.match(embedding, "eg2-custom.litertlm")
        assertEquals("embeddinggemma-2-text-vision-440m.litertlm", (renamed as ArtifactMatchResult.Matched).spec.localFileName)

        assertTrue(ModelArtifactMatcher.match(embedding, "model_q4.onnx") is ArtifactMatchResult.Rejected)
        assertTrue(ModelArtifactMatcher.match(embedding, "weights.bin") is ArtifactMatchResult.Rejected)
    }

    @Test
    fun `matches PaddleOCR detection, recognition, and config files`() {
        val ocr = ModelCatalog.findById("paddleocr-v5-mobile")!!

        val det = ModelArtifactMatcher.match(ocr, "PP-OCRv5_mobile_det.onnx")
        assertEquals("det.onnx", (det as ArtifactMatchResult.Matched).spec.localFileName)

        val rec = ModelArtifactMatcher.match(ocr, "PP-OCRv5_mobile_rec.onnx")
        assertEquals("rec.onnx", (rec as ArtifactMatchResult.Matched).spec.localFileName)

        val cfg = ModelArtifactMatcher.match(ocr, "inference.yml")
        assertEquals("rec_config.yml", (cfg as ArtifactMatchResult.Matched).spec.localFileName)

        assertTrue(ModelArtifactMatcher.match(ocr, "generic.onnx") is ArtifactMatchResult.Rejected)
        assertTrue(ModelArtifactMatcher.match(ocr, "photo.png") is ArtifactMatchResult.Rejected)
    }
}
