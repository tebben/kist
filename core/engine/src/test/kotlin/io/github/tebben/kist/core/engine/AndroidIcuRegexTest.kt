package io.github.tebben.kist.core.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

/**
 * Guards all production Kotlin regex patterns against constructs that OpenJDK accepts but Android's ICU4C regex
 * engine rejects at runtime with `PatternSyntaxException`.
 */
class AndroidIcuRegexTest {

    @Test
    fun `all main Kotlin regex patterns are Android ICU safe`() {
        val repoRoot = findRepoRoot()
        val scanDirs = listOf(
            "core/model/src/main",
            "core/engine/src/main",
            "core/data/src/main",
            "app/src/main"
        )

        var totalPatterns = 0
        val violations = mutableListOf<String>()

        for (relDir in scanDirs) {
            val dir = File(repoRoot, relDir)
            assertTrue("Expected source directory to exist: $dir", dir.isDirectory)
            val ktFiles = dir.walkTopDown().filter { it.isFile && it.extension == "kt" }.sortedBy { it.path }.toList()
            for (file in ktFiles) {
                val relPath = file.relativeTo(repoRoot).invariantSeparatorsPath
                val patterns = extractPatterns(file.readText())
                totalPatterns += patterns.size
                for (entry in patterns) {
                    for (issue in findIcuIssues(entry.pattern)) {
                        violations += "$relPath:${entry.line} — $issue\n  pattern: ${entry.pattern}"
                    }
                }
            }
        }

        assertTrue("Expected at least 50 extracted regex patterns across main sources, found $totalPatterns", totalPatterns >= 50)
        if (violations.isNotEmpty()) {
            fail("Found ${violations.size} Android ICU regex issue(s):\n\n${violations.joinToString("\n\n")}")
        }
    }

    @Test
    fun `scanner catches synthetic Android ICU incompatible patterns`() {
        val badPatterns = listOf(
            "[:.]" to "[:",
            "[:：]" to "[:",
            "(?iu)abc" to "inline",
            "(?u)abc" to "inline",
            "(?iu:abc)" to "inline",
            "[a[b]]" to "unescaped `[`",
            "[a--b]" to "`--`",
            "[a&&b]" to "`&&`",
            "\\pL" to "\\p",
            "[\\pL]" to "\\p",
            "foo{bar}" to "unescaped `{`"
        )
        for ((pattern, expectedHint) in badPatterns) {
            val issues = findIcuIssues(pattern)
            assertTrue("Expected issue for pattern `$pattern` (hint `$expectedHint`), got none", issues.isNotEmpty())
            assertTrue(
                "Expected issue mentioning `$expectedHint` for `$pattern`, got: $issues",
                issues.any { it.contains(expectedHint, ignoreCase = true) }
            )
        }
    }

    @Test
    fun `scanner accepts valid escaped patterns`() {
        val goodPatterns = listOf(
            """[\:.]""",
            """(?<![\d.,:])""",
            """\p{L}+""",
            """[^\s<>()\[\]{}"']""",
            """(?<unit>\d{1,3})""",
            """(?i)\b(${'$'}{weekdays.keys.joinToString("|")})\b"""
        )
        for (pattern in goodPatterns) {
            val issues = findIcuIssues(pattern)
            assertTrue("Expected no issues for valid pattern `$pattern`, got: $issues", issues.isEmpty())
        }
    }

    @Test
    fun `extractor strips comments, reads Pattern compile, unescapes regular strings, and substitutes constants`() {
        val sample = """
            package test
            import java.util.regex.Pattern

            object Sample {
                private const val BAD = "[:.]"
                private val SUFFIX = ${"\"\"\""}[:：]${"\"\"\""}
                // private val ignored = Regex("[:.]")
                /*
                 * private val alsoIgnored = Regex("(?iu)abc")
                 */
                private val a = Regex("${'$'}BAD")
                private val b = Regex(${"\"\"\""}foo${"\"\"\""} + SUFFIX)
                private val c = Pattern.compile("(?iu)abc", Pattern.CASE_INSENSITIVE)
                private val d = Regex("\\p{Mn}+")
                private val e = dateRegex("[:.]")
                private val f = Regex.escape("[:.]")
            }
        """.trimIndent()

        val extracted = extractPatterns(sample)
        assertEquals(listOf("[:.]", "foo[:：]", "(?iu)abc", "\\p{Mn}+"), extracted.map { it.pattern })
        assertTrue(findIcuIssues(extracted[0].pattern).isNotEmpty())
        assertTrue(findIcuIssues(extracted[1].pattern).isNotEmpty())
        assertTrue(findIcuIssues(extracted[2].pattern).isNotEmpty())
        assertTrue(findIcuIssues(extracted[3].pattern).isEmpty())
    }

