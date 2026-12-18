package io.github.tebben.kist.core.engine

import java.io.File

/** Recognition model preprocessing and dictionary configuration parsed from `rec_config.yml` or `.txt`. */
data class PaddleOcrConfig(
    val characterDict: List<String>,
    val recImageHeight: Int = DEFAULT_REC_HEIGHT,
    val recImageWidth: Int = DEFAULT_REC_WIDTH,
    val useSpaceChar: Boolean = true
) {
    companion object {
        const val DEFAULT_REC_HEIGHT = 48
        const val DEFAULT_REC_WIDTH = 320
    }
}

/**
 * Pure-JVM parser for PaddleOCR / PaddleX `rec_config.yml` (`inference.yml`) and plain line-based
 * character dictionary `.txt` files without external YAML dependencies.
 */
object PaddleOcrConfigParser {

    fun parseFile(file: File): PaddleOcrConfig = parse(file.readText(Charsets.UTF_8))

    fun parse(content: String): PaddleOcrConfig {
        val lines = content.split('\n')
        val looksLikeYaml = lines.any { line ->
            val trimmed = line.trimStart()
            trimmed.startsWith("character_dict:") ||
                trimmed.startsWith("PostProcess:") ||
                trimmed.startsWith("PreProcess:") ||
                trimmed.startsWith("Global:")
        }
        return if (looksLikeYaml) parseYaml(lines) else parsePlainDict(lines)
    }

    private fun parseYaml(lines: List<String>): PaddleOcrConfig {
        var recHeight = PaddleOcrConfig.DEFAULT_REC_HEIGHT
        var recWidth = PaddleOcrConfig.DEFAULT_REC_WIDTH
        var useSpaceChar = true
        val characterDict = mutableListOf<String>()

        var inRecResize = false
        var recResizeIndent = -1
        var readingImageShape = false
        var imageShapeIndent = -1
        val shapeValues = mutableListOf<Int>()

        var readingDict = false
        var dictIndent = -1

        for (rawLine in lines) {
            val line = rawLine.trimEnd('\r')
            // YAML 1.2 whitespace is strictly ASCII space/tab; Kotlin's String.trim() strips Unicode
            // space separators like U+3000 (the first unquoted entry in PP-OCRv5's character_dict),
            // which dropped entry 0 and shifted every subsequent CTC class index by one.
            val trimmed = line.trimYamlWhitespace()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) continue

            val indent = line.indexOfFirst { !isYamlWhitespace(it) }.coerceAtLeast(0)

            if (readingDict) {
                val isListEntry = trimmed.startsWith("- ") || trimmed == "-"
                if (indent >= dictIndent && isListEntry) {
                    val token = parseSequenceScalar(trimmed)
                    if (token.isNotEmpty()) {
                        characterDict += token
                    }
                    continue
                }
                if (indent <= dictIndent && !isListEntry) {
                    readingDict = false
                }
            }

            if (readingImageShape) {
                val isListEntry = trimmed.startsWith("- ")
                if (indent >= imageShapeIndent && isListEntry) {
                    val num = parseSequenceScalar(trimmed).toIntOrNull()
                    if (num != null) shapeValues += num
                    continue
                }
                applyShapeValues(shapeValues)?.let { (h, w) ->
                    recHeight = h
                    recWidth = w
                }
                shapeValues.clear()
                readingImageShape = false
            }

            if (inRecResize && indent <= recResizeIndent && !trimmed.startsWith("- RecResizeImg:")) {
                inRecResize = false
            }

            when {
                trimmed.startsWith("- RecResizeImg:") || trimmed.startsWith("RecResizeImg:") -> {
                    inRecResize = true
                    recResizeIndent = indent
                }
                trimmed.startsWith("image_shape:") -> {
                    val inline = trimmed.substringAfter("image_shape:").trim()
                    if (inline.startsWith("[") && inline.endsWith("]")) {
                        val nums = inline.removeSurrounding("[", "]")
                            .split(',')
                            .mapNotNull { it.trim().toIntOrNull() }
                        applyShapeValues(nums)?.let { (h, w) ->
                            recHeight = h
                            recWidth = w
                        }
                    } else if (inline.isEmpty() || inline.startsWith("#")) {
                        readingImageShape = true
                        imageShapeIndent = indent
                        shapeValues.clear()
                    } else if (inRecResize) {
                        val nums = inline.split(',', ' ')
                            .mapNotNull { it.trim().toIntOrNull() }
                        applyShapeValues(nums)?.let { (h, w) ->
                            recHeight = h
                            recWidth = w
                        }
                    }
                }
                trimmed.startsWith("use_space_char:") -> {
                    val value = stripUnquotedComment(trimmed.substringAfter("use_space_char:").trim())
                    if (value.equals("false", ignoreCase = true)) {
                        useSpaceChar = false
                    } else if (value.equals("true", ignoreCase = true)) {
                        useSpaceChar = true
                    }
                }
                trimmed.startsWith("character_dict:") -> {
                    readingDict = true
                    dictIndent = indent
                    val inline = trimmed.substringAfter("character_dict:").trimYamlWhitespace()
                    if (inline.startsWith("[") && inline.endsWith("]")) {
                        val items = parseFlowList(inline)
                        characterDict.addAll(items)
                        readingDict = false
                    }
                }
            }
        }

        if (readingImageShape) {
            applyShapeValues(shapeValues)?.let { (h, w) ->
                recHeight = h
                recWidth = w
            }
        }

        require(characterDict.isNotEmpty()) {
            "PaddleOCR rec_config.yml contains an empty or missing character_dict."
        }

