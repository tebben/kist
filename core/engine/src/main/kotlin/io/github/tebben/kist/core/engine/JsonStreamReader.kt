package io.github.tebben.kist.core.engine

import java.io.BufferedReader
import java.io.Closeable
import java.io.Reader

enum class JsonToken {
    BEGIN_OBJECT,
    END_OBJECT,
    BEGIN_ARRAY,
    END_ARRAY,
    NAME,
    STRING,
    NUMBER,
    BOOLEAN,
    NULL,
    END_DOCUMENT
}

/**
 * Minimal zero-dependency streaming JSON pull-parser for pure-JVM `:core:engine`.
 * Avoids multi-hundred-megabyte DOM allocations when loading 20+ MB `tokenizer.json` files.
 */
class JsonStreamReader(reader: Reader) : Closeable {

    private val input = if (reader is BufferedReader) reader else BufferedReader(reader, 64 * 1024)
    private var pushedChar = -1
    private var peeked = PEEKED_NONE
    private var peekedString = ""
    private var stack = IntArray(32).apply { this[0] = EMPTY_DOCUMENT }
    private var stackSize = 1

    fun peekToken(): JsonToken = when (doPeek()) {
        PEEKED_BEGIN_OBJECT -> JsonToken.BEGIN_OBJECT
        PEEKED_END_OBJECT -> JsonToken.END_OBJECT
        PEEKED_BEGIN_ARRAY -> JsonToken.BEGIN_ARRAY
        PEEKED_END_ARRAY -> JsonToken.END_ARRAY
        PEEKED_NAME -> JsonToken.NAME
        PEEKED_STRING -> JsonToken.STRING
        PEEKED_NUMBER -> JsonToken.NUMBER
        PEEKED_TRUE, PEEKED_FALSE -> JsonToken.BOOLEAN
        PEEKED_NULL -> JsonToken.NULL
        PEEKED_EOF -> JsonToken.END_DOCUMENT
        else -> error("Unexpected peek state: $peeked")
    }

    fun hasNext(): Boolean {
        val t = peekToken()
        return t != JsonToken.END_OBJECT && t != JsonToken.END_ARRAY && t != JsonToken.END_DOCUMENT
    }

    fun beginObject() {
        expect(PEEKED_BEGIN_OBJECT, "BEGIN_OBJECT")
        pushScope(EMPTY_OBJECT)
        peeked = PEEKED_NONE
    }

    fun endObject() {
        expect(PEEKED_END_OBJECT, "END_OBJECT")
        stackSize--
        peeked = PEEKED_NONE
    }

    fun beginArray() {
        expect(PEEKED_BEGIN_ARRAY, "BEGIN_ARRAY")
        pushScope(EMPTY_ARRAY)
        peeked = PEEKED_NONE
    }

    fun endArray() {
        expect(PEEKED_END_ARRAY, "END_ARRAY")
        stackSize--
        peeked = PEEKED_NONE
    }

    fun nextName(): String {
        expect(PEEKED_NAME, "NAME")
        peeked = PEEKED_NONE
        stack[stackSize - 1] = DANGLING_NAME
        return peekedString
    }

    fun nextString(): String {
        expect(PEEKED_STRING, "STRING")
        peeked = PEEKED_NONE
        return peekedString
    }

    fun nextInt(): Int {
        expect(PEEKED_NUMBER, "NUMBER")
        peeked = PEEKED_NONE
        return peekedString.toIntOrNull() ?: peekedString.toDouble().toInt()
    }

    fun nextLong(): Long {
        expect(PEEKED_NUMBER, "NUMBER")
        peeked = PEEKED_NONE
        return peekedString.toLongOrNull() ?: peekedString.toDouble().toLong()
    }

    fun nextBoolean(): Boolean {
        val p = doPeek()
        peeked = PEEKED_NONE
        return when (p) {
            PEEKED_TRUE -> true
            PEEKED_FALSE -> false
            else -> throw IllegalStateException("Expected BOOLEAN but was ${peekToken()}")
        }
    }

    fun nextNull() {
        expect(PEEKED_NULL, "NULL")
        peeked = PEEKED_NONE
    }

    fun skipValue() {
        var depth = 0
        do {
            when (doPeek()) {
                PEEKED_BEGIN_ARRAY -> {
                    pushScope(EMPTY_ARRAY)
                    depth++
                }
                PEEKED_BEGIN_OBJECT -> {
                    pushScope(EMPTY_OBJECT)
                    depth++
                }
                PEEKED_END_ARRAY, PEEKED_END_OBJECT -> {
                    stackSize--
                    depth--
                }
                PEEKED_NAME -> stack[stackSize - 1] = DANGLING_NAME
                PEEKED_EOF -> return
            }
            peeked = PEEKED_NONE
        } while (depth > 0)
    }

    override fun close() {
        input.close()
    }

    private fun expect(expected: Int, label: String) {
        if (doPeek() != expected) {
            throw IllegalStateException("Expected $label but was ${peekToken()}")
        }
    }

