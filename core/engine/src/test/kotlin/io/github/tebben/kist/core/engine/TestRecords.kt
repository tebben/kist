package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.DerivedEnrichment
import io.github.tebben.kist.core.model.EnrichmentStatus
import io.github.tebben.kist.core.model.EventDate
import io.github.tebben.kist.core.model.MediaType
import io.github.tebben.kist.core.model.MemoryKind
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.core.model.RawMemory
import io.github.tebben.kist.core.model.Space

/** A memory as the repository would return it, saved on [saved] at noon. */
internal fun testRecord(
    id: Long,
    text: String,
    ocr: String? = null,
    kind: MemoryKind = MemoryKind.FACT,
    type: MediaType? = null,
    saved: String = "2026-12-17",
    sha256: String? = null,
    eventDates: List<EventDate> = EventDateExtractor.extract(listOfNotNull(text, ocr).joinToString("\n"))
) = MemoryRecord(
    raw = RawMemory(id, "MEM·%03d".format(id), kind, text, null, "${saved}T12:00:00", saved, "12:00", null),
    derived = DerivedEnrichment(
        memoryId = id,
        spaceId = 1L,
        ocrText = ocr,
        summary = null,
        structuredFacts = null,
        tags = emptyList(),
        pipelineVersion = 1,
        modelId = "test",
        status = EnrichmentStatus.OCR_INDEXED,
        mediaType = type,
        mediaSha256 = sha256,
        eventDates = eventDates
    ),
    space = Space(1L, "INBOX", "Inbox", colorHex = 0xFF62605AL)
)
