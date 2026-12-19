package io.github.tebben.kist.core.model

import java.time.LocalDate

/** Where a [DateSuggestion] came from; the order is the default ranking (most trusted first). */
enum class DateSource(val label: String) {
    /** A date on a labelled line of the text: `Factuurdatum`, `Datum`, `Invoice date`, ... */
    LABELLED("IN TEXT"),

    /** A date in the original file name, e.g. `factuur-2025-03-14.pdf` or `IMG_20250314_101500.jpg`. */
    FILE_NAME("FILE NAME"),

    /** Any other date in the note, OCR or PDF text. */
    TEXT("IN TEXT"),

    /** The `CreationDate` a PDF stores about itself. */
    PDF_CREATED("PDF CREATED"),

    /** The file's last-modified date as reported by the app it was shared from. */
    FILE_MODIFIED("FILE DATE")
}

/**
 * A date the user may move a memory to, offered in the Inspector's DATE picker.
 *
 * [label] names what was found (`FACTUURDATUM`, `FILE NAME`, ...). [alternate] is the other reading of an
 * ambiguous numeric date such as `02-01-2026` (2 January day-first, 1 February month-first): [date] is the reading
 * Kist believes, the alternate is offered beside it so a wrong guess is one tap away.
 */
data class DateSuggestion(
    val date: LocalDate,
    val source: DateSource,
    val label: String = source.label,
    val alternate: LocalDate? = null
)
