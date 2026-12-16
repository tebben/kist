package io.github.tebben.kist.core.engine

import java.text.Normalizer

internal sealed interface NormalizerOp {
    fun apply(text: String): String

    data class Sequence(val ops: List<NormalizerOp>) : NormalizerOp {
        override fun apply(text: String): String = ops.fold(text) { acc, op -> op.apply(acc) }
    }

    data class Replace(val regex: Regex?, val literal: String?, val content: String) : NormalizerOp {
        override fun apply(text: String): String = when {
            literal != null -> text.replace(literal, content)
            regex != null -> regex.replace(text, content)
            else -> text
        }
    }

    data class Prepend(val prefix: String) : NormalizerOp {
        override fun apply(text: String): String =
            if (text.isEmpty() || text.startsWith(prefix)) text else prefix + text
    }

    data object Nfc : NormalizerOp {
        override fun apply(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFC)
    }

    data object Nfkc : NormalizerOp {
        override fun apply(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFKC)
    }

    data object Lowercase : NormalizerOp {
        override fun apply(text: String): String = text.lowercase()
    }

    data class Strip(val left: Boolean, val right: Boolean) : NormalizerOp {
        override fun apply(text: String): String = when {
            left && right -> text.trim()
            left -> text.trimStart()
            right -> text.trimEnd()
            else -> text
        }
    }
}

internal sealed interface PreTokenizerOp {
    fun split(text: String): List<String>

    data class Sequence(val ops: List<PreTokenizerOp>) : PreTokenizerOp {
        override fun split(text: String): List<String> = ops.fold(listOf(text)) { pieces, op ->
            pieces.flatMap { op.split(it) }
        }
    }

    data class Metaspace(val replacement: String, val prepend: Boolean, val split: Boolean) : PreTokenizerOp {
        override fun split(text: String): List<String> {
            if (text.isEmpty()) return emptyList()
            var s = text.replace(" ", replacement)
            if (prepend && !s.startsWith(replacement)) s = replacement + s
            if (!split) return listOf(s)
            val out = mutableListOf<String>()
            var start = 0
            var pos = s.indexOf(replacement, startIndex = if (s.startsWith(replacement)) replacement.length else 0)
            while (pos >= 0) {
                if (pos > start) out += s.substring(start, pos)
                start = pos
                pos = s.indexOf(replacement, startIndex = pos + replacement.length)
            }
            if (start < s.length) out += s.substring(start)
            return out
        }
    }

    data class Digits(val individual: Boolean) : PreTokenizerOp {
        private val pattern = if (individual) Regex("""\d|[^\d]+""") else Regex("""\d+|[^\d]+""")
        override fun split(text: String): List<String> = pattern.findAll(text).map { it.value }.toList()
    }

    data class Split(
        val regex: Regex?,
        val literal: String?,
        val behavior: String,
        val invert: Boolean
    ) : PreTokenizerOp {
        override fun split(text: String): List<String> {
            val re = regex ?: literal?.let { Regex.fromLiteral(it) } ?: return listOf(text)
            val matches = re.findAll(text).toList()
            if (matches.isEmpty()) return if (text.isEmpty() || invert) emptyList() else listOf(text)
            if (invert && (behavior == "Isolated" || behavior == "Removed")) {
                return matches.map { it.value }.filter { it.isNotEmpty() }
            }
            val out = mutableListOf<String>()
            var cursor = 0
            var pendingPrefix = ""
            for (m in matches) {
                val pre = text.substring(cursor, m.range.first)
                val hit = m.value
                when (behavior) {
                    "Removed" -> if (pre.isNotEmpty()) out += pre
                    "MergedWithPrevious" -> (pre + hit).takeIf { it.isNotEmpty() }?.let { out += it }
                    "MergedWithNext" -> {
                        (pendingPrefix + pre).takeIf { it.isNotEmpty() }?.let { out += it }
                        pendingPrefix = hit
                    }
                    else -> {
                        if (pre.isNotEmpty()) out += pre
                        if (hit.isNotEmpty()) out += hit
                    }
                }
                cursor = m.range.last + 1
            }
            (pendingPrefix + text.substring(cursor)).takeIf { it.isNotEmpty() }?.let { out += it }
            return out
        }
    }

    data object WhitespaceSplit : PreTokenizerOp {
        override fun split(text: String): List<String> = text.split(Regex("""\s+""")).filter { it.isNotEmpty() }
    }
}

internal data class TemplateSpec(
    val prefix: List<String>,
    val suffix: List<String>,
    val specialTokens: Map<String, List<Int>>
) {
    fun resolveIds(names: List<String>, vocab: Map<String, Int>): IntArray =
        names.flatMap { name -> specialTokens[name] ?: listOfNotNull(vocab[name]) }.toIntArray()
}

internal object HfTokenizerJsonParsers {

