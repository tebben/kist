package io.github.tebben.kist.core.engine

import java.time.LocalDate

/**
 * Reads the creation date a PDF stores about itself, from raw bytes decoded as ISO-8859-1 (the Info dictionary's
 * `/CreationDate (D:20250314101500+01'00')`, its hex form `<FEFF0044003A...>` / `<443A...>`, or XMP
 * `xmp:CreateDate`). Metadata inside compressed object streams is not found; that is fine for a suggestion.
 */
object PdfDates {

    /** How much of the start and the end of a file to scan; the Info dictionary sits near the trailer. */
    const val SCAN_BYTES = 64 * 1024

    private val literal = Regex("""/CreationDate\s*\(\s*(?:D:)?(\d{4})(\d{2})(\d{2})""")
    private val hex = Regex("""/CreationDate\s*<([0-9A-Fa-f\s]+)>""")
    private val xmp = Regex("""xmp:CreateDate\s*(?:>|=\s*["'])\s*(\d{4})-(\d{2})-(\d{2})""")
    private val decoded = Regex("""^(?:D:)?(\d{4})(\d{2})(\d{2})""")

    fun creationDate(raw: String): LocalDate? {
        literal.find(raw)?.let { m -> return date(m.groupValues[1], m.groupValues[2], m.groupValues[3]) }
        hex.find(raw)?.let { m ->
            decodeHex(m.groupValues[1])?.let { text ->
                decoded.find(text)?.let { d -> return date(d.groupValues[1], d.groupValues[2], d.groupValues[3]) }
            }
        }
        xmp.find(raw)?.let { m -> return date(m.groupValues[1], m.groupValues[2], m.groupValues[3]) }
        return null
    }

    /** PDF hex string to text: UTF-16BE behind a `FEFF` byte-order mark, otherwise one byte per character. */
    private fun decodeHex(hexDigits: String): String? {
        val clean = hexDigits.filterNot(Char::isWhitespace)
        if (clean.length < 2) return null
        val bytes = clean.chunked(2).mapNotNull { it.padEnd(2, '0').toIntOrNull(16)?.toByte() }.toByteArray()
        return if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        } else {
            String(bytes, Charsets.ISO_8859_1)
        }
    }

    private fun date(y: String, m: String, d: String): LocalDate? =
        runCatching { LocalDate.of(y.toInt(), m.toInt(), d.toInt()) }.getOrNull()?.takeIf { it.year >= 1990 }
}