    private data class ExtractedPattern(val line: Int, val pattern: String)
    private data class StringLiteral(val value: String, val endIndex: Int)
    private sealed interface ExprPart {
        data class Literal(val value: String) : ExprPart
        data class Ref(val name: String) : ExprPart
    }

    private fun findRepoRoot(): File {
        var dir: File? = File(System.getProperty("user.dir")).canonicalFile
        while (dir != null) {
            if (File(dir, "settings.gradle.kts").isFile) return dir
            dir = dir.parentFile
        }
        error("Could not locate repo root (settings.gradle.kts) above ${System.getProperty("user.dir")}")
    }

    private fun extractPatterns(source: String): List<ExtractedPattern> {
        val stripped = stripKotlinComments(source)
        val constants = extractStringConstants(stripped)
        val results = mutableListOf<ExtractedPattern>()

        var i = 0
        val n = stripped.length
        while (i < n) {
            val ch = stripped[i]
            if (ch == '"' || ch == '\'') {
                i = skipStringOrCharLiteral(stripped, i)
                continue
            }
            if (isIdentStart(ch)) {
                val start = i
                i++
                while (i < n && isIdentPart(stripped[i])) i++
                val word = stripped.substring(start, i)

                val isRegexCall = word == "Regex" &&
                    !isPrecededByKeyword(stripped, start, "fun") &&
                    !isPrecededByKeyword(stripped, start, "class")
                val isPatternCompileCall = word == "Pattern" && matchDotCompile(stripped, i) != null

                if (isRegexCall || isPatternCompileCall) {
                    val afterName = if (isPatternCompileCall) matchDotCompile(stripped, i)!! else i
                    val openParen = skipWhitespace(stripped, afterName)
                    if (openParen < n && stripped[openParen] == '(') {
                        val argStart = skipWhitespace(stripped, openParen + 1)
                        val parsed = parseStringExpr(stripped, argStart)
                        if (parsed != null) {
                            val afterExpr = skipWhitespace(stripped, parsed.second)
                            val terminator = stripped.getOrNull(afterExpr)
                            if (terminator == ',' || terminator == ')') {
                                val resolved = resolveExpr(parsed.first, constants)
                                if (resolved != null) {
                                    val line = 1 + stripped.substring(0, start).count { it == '\n' }
                                    results += ExtractedPattern(line, substituteConstants(resolved, constants))
                                }
                            }
                        }
                    }
                }
                continue
            }
            i++
        }
        return results
    }

    private fun matchDotCompile(text: String, afterPattern: Int): Int? {
        val dot = skipWhitespace(text, afterPattern)
        if (dot >= text.length || text[dot] != '.') return null
        val nameStart = skipWhitespace(text, dot + 1)
        if (!text.startsWith("compile", nameStart)) return null
        val nameEnd = nameStart + "compile".length
        if (nameEnd < text.length && isIdentPart(text[nameEnd])) return null
        return nameEnd
    }

    private fun extractStringConstants(stripped: String): Map<String, String> {
        val rawDefs = linkedMapOf<String, List<ExprPart>>()
        var i = 0
        val n = stripped.length
        while (i < n) {
            val ch = stripped[i]
            if (ch == '"' || ch == '\'') {
                i = skipStringOrCharLiteral(stripped, i)
                continue
            }
            if (isIdentStart(ch)) {
                val start = i
                i++
                while (i < n && isIdentPart(stripped[i])) i++
                if (stripped.substring(start, i) == "val") {
                    val nameStart = skipWhitespace(stripped, i)
                    val nameEnd = readIdentEnd(stripped, nameStart)
                    if (nameEnd > nameStart) {
                        val name = stripped.substring(nameStart, nameEnd)
                        var p = skipWhitespace(stripped, nameEnd)
                        if (p < n && stripped[p] == ':') {
                            p = skipWhitespace(stripped, p + 1)
                            if (!stripped.startsWith("String", p) || stripped.getOrNull(p + 6)?.let(::isIdentPart) == true) {
                                continue
                            }
                            p = skipWhitespace(stripped, p + 6)
                        }
                        if (p < n && stripped[p] == '=') {
                            val rhsStart = skipWhitespace(stripped, p + 1)
                            val parsed = parseStringExpr(stripped, rhsStart)
                            if (parsed != null) {
                                val afterRhs = skipWhitespace(stripped, parsed.second)
                                val next = stripped.getOrNull(afterRhs)
                                val next2 = stripped.getOrNull(afterRhs + 1)
                                val isMemberOrCall = next == '.' || next == '(' || (next == '?' && next2 == '.')
                                if (!isMemberOrCall) {
                                    rawDefs[name] = parsed.first
                                }
                            }
                        }
                    }
                }
                continue
            }
            i++
        }

        val resolved = linkedMapOf<String, String>()
        repeat(5) {
            for ((name, parts) in rawDefs) {
                val value = resolveExpr(parts, resolved) ?: continue
                resolved[name] = substituteConstants(value, resolved)
            }
        }
        return resolved
    }

