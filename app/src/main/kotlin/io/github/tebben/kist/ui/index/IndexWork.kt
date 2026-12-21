package io.github.tebben.kist.ui.index

import androidx.compose.runtime.compositionLocalOf
import io.github.tebben.kist.core.model.EnrichmentStage
import io.github.tebben.kist.core.model.EnrichmentStatus
import io.github.tebben.kist.core.model.MemoryKind
import io.github.tebben.kist.core.model.MemoryRecord

/** What Kist is doing with one memory right now. */
internal enum class MemoryWork {
    /** Waiting for or running the first read: OCR or file text, type, dates, search vectors. */
    READING,

    /** The local AI is writing its caption or summary, tags and Space. */
    SUMMARISING
}

/**
 * Memories being worked on now, by id ([io.github.tebben.kist.core.data.KistRepository.inProgress]). Every list and
 * the memory page read it, so a memory shows its work wherever it appears, whoever started that work.
 */
internal val LocalMemoryWork = compositionLocalOf<Map<Long, EnrichmentStage>> { emptyMap() }

/**
 * The work under way on [record]: the live pass when one runs, else a first read that has not happened yet. The
 * stored status alone cannot say this, since it changes only once the first read is done, and never for the AI pass.
 */
internal fun memoryWork(record: MemoryRecord, inProgress: Map<Long, EnrichmentStage>): MemoryWork? = when {
    inProgress[record.raw.id] == EnrichmentStage.AI -> MemoryWork.SUMMARISING
    inProgress[record.raw.id] == EnrichmentStage.INDEX -> MemoryWork.READING
    record.derived.status == EnrichmentStatus.PENDING -> MemoryWork.READING
    else -> null
}

/** The few words a row or the memory page shows beside the working rule. */
internal fun workWords(work: MemoryWork, record: MemoryRecord): String = when (work) {
    MemoryWork.READING -> when {
        record.raw.kind == MemoryKind.FILE -> "Reading the file"
        record.raw.mediaRelPath != null -> "Reading the photo"
        else -> "Indexing"
    }
    MemoryWork.SUMMARISING -> if (record.raw.mediaRelPath != null && record.raw.kind != MemoryKind.FILE) "Describing" else "Summarising"
}
