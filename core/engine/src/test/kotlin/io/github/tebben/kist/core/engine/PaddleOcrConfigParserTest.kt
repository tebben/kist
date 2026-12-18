package io.github.tebben.kist.core.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PaddleOcrConfigParserTest {

    @Test
    fun `parses PaddleX inference yml with block shape and escaped character dict`() {
        val yaml = """
            Global:
              model_name: PP-OCRv5_mobile_rec
            PreProcess:
              transform_ops:
              - DecodeImage:
                  channel_first: false
                  img_mode: BGR
              - RecResizeImg:
                  image_shape:
                  - 3
                  - 48
                  - 320
            PostProcess:
              name: CTCLabelDecode
              character_dict:
              # comment inside dict should be skipped
              - ' '
              - ''''
              - '\'
              - '#'
              - ':'
              - "\u3000"
              - "\""
              - "\\"
              - "\x41"
              - €
              - 中
              use_space_char: true
        """.trimIndent()

        val config = PaddleOcrConfigParser.parse(yaml)
        assertEquals(48, config.recImageHeight)
        assertEquals(320, config.recImageWidth)
        assertTrue(config.useSpaceChar)
        assertEquals(
            listOf(" ", "'", "\\", "#", ":", "\u3000", "\"", "\\", "A", "€", "中"),
            config.characterDict
        )
    }

    @Test
    fun `parses inline image_shape and use_space_char false`() {
        val yaml = """
            PreProcess:
              transform_ops:
              - RecResizeImg:
                  image_shape: [3, 48, 640]
            PostProcess:
              name: CTCLabelDecode
              character_dict:
              - 0
              - 1
              use_space_char: false
        """.trimIndent()

        val config = PaddleOcrConfigParser.parse(yaml)
        assertEquals(48, config.recImageHeight)
        assertEquals(640, config.recImageWidth)
        assertFalse(config.useSpaceChar)
        assertEquals(listOf("0", "1"), config.characterDict)
    }

    @Test
    fun `parses plain line dictionary file preserving literal space line`() {
        val plain = "A\nB\n \n€\n"
        val config = PaddleOcrConfigParser.parse(plain)
        assertEquals(listOf("A", "B", " ", "€"), config.characterDict)
        assertEquals(48, config.recImageHeight)
        assertEquals(320, config.recImageWidth)
    }

    @Test
    fun `preserves unquoted Unicode space entries like PP-OCRv5 ideographic space at index 0`() {
        val yaml = """
            Global:
              model_name: PP-OCRv5_mobile_rec
            PreProcess:
              transform_ops:
              - RecResizeImg:
                  image_shape:
                  - 3
                  - 48
                  - 320
            PostProcess:
              name: CTCLabelDecode
              character_dict:
              - ${"\u3000"}
              - 一
              - ${"\u00A0"}
              - A
              - B
        """.trimIndent()

        val config = PaddleOcrConfigParser.parse(yaml)
        assertEquals(listOf("\u3000", "一", "\u00A0", "A", "B"), config.characterDict)

        // PP-OCRv5 outputs [0: blank, 1..N: character_dict, N+1: " "] -> N + 2 classes total.
        // Without preserving index 0 (U+3000), every class index shifted by one ("A" decoded as "B").
        val numClasses = config.characterDict.size + 2
        val decoder = CtcLabelDecoder(
            characterDict = config.characterDict,
            useSpaceChar = config.useSpaceChar,
            expectedNumClasses = numClasses
        )
        val probs = FloatArray(3 * numClasses)
        probs[0 * numClasses + 4] = 0.95f // 'A' (1 + index 3)
        probs[1 * numClasses + 6] = 0.95f // trailing space (N + 1)
        probs[2 * numClasses + 5] = 0.95f // 'B' (1 + index 4)
        assertEquals("A B", decoder.decode(probs, timeSteps = 3, numClasses = numClasses).text)
    }

    @Test
    fun `preserves unquoted Unicode space in flow-list character_dict`() {
        val yaml = "PostProcess:\n  character_dict: [\u3000, A, B]\n"
        val config = PaddleOcrConfigParser.parse(yaml)
        assertEquals(listOf("\u3000", "A", "B"), config.characterDict)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `rejects empty dictionary config`() {
        PaddleOcrConfigParser.parse("PostProcess:\n  character_dict:\n")
    }
}