    private fun resolveExpr(parts: List<ExprPart>, constants: Map<String, String>): String? {
        if (parts.none { it is ExprPart.Literal || (it is ExprPart.Ref && it.name in constants) }) return null
        val out = StringBuilder()
        for (part in parts) {
            when (part) {
                is ExprPart.Literal -> out.append(part.value)
                is ExprPart.Ref -> out.append(constants[part.name] ?: return null)
            }
        }
        return out.toString()
    }

    private fun parseStringExpr(text: String, start: Int): Pair<List<ExprPart>, Int>? {
        val parts = mutableListOf<ExprPart>()
        var p = skipWhitespace(text, start)
        while (true) {
            if (p >= text.length) break
            when {
                text[p] == '"' -> {
                    val literal = readStringLiteral(text, p) ?: return null
                    parts += ExprPart.Literal(literal.value)
                    p = literal.endIndex
                }
                isIdentStart(text[p]) -> {
                    val end = readIdentEnd(text, p)
                    parts += ExprPart.Ref(text.substring(p, end))
                    p = end
                }
                else -> break
            }
            val afterPart = skipWhitespace(text, p)
            if (afterPart < text.length && text[afterPart] == '+') {
                p = skipWhitespace(text, afterPart + 1)
            } else {
                p = afterPart
                break
            }
        }
        return if (parts.isEmpty()) null else parts to p
    }

    private fun substituteConstants(input: String, constants: Map<String, String>): String {
        if (constants.isEmpty()) return input
        var current = input
        repeat(5) {
            val next = BRACED_REF.replace(current) { match ->
                val name = match.groupValues[1]
                constants[name] ?: match.value
            }.let { afterBraced ->
                BARE_REF.replace(afterBraced) { match ->
                    val name = match.groupValues[1]
                    constants[name] ?: match.value
                }
            }
            if (next == current) return current
            current = next
        }
        return current
    }

    private fun stripKotlinComments(source: String): String {
        val out = StringBuilder(source.length)
        var i = 0
        val n = source.length
        while (i < n) {
            val ch = source[i]
            when {
                ch == '/' && i + 1 < n && source[i + 1] == '/' -> {
                    out.append("  ")
                    i += 2
                    while (i < n && source[i] != '\n') {
                        out.append(' ')
                        i++
                    }
                }
                ch == '/' && i + 1 < n && source[i + 1] == '*' -> {
                    out.append("  ")
                    i += 2
                    var depth = 1
                    while (i < n && depth > 0) {
                        when {
                            source[i] == '/' && i + 1 < n && source[i + 1] == '*' -> {
                                out.append("  ")
                                i += 2
                                depth++
                            }
                            source[i] == '*' && i + 1 < n && source[i + 1] == '/' -> {
                                out.append("  ")
                                i += 2
                                depth--
                            }
                            source[i] == '\n' -> {
                                out.append('\n')
                                i++
                            }
                            else -> {
                                out.append(' ')
                                i++
                            }
                        }
                    }
                }
                ch == '"' || ch == '\'' -> {
                    val end = skipStringOrCharLiteral(source, i)
                    out.append(source, i, end)
                    i = end
                }
                else -> {
                    out.append(ch)
                    i++
                }
            }
        }
        return out.toString()
    }

