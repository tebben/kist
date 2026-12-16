package io.github.tebben.kist.core.engine

import java.io.File
import java.io.Reader
import java.util.PriorityQueue

data class TokenizedInput(
    val inputIds: LongArray,
    val attentionMask: LongArray
)

/**
 * Pure-JVM Hugging Face `tokenizer.json` BPE tokenizer supporting SentencePiece-style
 * normalizers, pre-tokenizers, `TemplateProcessing`, and UTF-8 `byte_fallback`.
 */
class HfBpeTokenizer private constructor(
    private val vocab: Map<String, Int>,
    private val merges: Map<Long, Long>,
    private val byteFallback: Boolean,
    private val unkId: Int,
    private val byteTokenIds: IntArray,
    private val literalTokensByFirstChar: Map<Char, List<Pair<String, Int>>>,
    private val normalizer: NormalizerOp?,
    private val preTokenizer: PreTokenizerOp?,
    private val prefixTokenIds: IntArray,
    private val suffixTokenIds: IntArray
) {

    fun encode(text: String, maxLength: Int = 512): TokenizedInput {
        require(maxLength > 0) { "maxLength must be positive" }
        val maxContent = (maxLength - prefixTokenIds.size - suffixTokenIds.size).coerceAtLeast(0)
        val contentIds = ArrayList<Int>(minOf(maxContent.coerceAtLeast(16), 128))

        for (seg in splitOnLiteralTokens(text)) {
            if (contentIds.size >= maxContent) break
            if (seg.tokenId != null) {
                contentIds += seg.tokenId
                continue
            }
            val normalized = normalizer?.apply(seg.text) ?: seg.text
            if (normalized.isEmpty()) continue
            val pieces = preTokenizer?.split(normalized) ?: listOf(normalized)
            for (piece in pieces) {
                if (piece.isEmpty() || contentIds.size >= maxContent) continue
                encodePieceInto(piece, contentIds, maxContent)
            }
        }

        val totalLen = minOf(maxLength, prefixTokenIds.size + contentIds.size + suffixTokenIds.size)
        val ids = LongArray(totalLen)
        var pos = 0
        for (p in prefixTokenIds) if (pos < totalLen) ids[pos++] = p.toLong()
        for (c in contentIds) if (pos < totalLen) ids[pos++] = c.toLong()
        for (s in suffixTokenIds) if (pos < totalLen) ids[pos++] = s.toLong()
        return TokenizedInput(ids, LongArray(totalLen) { 1L })
    }

    private fun splitOnLiteralTokens(text: String): List<TextSegment> {
        if (literalTokensByFirstChar.isEmpty() || text.isEmpty()) return listOf(TextSegment(text, null))
        val out = mutableListOf<TextSegment>()
        var idx = 0
        var plainStart = 0
        while (idx < text.length) {
            val candidates = literalTokensByFirstChar[text[idx]]
            var matched: Pair<String, Int>? = null
            if (candidates != null) {
                for (candidate in candidates) {
                    if (text.startsWith(candidate.first, idx)) {
                        matched = candidate
                        break
                    }
                }
            }
            if (matched != null) {
                if (idx > plainStart) out += TextSegment(text.substring(plainStart, idx), null)
                out += TextSegment(matched.first, matched.second)
                idx += matched.first.length
                plainStart = idx
            } else {
                idx++
            }
        }
        if (plainStart < text.length) out += TextSegment(text.substring(plainStart), null)
        return out
    }

    private fun encodePieceInto(piece: String, out: MutableList<Int>, maxContent: Int) {
        val initIds = ArrayList<Int>(piece.length)
        var offset = 0
        while (offset < piece.length) {
            val cp = Character.codePointAt(piece, offset)
            val charStr = String(Character.toChars(cp))
            offset += Character.charCount(cp)

            val direct = vocab[charStr]
            if (direct != null) {
                initIds += direct
            } else if (byteFallback) {
                for (b in charStr.toByteArray(Charsets.UTF_8)) {
                    val bId = byteTokenIds[b.toInt() and 0xff]
                    if (bId >= 0) initIds += bId else if (unkId >= 0) initIds += unkId
                }
            } else if (unkId >= 0) {
                initIds += unkId
            }
        }
        if (initIds.isEmpty()) return
        if (initIds.size == 1 || merges.isEmpty()) {
            for (id in initIds) if (out.size < maxContent) out += id
            return
        }

        val n = initIds.size
        val ids = IntArray(n) { initIds[it] }
        val prev = IntArray(n) { it - 1 }
        val next = IntArray(n) { if (it + 1 < n) it + 1 else -1 }
        val alive = BooleanArray(n) { true }
        val heap = PriorityQueue<Long>()

        fun pushPair(leftPos: Int) {
            if (leftPos < 0 || !alive[leftPos]) return
            val rightPos = next[leftPos]
            if (rightPos < 0 || !alive[rightPos]) return
            val packed = merges[pack(ids[leftPos], ids[rightPos])] ?: return
            val rank = unpackHi(packed).toLong()
            heap.add((rank shl 20) or (leftPos.toLong() and 0xfffffL))
        }

        for (i in 0 until n - 1) pushPair(i)
        while (heap.isNotEmpty()) {
            val entry = heap.poll()
            val leftPos = (entry and 0xfffffL).toInt()
            val expectedRank = (entry ushr 20).toInt()
            if (!alive[leftPos]) continue
            val rightPos = next[leftPos]
            if (rightPos < 0 || !alive[rightPos]) continue

            val packed = merges[pack(ids[leftPos], ids[rightPos])] ?: continue
            if (unpackHi(packed) != expectedRank) continue

            ids[leftPos] = unpackLo(packed)
            alive[rightPos] = false
            val after = next[rightPos]
            next[leftPos] = after
            if (after >= 0) prev[after] = leftPos

            pushPair(prev[leftPos])
            pushPair(leftPos)
        }

        var cursor = 0
        while (cursor >= 0 && out.size < maxContent) {
            if (alive[cursor]) out += ids[cursor]
            cursor = next[cursor]
        }
    }

    private data class TextSegment(val text: String, val tokenId: Int?)

    companion object {
        fun fromFile(file: File): HfBpeTokenizer =
            file.bufferedReader(Charsets.UTF_8).use { fromReader(it) }

        fun fromReader(reader: Reader): HfBpeTokenizer = JsonStreamReader(reader).use { json ->
            val vocab = HashMap<String, Int>(262_144)
            val merges = HashMap<Long, Long>(262_144)
            val literalMatch = mutableMapOf<String, Int>()
            val pendingMerges = mutableListOf<Pair<String, String>>()
            var byteFallback = false
            var unkToken = "<unk>"
            var modelVocabParsed = false
            var normalizer: NormalizerOp? = null
            var preTokenizer: PreTokenizerOp? = null
            var templateSpec: TemplateSpec? = null

            json.beginObject()
            while (json.hasNext()) {
                when (json.nextName()) {
                    "added_tokens" -> parseAddedTokens(json, vocab, literalMatch)
                    "normalizer" -> normalizer = HfTokenizerJsonParsers.parseNormalizer(json)
                    "pre_tokenizer" -> preTokenizer = HfTokenizerJsonParsers.parsePreTokenizer(json)
                    "post_processor" -> templateSpec = HfTokenizerJsonParsers.parsePostProcessor(json)
                    "model" -> {
                        json.beginObject()
                        while (json.hasNext()) {
                            when (json.nextName()) {
                                "type" -> {
                                    val t = json.nextString()
                                    require(t == "BPE") { "Unsupported tokenizer model type: $t" }
                                }
                                "unk_token" -> unkToken = if (json.peekToken() == JsonToken.NULL) {
                                    json.nextNull(); "<unk>"
                                } else json.nextString()
                                "byte_fallback" -> byteFallback = json.nextBoolean()
                                "vocab" -> {
                                    json.beginObject()
                                    while (json.hasNext()) vocab[json.nextName()] = json.nextInt()
                                    json.endObject()
                                    modelVocabParsed = true
                                    if (pendingMerges.isNotEmpty()) {
                                        addMerges(pendingMerges, vocab, merges)
                                        pendingMerges.clear()
                                    }
                                }
                                "merges" -> parseMerges(json, vocab, merges, pendingMerges, modelVocabParsed)
                                else -> json.skipValue()
                            }
                        }
                        json.endObject()
                    }
                    else -> json.skipValue()
                }
            }
            json.endObject()

            val byteIds = IntArray(256) { b ->
                val hex = b.toString(16).uppercase().padStart(2, '0')
                vocab["<0x$hex>"] ?: -1
            }
            val prefixIds = templateSpec?.resolveIds(templateSpec.prefix, vocab) ?: IntArray(0)
            val suffixIds = templateSpec?.resolveIds(templateSpec.suffix, vocab) ?: IntArray(0)
            val groupedLiterals = literalMatch.entries
                .sortedByDescending { it.key.length }
                .map { it.key to it.value }
                .groupBy { it.first[0] }

            return HfBpeTokenizer(
                vocab = vocab,
                merges = merges,
                byteFallback = byteFallback,
                unkId = vocab[unkToken] ?: -1,
                byteTokenIds = byteIds,
                literalTokensByFirstChar = groupedLiterals,
                normalizer = normalizer,
                preTokenizer = preTokenizer,
                prefixTokenIds = prefixIds,
                suffixTokenIds = suffixIds
            )
        }

        private fun parseAddedTokens(
            json: JsonStreamReader,
            vocab: MutableMap<String, Int>,
            literalMatch: MutableMap<String, Int>
        ) {
            if (json.peekToken() == JsonToken.NULL) { json.nextNull(); return }
            json.beginArray()
            while (json.hasNext()) {
                var id = -1
                var content = ""
                var special = false
                var normalized = true
                json.beginObject()
                while (json.hasNext()) {
                    when (json.nextName()) {
                        "id" -> id = json.nextInt()
                        "content" -> content = json.nextString()
                        "special" -> special = json.nextBoolean()
                        "normalized" -> normalized = json.nextBoolean()
                        else -> json.skipValue()
                    }
                }
                json.endObject()
                if (id >= 0 && content.isNotEmpty()) {
                    vocab.putIfAbsent(content, id)
                    if (special || !normalized) literalMatch[content] = id
                }
            }
            json.endArray()
        }

        private fun parseMerges(
            json: JsonStreamReader,
            vocab: Map<String, Int>,
            merges: MutableMap<Long, Long>,
            pending: MutableList<Pair<String, String>>,
            modelVocabParsed: Boolean
        ) {
            json.beginArray()
            var rank = 0
            while (json.hasNext()) {
                val pair = when (json.peekToken()) {
                    JsonToken.STRING -> {
                        val raw = json.nextString()
                        val sp = raw.indexOf(' ')
                        if (sp > 0) raw.substring(0, sp) to raw.substring(sp + 1) else null
                    }
                    JsonToken.BEGIN_ARRAY -> {
                        json.beginArray()
                        val a = if (json.hasNext()) json.nextString() else ""
                        val b = if (json.hasNext()) json.nextString() else ""
                        while (json.hasNext()) json.skipValue()
                        json.endArray()
                        if (a.isNotEmpty() || b.isNotEmpty()) a to b else null
                    }
                    else -> { json.skipValue(); null }
                }
                if (pair != null) {
                    if (!modelVocabParsed) pending += pair else putMerge(pair.first, pair.second, rank, vocab, merges)
                }
                rank++
            }
            json.endArray()
        }

        private fun addMerges(
            pending: List<Pair<String, String>>,
            vocab: Map<String, Int>,
            merges: MutableMap<Long, Long>
        ) = pending.forEachIndexed { rank, (l, r) -> putMerge(l, r, rank, vocab, merges) }

        private fun putMerge(
            left: String,
            right: String,
            rank: Int,
            vocab: Map<String, Int>,
            merges: MutableMap<Long, Long>
        ) {
            val lId = vocab[left] ?: return
            val rId = vocab[right] ?: return
            val mId = vocab["$left$right"] ?: return
            merges.putIfAbsent(pack(lId, rId), pack(rank, mId))
        }

        private fun pack(hi: Int, lo: Int): Long = (hi.toLong() shl 32) or (lo.toLong() and 0xffff_ffffL)
        private fun unpackHi(v: Long): Int = (v ushr 32).toInt()
        private fun unpackLo(v: Long): Int = v.toInt()
    }
}
