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
    fun `matches EmbeddingGemma multi-file onnx bundle artifacts`() {
        val embedding = ModelCatalog.findById("embeddinggemma-300m-q4")!!

        val onnx = ModelArtifactMatcher.match(embedding, "embeddinggemma_q4.onnx")
        assertEquals("model_q4.onnx", (onnx as ArtifactMatchResult.Matched).spec.localFileName)

        val data = ModelArtifactMatcher.match(embedding, "model_q4.onnx_data")
        assertEquals("model_q4.onnx_data", (data as ArtifactMatchResult.Matched).spec.localFileName)

        val tok = ModelArtifactMatcher.match(embedding, "tokenizer.json")
        assertEquals("tokenizer.json", (tok as ArtifactMatchResult.Matched).spec.localFileName)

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