    fun parseNormalizer(json: JsonStreamReader): NormalizerOp? {
        if (json.peekToken() == JsonToken.NULL) { json.nextNull(); return null }
        var type = ""
        val ops = mutableListOf<NormalizerOp>()
        var regex: Regex? = null
        var literal: String? = null
        var content = ""
        var prepend = ""
        var stripLeft = true
        var stripRight = true

        json.beginObject()
        while (json.hasNext()) {
            when (json.nextName()) {
                "type" -> type = json.nextString()
                "normalizers" -> {
                    json.beginArray()
                    while (json.hasNext()) parseNormalizer(json)?.let { ops += it }
                    json.endArray()
                }
                "pattern" -> parsePattern(json).let { regex = it.first; literal = it.second }
                "content" -> content = json.nextString()
                "prepend" -> prepend = json.nextString()
                "strip_left" -> stripLeft = json.nextBoolean()
                "strip_right" -> stripRight = json.nextBoolean()
                else -> json.skipValue()
            }
        }
        json.endObject()
        return when (type) {
            "Sequence" -> NormalizerOp.Sequence(ops)
            "Replace" -> NormalizerOp.Replace(regex, literal, content)
            "Prepend" -> NormalizerOp.Prepend(prepend)
            "NFC" -> NormalizerOp.Nfc
            "NFKC" -> NormalizerOp.Nfkc
            "Lowercase" -> NormalizerOp.Lowercase
            "Strip" -> NormalizerOp.Strip(stripLeft, stripRight)
            else -> null
        }
    }

    fun parsePreTokenizer(json: JsonStreamReader): PreTokenizerOp? {
        if (json.peekToken() == JsonToken.NULL) { json.nextNull(); return null }
        var type = ""
        val ops = mutableListOf<PreTokenizerOp>()
        var replacement = "▁"
        var prependScheme = "always"
        var addPrefixSpace: Boolean? = null
        var split = true
        var individualDigits = false
        var regex: Regex? = null
        var literal: String? = null
        var behavior = "Isolated"
        var invert = false

        json.beginObject()
        while (json.hasNext()) {
            when (json.nextName()) {
                "type" -> type = json.nextString()
                "pretokenizers" -> {
                    json.beginArray()
                    while (json.hasNext()) parsePreTokenizer(json)?.let { ops += it }
                    json.endArray()
                }
                "replacement" -> replacement = json.nextString()
                "prepend_scheme" -> prependScheme = json.nextString()
                "add_prefix_space" -> addPrefixSpace = json.nextBoolean()
                "split" -> split = json.nextBoolean()
                "individual_digits" -> individualDigits = json.nextBoolean()
                "pattern" -> parsePattern(json).let { regex = it.first; literal = it.second }
                "behavior" -> behavior = json.nextString()
                "invert" -> invert = json.nextBoolean()
                else -> json.skipValue()
            }
        }
        json.endObject()
        return when (type) {
            "Sequence" -> PreTokenizerOp.Sequence(ops)
            "Metaspace" -> PreTokenizerOp.Metaspace(
                replacement = replacement,
                prepend = addPrefixSpace ?: (prependScheme != "never"),
                split = split
            )
            "Digits" -> PreTokenizerOp.Digits(individualDigits)
            "Split" -> PreTokenizerOp.Split(regex, literal, behavior, invert)
            "WhitespaceSplit", "Whitespace" -> PreTokenizerOp.WhitespaceSplit
            else -> null
        }
    }

    fun parsePostProcessor(json: JsonStreamReader): TemplateSpec? {
        if (json.peekToken() == JsonToken.NULL) { json.nextNull(); return null }
        var type = ""
        var nested: TemplateSpec? = null
        val prefix = mutableListOf<String>()
        val suffix = mutableListOf<String>()
        val specials = mutableMapOf<String, List<Int>>()

        json.beginObject()
        while (json.hasNext()) {
            when (json.nextName()) {
                "type" -> type = json.nextString()
                "processors" -> {
                    json.beginArray()
                    while (json.hasNext()) parsePostProcessor(json)?.let { nested = it }
                    json.endArray()
                }
                "single" -> parseTemplateSequence(json, prefix, suffix)
                "special_tokens" -> parseTemplateSpecials(json, specials)
                else -> json.skipValue()
            }
        }
        json.endObject()
        return when (type) {
            "TemplateProcessing" -> TemplateSpec(prefix, suffix, specials)
            "Sequence" -> nested
            else -> null
        }
    }

    private fun parseTemplateSequence(
        json: JsonStreamReader,
        prefix: MutableList<String>,
        suffix: MutableList<String>
    ) {
        var seenSequence = false
        json.beginArray()
        while (json.hasNext()) {
            json.beginObject()
            while (json.hasNext()) {
                when (json.nextName()) {
                    "Sequence" -> { seenSequence = true; json.skipValue() }
                    "SpecialToken" -> {
                        var tokId = ""
                        json.beginObject()
                        while (json.hasNext()) {
                            if (json.nextName() == "id") tokId = json.nextString() else json.skipValue()
                        }
                        json.endObject()
                        if (tokId.isNotEmpty()) if (seenSequence) suffix += tokId else prefix += tokId
                    }
                    else -> json.skipValue()
                }
            }
            json.endObject()
        }
        json.endArray()
    }

    private fun parseTemplateSpecials(
        json: JsonStreamReader,
        specials: MutableMap<String, List<Int>>
    ) {
        json.beginObject()
        while (json.hasNext()) {
            val key = json.nextName()
            val ids = mutableListOf<Int>()
            json.beginObject()
            while (json.hasNext()) {
                if (json.nextName() == "ids") {
                    json.beginArray()
                    while (json.hasNext()) ids += json.nextInt()
                    json.endArray()
                } else json.skipValue()
            }
            json.endObject()
            specials[key] = ids
        }
        json.endObject()
    }

    private fun parsePattern(json: JsonStreamReader): Pair<Regex?, String?> {
        var regex: Regex? = null
        var literal: String? = null
        json.beginObject()
        while (json.hasNext()) {
            when (json.nextName()) {
                "Regex" -> regex = Regex(json.nextString())
                "String" -> literal = json.nextString()
                else -> json.skipValue()
            }
        }
        json.endObject()
        return regex to literal
    }
}