        return PaddleOcrConfig(
            characterDict = characterDict,
            recImageHeight = recHeight,
            recImageWidth = recWidth,
            useSpaceChar = useSpaceChar
        )
    }

    private fun parsePlainDict(lines: List<String>): PaddleOcrConfig {
        val dict = lines
            .map { it.trimEnd('\r') }
            .filter { it.isNotEmpty() }
        require(dict.isNotEmpty()) {
            "PaddleOCR dictionary file is empty."
        }
        return PaddleOcrConfig(characterDict = dict)
    }

    private fun applyShapeValues(nums: List<Int>): Pair<Int, Int>? = when {
        nums.size >= 3 && nums[1] > 0 && nums[2] > 0 -> nums[1] to nums[2]
        nums.size == 2 && nums[0] > 0 && nums[1] > 0 -> nums[0] to nums[1]
        else -> null
    }

    private fun parseSequenceScalar(trimmedLine: String): String {
        if (trimmedLine == "-") return ""
        val body = trimmedLine.substring(2).trimStartYamlWhitespace()
        return parseScalar(body)
    }

    private fun parseFlowList(flow: String): List<String> {
        val inner = flow.removeSurrounding("[", "]").trimYamlWhitespace()
        if (inner.isEmpty()) return emptyList()
        val result = mutableListOf<String>()
        var i = 0
        while (i < inner.length) {
            while (i < inner.length && (inner[i] == ',' || isYamlWhitespace(inner[i]))) i++
            if (i >= inner.length) break
            val ch = inner[i]
            if (ch == '\'' || ch == '"') {
                val (parsed, nextIdx) = readQuotedWithEndIndex(inner, i, ch)
                if (parsed.isNotEmpty()) result += parsed
                i = nextIdx
            } else {
                val end = inner.indexOf(',', i).let { if (it < 0) inner.length else it }
                val token = inner.substring(i, end).trimYamlWhitespace()
                if (token.isNotEmpty()) result += token
                i = end + 1
            }
        }
        return result
    }

    private fun parseScalar(body: String): String {
        if (body.isEmpty()) return ""
        return when (body[0]) {
            '\'' -> readQuotedWithEndIndex(body, 0, '\'').first
            '"' -> readQuotedWithEndIndex(body, 0, '"').first
            else -> stripUnquotedComment(body).trimEndYamlWhitespace()
        }
    }

    private fun readQuotedWithEndIndex(text: String, startIndex: Int, quote: Char): Pair<String, Int> {
        return if (quote == '\'') {
            parseSingleQuoted(text, startIndex)
        } else {
            parseDoubleQuoted(text, startIndex)
        }
    }

    private fun parseSingleQuoted(text: String, startIndex: Int): Pair<String, Int> {
        val sb = StringBuilder()
        var i = startIndex + 1
        while (i < text.length) {
            val ch = text[i]
            if (ch == '\'') {
                if (i + 1 < text.length && text[i + 1] == '\'') {
                    sb.append('\'')
                    i += 2
                    continue
                }
                return sb.toString() to (i + 1)
            }
            sb.append(ch)
            i++
        }
        return sb.toString() to text.length
    }

    private fun parseDoubleQuoted(text: String, startIndex: Int): Pair<String, Int> {
        val sb = StringBuilder()
        var i = startIndex + 1
        while (i < text.length) {
            val ch = text[i]
            if (ch == '"') return sb.toString() to (i + 1)
            if (ch == '\\' && i + 1 < text.length) {
                i = appendDoubleQuotedEscape(text, i, sb)
                continue
            }
            sb.append(ch)
            i++
        }
        return sb.toString() to text.length
    }

    private fun appendDoubleQuotedEscape(text: String, slashIdx: Int, sb: StringBuilder): Int {
        val next = text[slashIdx + 1]
        when (next) {
            '\\' -> sb.append('\\')
            '"' -> sb.append('"')
            '/' -> sb.append('/')
            'n' -> sb.append('\n')
            'r' -> sb.append('\r')
            't' -> sb.append('\t')
            '0' -> sb.append('\u0000')
            'b' -> sb.append('\b')
            'f' -> sb.append('\u000C')
            'a' -> sb.append('\u0007')
            'v' -> sb.append('\u000B')
            'e' -> sb.append('\u001B')
            '_' -> sb.append('\u00A0')
            'N' -> sb.append('\u0085')
            'L' -> sb.append('\u2028')
            'P' -> sb.append('\u2029')
            'x' -> return appendHexEscape(text, slashIdx + 2, 2, next, sb)
            'u' -> return appendHexEscape(text, slashIdx + 2, 4, next, sb)
            'U' -> return appendHexEscape(text, slashIdx + 2, 8, next, sb)
            else -> sb.append(next)
        }
        return slashIdx + 2
    }

    private fun appendHexEscape(
        text: String,
        hexStart: Int,
        digits: Int,
        fallbackChar: Char,
        sb: StringBuilder
    ): Int {
        val end = (hexStart + digits).coerceAtMost(text.length)
        val hex = text.substring(hexStart, end)
        val code = if (hex.length == digits) hex.toIntOrNull(16) else null
        return if (code != null && Character.isValidCodePoint(code)) {
            sb.append(Character.toChars(code))
            hexStart + digits
        } else {
            sb.append(fallbackChar)
            hexStart
        }
    }

    private fun stripUnquotedComment(scalar: String): String {
        val commentIdx = scalar.indexOf(" #")
        return if (commentIdx >= 0) scalar.substring(0, commentIdx) else scalar
    }

    private fun isYamlWhitespace(ch: Char): Boolean = ch == ' ' || ch == '\t'

    private fun String.trimYamlWhitespace(): String = trim(::isYamlWhitespace)

    private fun String.trimStartYamlWhitespace(): String = trimStart(::isYamlWhitespace)

    private fun String.trimEndYamlWhitespace(): String = trimEnd(::isYamlWhitespace)
}
