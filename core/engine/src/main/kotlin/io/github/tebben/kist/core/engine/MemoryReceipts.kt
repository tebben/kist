package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.MediaType
import io.github.tebben.kist.core.model.MemoryRecord

/** One receipt of a memory. [text] is what was read from it, `null` when nothing was. */
data class ReceiptText(val record: MemoryRecord, val text: String?, val sha256: String?)

/** The receipts inside a memory: one for a single file, any number when it holds several (ADR 0030). */
object MemoryReceipts {

    /**
     * Every receipt of [record] once. With several files these are the ones that were read as a receipt, or the first
     * readable one when the user says it is a receipt and Kist recognised none.
     */
    fun of(record: MemoryRecord): List<ReceiptText> {
        if (record.files.size < 2) return listOf(ReceiptText(record, record.derived.ocrText, record.derived.mediaSha256))
        val read = record.files.filter { !it.reading?.ocrText.isNullOrBlank() }
        val receipts = read.filter { it.reading?.mediaType == MediaType.RECEIPT }.ifEmpty { read.take(1) }
        return distinct(receipts.map { ReceiptText(record, it.reading?.ocrText, it.reading?.sha256) })
    }

    /** [receipts] without second copies of the same file or purchase; the first of each stays. What a sum adds up. */
    fun distinct(receipts: List<ReceiptText>): List<ReceiptText> {
        val files = mutableSetOf<String>()
        val seen = mutableListOf<ReceiptIdentity>()
        return receipts.filter { receipt ->
            val isNewFile = receipt.sha256?.let(files::add) ?: true
            val identity = identityOf(receipt)
            val isNew = isNewFile && (identity == null || seen.none { it.matches(identity) })
            if (isNew && identity != null) seen += identity
            isNew
        }
    }

    fun identityOf(receipt: ReceiptText): ReceiptIdentity? =
        ReceiptIdentity.of(receipt.text, receipt.record.raw.capturedDate)

    /**
     * `structured_facts` of a receipt memory, or `null` when nothing was read. Several receipts are named together
     * with their sum: `Albert Heijn + Jumbo · 2 receipts · € 45,00 · 2026-12-22`.
     */
    fun structuredFacts(record: MemoryRecord): String? {
        val texts = of(record).mapNotNull { it.text?.takeIf(String::isNotBlank) }
        if (texts.isEmpty()) return null
        val date = record.raw.capturedDate
        if (texts.size == 1) return ReceiptFactExtractor.buildReceiptStructuredFacts(texts.first(), date)
        val facts = texts.map(ReceiptFactExtractor::extract)
        val stores = facts.mapNotNull { it.storeName }.distinct()
        val storeLabel = if (stores.size > MAX_STORES) {
            stores.take(MAX_STORES).joinToString(" + ") + " + ${stores.size - MAX_STORES} more"
        } else {
            stores.joinToString(" + ")
        }
        val currency = facts.firstNotNullOfOrNull { it.currency }
        val sums = facts.filter { it.totalCents != null }
            .groupBy { it.currency ?: currency }
            .map { (unit, rows) -> ReceiptFactExtractor.formatCurrencyAmount(rows.sumOf { it.totalCents ?: 0L }, unit) }
        val lastDate = facts.mapNotNull { it.isoDate }.maxOrNull() ?: date
        return listOfNotNull(
            storeLabel.ifEmpty { null },
            "${texts.size} receipts",
            sums.joinToString(" + ").ifEmpty { null },
            lastDate
        ).joinToString(" · ")
    }

    private const val MAX_STORES = 3
}