    private fun doPeek(): Int {
        if (peeked != PEEKED_NONE) return peeked

        val scope = stack[stackSize - 1]
        when (scope) {
            EMPTY_ARRAY -> stack[stackSize - 1] = NONEMPTY_ARRAY
            NONEMPTY_ARRAY -> when (val c = nextNonWhitespace()) {
                ','.code -> Unit
                ']'.code -> return PEEKED_END_ARRAY.also { peeked = it }
                else -> throw IllegalStateException("Unterminated array (char=${c.toChar()})")
            }
            EMPTY_OBJECT, NONEMPTY_OBJECT -> {
                stack[stackSize - 1] = NONEMPTY_OBJECT
                if (scope == NONEMPTY_OBJECT) {
                    when (val c = nextNonWhitespace()) {
                        ','.code -> Unit
                        '}'.code -> return PEEKED_END_OBJECT.also { peeked = it }
                        else -> throw IllegalStateException("Unterminated object (char=${c.toChar()})")
                    }
                }
                return when (val c = nextNonWhitespace()) {
                    '"'.code -> {
                        peekedString = readQuotedString()
                        PEEKED_NAME.also { peeked = it }
                    }
                    '}'.code -> {
                        if (scope != EMPTY_OBJECT) throw IllegalStateException("Unexpected trailing comma before '}'")
                        PEEKED_END_OBJECT.also { peeked = it }
                    }
                    else -> throw IllegalStateException("Expected field name (char=${c.toChar()})")
                }
            }
            DANGLING_NAME -> {
                stack[stackSize - 1] = NONEMPTY_OBJECT
                val colon = nextNonWhitespace()
                if (colon != ':'.code) throw IllegalStateException("Expected ':' after property name")
            }
            EMPTY_DOCUMENT -> stack[stackSize - 1] = NONEMPTY_DOCUMENT
            NONEMPTY_DOCUMENT -> {
                val c = nextNonWhitespace()
                if (c != -1) throw IllegalStateException("Trailing content after JSON root")
                return PEEKED_EOF.also { peeked = it }
            }
        }

        val c = nextNonWhitespace()
        return when (c) {
            -1 -> PEEKED_EOF
            ']'.code -> {
                if (scope == EMPTY_ARRAY) PEEKED_END_ARRAY else throw IllegalStateException("Unexpected ']'")
            }
            '{'.code -> PEEKED_BEGIN_OBJECT
            '['.code -> PEEKED_BEGIN_ARRAY
            '"'.code -> {
                peekedString = readQuotedString()
                PEEKED_STRING
            }
            't'.code -> readLiteral("true", PEEKED_TRUE)
            'f'.code -> readLiteral("false", PEEKED_FALSE)
            'n'.code -> readLiteral("null", PEEKED_NULL)
            '-'.code, in '0'.code..'9'.code -> readNumber(c)
            else -> throw IllegalStateException("Unexpected JSON character '${c.toChar()}'")
        }.also { peeked = it }
    }

    private fun readLiteral(expected: String, resultToken: Int): Int {
        for (i in 1 until expected.length) {
            if (readChar() != expected[i].code) {
                throw IllegalStateException("Invalid JSON literal (expected $expected)")
            }
        }
        return resultToken
    }

    private fun readNumber(firstChar: Int): Int {
        val sb = StringBuilder(16)
        sb.append(firstChar.toChar())
        while (true) {
            val c = readChar()
            if (c == -1) break
            val ch = c.toChar()
            if (ch in '0'..'9' || ch == '.' || ch == 'e' || ch == 'E' || ch == '+' || ch == '-') {
                sb.append(ch)
            } else {
                pushedChar = c
                break
            }
        }
        peekedString = sb.toString()
        return PEEKED_NUMBER
    }

    private fun readQuotedString(): String {
        val sb = StringBuilder(32)
        while (true) {
            val c = readChar()
            when (c) {
                -1 -> throw IllegalStateException("Unterminated JSON string")
                '"'.code -> return sb.toString()
                '\\'.code -> sb.append(readEscapeCharacter())
                else -> sb.append(c.toChar())
            }
        }
    }

    private fun readEscapeCharacter(): Char = when (val esc = readChar()) {
        '"'.code -> '"'
        '\\'.code -> '\\'
        '/'.code -> '/'
        'b'.code -> '\b'
        'f'.code -> '\u000C'
        'n'.code -> '\n'
        'r'.code -> '\r'
        't'.code -> '\t'
        'u'.code -> {
            var code = 0
            repeat(4) {
                val h = readChar()
                val digit = when (h) {
                    in '0'.code..'9'.code -> h - '0'.code
                    in 'a'.code..'f'.code -> 10 + (h - 'a'.code)
                    in 'A'.code..'F'.code -> 10 + (h - 'A'.code)
                    else -> throw IllegalStateException("Invalid \\uXXXX escape")
                }
                code = (code shl 4) or digit
            }
            code.toChar()
        }
        else -> throw IllegalStateException("Invalid escape character '\\${esc.toChar()}'")
    }

    private fun nextNonWhitespace(): Int {
        while (true) {
            val c = readChar()
            if (c == -1 || (c != ' '.code && c != '\n'.code && c != '\r'.code && c != '\t'.code)) {
                return c
            }
        }
    }

    private fun readChar(): Int {
        val p = pushedChar
        if (p != -1) {
            pushedChar = -1
            return p
        }
        return input.read()
    }

    private fun pushScope(newScope: Int) {
        if (stackSize == stack.size) {
            stack = stack.copyOf(stack.size * 2)
        }
        stack[stackSize++] = newScope
    }

    private companion object {
        const val EMPTY_DOCUMENT = 0
        const val NONEMPTY_DOCUMENT = 1
        const val EMPTY_ARRAY = 2
        const val NONEMPTY_ARRAY = 3
        const val EMPTY_OBJECT = 4
        const val DANGLING_NAME = 5
        const val NONEMPTY_OBJECT = 6

        const val PEEKED_NONE = 0
        const val PEEKED_BEGIN_OBJECT = 1
        const val PEEKED_END_OBJECT = 2
        const val PEEKED_BEGIN_ARRAY = 3
        const val PEEKED_END_ARRAY = 4
        const val PEEKED_NAME = 5
        const val PEEKED_STRING = 6
        const val PEEKED_NUMBER = 7
        const val PEEKED_TRUE = 8
        const val PEEKED_FALSE = 9
        const val PEEKED_NULL = 10
        const val PEEKED_EOF = 11
    }
}