    private fun skipStringOrCharLiteral(text: String, start: Int): Int {
        val n = text.length
        if (text[start] == '\'') {
            var i = start + 1
            while (i < n) {
                if (text[i] == '\\') {
                    i += 2
                } else if (text[i] == '\'') {
                    return i + 1
                } else {
                    i++
                }
            }
            return n
        }
        if (text.startsWith("\"\"\"", start)) {
            var i = start + 3
            while (i < n) {
                if (text[i] == '$' && i + 1 < n && text[i + 1] == '{') {
                    i = skipBalancedBraces(text, i + 1)
                } else if (text.startsWith("\"\"\"", i)) {
                    var qEnd = i + 3
                    while (qEnd < n && text[qEnd] == '"') qEnd++
                    return qEnd
                } else {
                    i++
                }
            }
            return n
        }
        var i = start + 1
        while (i < n) {
            when {
                text[i] == '\\' -> i += 2
                text[i] == '$' && i + 1 < n && text[i + 1] == '{' -> i = skipBalancedBraces(text, i + 1)
                text[i] == '"' -> return i + 1
                else -> i++
            }
        }
        return n
    }

    private fun readStringLiteral(text: String, start: Int): StringLiteral? {
        val n = text.length
        if (text.startsWith("\"\"\"", start)) {
            var i = start + 3
            while (i < n) {
                if (text[i] == '$' && i + 1 < n && text[i + 1] == '{') {
                    i = skipBalancedBraces(text, i + 1)
                } else if (text.startsWith("\"\"\"", i)) {
                    var qEnd = i + 3
                    while (qEnd < n && text[qEnd] == '"') qEnd++
                    return StringLiteral(text.substring(start + 3, qEnd - 3), qEnd)
                } else {
                    i++
                }
            }
            return null
        }
        if (text[start] != '"') return null
        val out = StringBuilder()
        var i = start + 1
        while (i < n) {
            val ch = text[i]
            when {
                ch == '\\' && i + 1 < n -> {
                    val esc = text[i + 1]
                    when (esc) {
                        '\\' -> { out.append('\\'); i += 2 }
                        '"' -> { out.append('"'); i += 2 }
                        '\'' -> { out.append('\''); i += 2 }
                        'n' -> { out.append('\n'); i += 2 }
                        'r' -> { out.append('\r'); i += 2 }
                        't' -> { out.append('\t'); i += 2 }
                        'b' -> { out.append('\b'); i += 2 }
                        '$' -> { out.append('$'); i += 2 }
                        'u' -> {
                            val code = if (i + 6 <= n) text.substring(i + 2, i + 6).toIntOrNull(16) else null
                            if (code != null) {
                                out.append(code.toChar())
                                i += 6
                            } else {
                                out.append("\\u")
                                i += 2
                            }
                        }
                        else -> { out.append('\\').append(esc); i += 2 }
                    }
                }
                ch == '$' && i + 1 < n && text[i + 1] == '{' -> {
                    val end = skipBalancedBraces(text, i + 1)
                    out.append(text, i, end)
                    i = end
                }
                ch == '"' -> return StringLiteral(out.toString(), i + 1)
                else -> { out.append(ch); i++ }
            }
        }
        return null
    }

    private fun skipBalancedBraces(text: String, openBrace: Int): Int {
        var i = openBrace + 1
        var depth = 1
        val n = text.length
        while (i < n && depth > 0) {
            val ch = text[i]
            when {
                ch == '"' || ch == '\'' -> i = skipStringOrCharLiteral(text, i)
                ch == '{' -> { depth++; i++ }
                ch == '}' -> { depth--; i++ }
                else -> i++
            }
        }
        return i
    }

