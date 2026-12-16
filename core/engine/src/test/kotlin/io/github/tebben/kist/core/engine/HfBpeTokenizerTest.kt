package io.github.tebben.kist.core.engine

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.StringReader

class HfBpeTokenizerTest {

    private fun buildTestTokenizerJson(): String {
        val byteEntries = (0..255).joinToString(",\n") { b ->
            val hex = b.toString(16).uppercase().padStart(2, '0')
            """"<0x$hex>": ${100 + b}"""
        }
        return """
        {
          "version": "1.0",
          "ignored_meta": { "nested": [1, true, null, -42, "ok\"\\\/\u0041"] },
          "added_tokens": [
            {"id": 0, "content": "<pad>", "special": true},
            {"id": 1, "content": "<eos>", "special": true},
            {"id": 2, "content": "<bos>", "special": true},
            {"id": 3, "content": "<unk>", "special": true}
          ],
          "normalizer": {
            "type": "Sequence",
            "normalizers": [
              {"type": "NFC"},
              {"type": "Replace", "pattern": {"String": " "}, "content": "▁"}
            ]
          },
          "pre_tokenizer": {
            "type": "Sequence",
            "pretokenizers": [
              {"type": "Digits", "individual_digits": true},
              {"type": "Metaspace", "replacement": "▁", "prepend_scheme": "never", "split": true}
            ]
          },
          "post_processor": {
            "type": "TemplateProcessing",
            "single": [
              {"SpecialToken": {"id": "<bos>", "type_id": 0}},
              {"Sequence": {"id": "A", "type_id": 0}},
              {"SpecialToken": {"id": "<eos>", "type_id": 0}}
            ],
            "special_tokens": {
              "<bos>": {"id": "<bos>", "ids": [2], "tokens": ["<bos>"]},
              "<eos>": {"id": "<eos>", "ids": [1], "tokens": ["<eos>"]}
            }
          },
          "model": {
            "type": "BPE",
            "unk_token": "<unk>",
            "byte_fallback": true,
            "vocab": {
              "<pad>": 0,
              "<eos>": 1,
              "<bos>": 2,
              "<unk>": 3,
              "▁": 4,
              "a": 5,
              "b": 6,
              "c": 7,
              "d": 8,
              "7": 9,
              "ab": 10,
              "abc": 11,
              "bc": 12,
              "cd": 13,
              "▁ab": 14,
              "▁abc": 15,
              $byteEntries
            },
            "merges": [
              "a b",
              ["a", "b"] ,
              "ab c",
              ["▁", "ab"],
              "▁ab c",
              ["c", "d"]
            ]
          }
        }
        """.trimIndent()
    }

    @Test
    fun `parses normalizer, pre-tokenizer, template processing, and mixed string-array merges`() {
        val tok = HfBpeTokenizer.fromReader(StringReader(buildTestTokenizerJson()))
        // " ab cd 7":
        // normalizer replaces space -> "▁ab▁cd▁7"
        // Digits splits -> ["▁ab▁cd▁", "7"]
        // Metaspace splits -> ["▁ab", "▁cd", "▁", "7"]
        // "▁ab" -> ▁+a+b -> ab(10) -> ▁ab(14)
        // "▁cd" -> ▁(4), cd(13)
        // "▁" -> 4
        // "7" -> 9
        // wrapped with <bos>(2) ... <eos>(1)
        val encoded = tok.encode(" ab cd 7", maxLength = 32)
        assertArrayEquals(longArrayOf(2L, 14L, 4L, 13L, 4L, 9L, 1L), encoded.inputIds)
        assertArrayEquals(longArrayOf(1L, 1L, 1L, 1L, 1L, 1L, 1L), encoded.attentionMask)
    }

    @Test
    fun `respects BPE rank priority and leftmost tie break`() {
        val json = """
        {
          "post_processor": null,
          "model": {
            "type": "BPE",
            "unk_token": "<unk>",
            "byte_fallback": false,
            "vocab": {"<unk>": 0, "a": 1, "b": 2, "c": 3, "bc": 4, "ab": 5},
            "merges": ["b c", "a b"]
          }
        }
        """.trimIndent()
        val tok = HfBpeTokenizer.fromReader(StringReader(json))
        // Merge rank 0 is "b c" -> "bc"(4), so "abc" -> ["a"(1), "bc"(4)] rather than ["ab"(5), "c"(3)]
        val encoded = tok.encode("abc", maxLength = 16)
        assertArrayEquals(longArrayOf(1L, 4L), encoded.inputIds)
    }

    @Test
    fun `encodes unseen emoji and accented chars via UTF-8 byte fallback without unk`() {
        val tok = HfBpeTokenizer.fromReader(StringReader(buildTestTokenizerJson()))
        // "🍕" UTF-8 bytes: F0 9F 8D 95 -> ids 100+0xF0=340, 100+0x9F=259, 100+0x8D=241, 100+0x95=249
        val encoded = tok.encode("🍕", maxLength = 16)
        assertArrayEquals(longArrayOf(2L, 340L, 259L, 241L, 249L, 1L), encoded.inputIds)
    }

    @Test
    fun `truncates content tokens while preserving bos and eos boundaries`() {
        val tok = HfBpeTokenizer.fromReader(StringReader(buildTestTokenizerJson()))
        val encoded = tok.encode(" ab cd 7", maxLength = 4)
        // maxLength=4 -> <bos>(2), first 2 content tokens (14, 4), <eos>(1)
        assertEquals(4, encoded.inputIds.size)
        assertEquals(4, encoded.attentionMask.size)
        assertEquals(2L, encoded.inputIds.first())
        assertEquals(1L, encoded.inputIds.last())
        assertArrayEquals(longArrayOf(2L, 14L, 4L, 1L), encoded.inputIds)
    }
}