    private fun findIcuIssues(pattern: String): List<String> {
        val issues = mutableListOf<String>()
        var i = 0
        val n = pattern.length
        var inCharClass = false
        var firstContentIdx = -1

        while (i < n) {
            val ch = pattern[i]
            if (!inCharClass) {
                when {
                    ch == '\\' -> {
                        if (i + 1 >= n) break
                        val next = pattern[i + 1]
                        when (next) {
                            'Q' -> {
                                val endQuote = pattern.indexOf("\\E", i + 2)
                                i = if (endQuote >= 0) endQuote + 2 else n
                            }
                            'p', 'P' -> {
                                val close = if (i + 2 < n && pattern[i + 2] == '{') pattern.indexOf('}', i + 3) else -1
                                if (close > i + 3) {
                                    i = close + 1
                                } else {
                                    issues += "Use `\\$next{...}` with braces (rule e: `\\p`/`\\P` must be followed by `{...}`)"
                                    i += 2
                                }
                            }
                            'x', 'u', 'N' -> {
                                if (i + 2 < n && pattern[i + 2] == '{') {
                                    val close = pattern.indexOf('}', i + 3)
                                    i = if (close >= 0) close + 1 else n
                                } else {
                                    i += 2
                                }
                            }
                            else -> i += 2
                        }
                    }
                    ch == '$' && i + 1 < n && pattern[i + 1] == '{' -> {
                        i = skipBalancedBraces(pattern, i + 1)
                    }
                    ch == '(' && i + 1 < n && pattern[i + 1] == '?' -> {
                        var p = i + 2
                        while (p < n && (pattern[p] in 'a'..'z' || pattern[p] in 'A'..'Z' || pattern[p] == '-')) p++
                        if (p > i + 2 && p < n && (pattern[p] == ')' || pattern[p] == ':')) {
                            val flags = pattern.substring(i + 2, p)
                            if (flags.contains('u') || flags.contains('U')) {
                                issues += "Avoid inline `(?$flags)` flag; use Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CASE (rule b)"
                            }
                            i = p + 1
                        } else {
                            i += 2
                        }
                    }
                    ch == '[' -> {
                        if (i + 1 < n && pattern[i + 1] == ':') {
                            issues += "Escape `[:` as `[\\:` or move `:` later in the character class (rule a: Android ICU treats `[:` as a POSIX property)"
                        }
                        inCharClass = true
                        firstContentIdx = if (i + 1 < n && pattern[i + 1] == '^') i + 2 else i + 1
                        i++
                    }
                    ch == '{' -> {
                        val quantMatch = QUANTIFIER.find(pattern, i)
                        if (quantMatch != null && quantMatch.range.first == i) {
                            i = quantMatch.range.last + 1
                        } else {
                            issues += "Escape unescaped `{` outside a character class as `\\{` unless it is a `{m}`, `{m,}`, or `{m,n}` quantifier (rule f)"
                            i++
                        }
                    }
                    else -> i++
                }
            } else {
                when {
                    ch == '\\' -> {
                        if (i + 1 >= n) break
                        val next = pattern[i + 1]
                        when (next) {
                            'Q' -> {
                                val endQuote = pattern.indexOf("\\E", i + 2)
                                i = if (endQuote >= 0) endQuote + 2 else n
                            }
                            'p', 'P' -> {
                                val close = if (i + 2 < n && pattern[i + 2] == '{') pattern.indexOf('}', i + 3) else -1
                                if (close > i + 3) {
                                    i = close + 1
                                } else {
                                    issues += "Use `\\$next{...}` with braces (rule e: `\\p`/`\\P` must be followed by `{...}`)"
                                    i += 2
                                }
                            }
                            else -> i += 2
                        }
                    }
                    ch == '[' -> {
                        issues += "Escape unescaped `[` inside a character class as `\\[` (rule c)"
                        i++
                    }
                    (ch == '-' && i + 1 < n && pattern[i + 1] == '-') ||
                        (ch == '&' && i + 1 < n && pattern[i + 1] == '&') -> {
                        val pair = pattern.substring(i, i + 2)
                        issues += "Avoid `$pair` inside a character class; escape it for Android ICU (rule d)"
                        i += 2
                    }
                    ch == ']' && i > firstContentIdx -> {
                        inCharClass = false
                        i++
                    }
                    else -> i++
                }
            }
        }
        return issues
    }

    private fun isPrecededByKeyword(text: String, index: Int, keyword: String): Boolean {
        var p = index - 1
        while (p >= 0 && text[p].isWhitespace()) p--
        val end = p + 1
        val start = end - keyword.length
        if (start < 0 || !text.startsWith(keyword, start)) return false
        return start == 0 || !isIdentPart(text[start - 1])
    }

    private fun skipWhitespace(text: String, start: Int): Int {
        var i = start
        while (i < text.length && text[i].isWhitespace()) i++
        return i
    }

    private fun readIdentEnd(text: String, start: Int): Int {
        if (start >= text.length || !isIdentStart(text[start])) return start
        var i = start + 1
        while (i < text.length && isIdentPart(text[i])) i++
        return i
    }

    private fun isIdentStart(ch: Char): Boolean = ch == '_' || ch in 'a'..'z' || ch in 'A'..'Z'
    private fun isIdentPart(ch: Char): Boolean = isIdentStart(ch) || ch in '0'..'9'

    companion object {
        private val BRACED_REF = Regex("""\$\{([A-Za-z_][A-Za-z0-9_]*)\}""")
        private val BARE_REF = Regex("""\$([A-Za-z_][A-Za-z0-9_]*)(?![A-Za-z0-9_])""")
        private val QUANTIFIER = Regex("""\{\d+(?:,\d*)?\}""")
    }
}
