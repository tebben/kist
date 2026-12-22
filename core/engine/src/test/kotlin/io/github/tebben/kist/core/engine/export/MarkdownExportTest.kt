package io.github.tebben.kist.core.engine.export

import io.github.tebben.kist.core.model.DerivedEnrichment
import io.github.tebben.kist.core.model.EnrichmentStatus
import io.github.tebben.kist.core.model.EventDate
import io.github.tebben.kist.core.model.MediaType
import io.github.tebben.kist.core.model.MemoryFile
import io.github.tebben.kist.core.model.MemoryKind
import io.github.tebben.kist.core.model.MemoryLocation
import io.github.tebben.kist.core.model.MemoryPlace
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.core.model.RawMemory
import io.github.tebben.kist.core.model.Space
import io.github.tebben.kist.core.model.UserEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class MarkdownExportTest {

    private val today = LocalDate.of(2026, 12, 19)
    private val space = Space(id = 1, code = "HOME", name = "Home & Gear", colorHex = 0xFFE84C1E)

    private fun record(
        id: Long = 7,
        text: String = "Lidl bonnetje\nartisjokharten",
        kind: MemoryKind = MemoryKind.FACT,
        media: String? = null,
        date: String = "2026-12-19",
        time: String = "14:30",
        raw: (RawMemory) -> RawMemory = { it },
        derived: (DerivedEnrichment) -> DerivedEnrichment = { it },
        location: MemoryLocation? = null,
        place: MemoryPlace? = null
    ) = MemoryRecord(
        raw = raw(
            RawMemory(
                id = id, code = "MEM·${id.toString().padStart(3, '0')}", kind = kind, rawText = text, mediaRelPath = media,
                capturedAtIso = "${date}T$time:00", capturedDate = date, capturedTime = time, exifLocation = null
            )
        ),
        derived = derived(
            DerivedEnrichment(
                memoryId = id, spaceId = 1, ocrText = null, summary = null, structuredFacts = null, tags = emptyList(),
                pipelineVersion = 1, modelId = "stub", status = EnrichmentStatus.INDEXED
            )
        ),
        space = space,
        location = location,
        place = place
    )

    @Test
    fun `note is filed by year and month with a readable slug`() {
        val entry = MarkdownExport.entries(listOf(record()), today).single()
        assertEquals(listOf("2026", "12"), entry.folder)
        assertEquals("2026-12-19-1430-lidl-bonnetje.md", entry.noteName)
        assertEquals("2026/12/2026-12-19-1430-lidl-bonnetje.md", entry.notePath)
        assertTrue(entry.markdown.startsWith("---\nkist: \"MEM·007\"\ndate: 2026-12-19\ntime: \"14:30\"\n"))
        assertTrue(entry.markdown.endsWith("---\n\nLidl bonnetje\nartisjokharten\n"))
        assertTrue(entry.markdown.contains("kind: note\n"))
        assertTrue(entry.markdown.contains("space: \"Home & Gear\"\n"))
        assertEquals(null, entry.media.singleOrNull()?.name)
    }

    @Test
    fun `slug drops accents, punctuation and markdown`() {
        assertEquals("cafe-olstubn-2x", MarkdownExport.slug("Café Ölstüb’n — 2x!"))
        val entry = MarkdownExport.entries(listOf(record(text = "## **Recept**: pasta\n- 200 g")), today).single()
        assertEquals("2026-12-19-1430-recept-pasta.md", entry.noteName)
    }

    @Test
    fun `same minute and title get a numbered name`() {
        val names = MarkdownExport.entries(listOf(record(id = 1, text = "Idee"), record(id = 2, text = "Idee")), today)
            .map { it.noteName }
        assertEquals(listOf("2026-12-19-1430-idee.md", "2026-12-19-1430-idee-2.md"), names)
    }

    @Test
    fun `moved memory is filed under the user's day and keeps the saved day`() {
        val entry = MarkdownExport.entries(
            listOf(record(date = "2025-07-04", time = "09:15", raw = { it.copy(originalDate = "2026-12-19", originalTime = "14:30") })),
            today
        ).single()
        assertEquals(listOf("2025", "07"), entry.folder)
        assertTrue(entry.markdown.contains("date: 2025-07-04\n"))
        assertTrue(entry.markdown.contains("saved: \"2026-12-19 14:30\"\n"))
    }

    @Test
    fun `photo is copied next to the note and embedded, placeholder text is dropped`() {
        val entry = MarkdownExport.entries(
            listOf(record(text = "Captured image", kind = MemoryKind.IMAGE, media = "media/abc.jpg", derived = { it.copy(mediaType = MediaType.PHOTO) })),
            today
        ).single()
        assertEquals("2026-12-19-1430-photo.jpg", entry.media.singleOrNull()?.name)
        assertTrue(entry.markdown.contains("type: photo\n"))
        assertTrue(entry.markdown.contains("file: \"2026-12-19-1430-photo.jpg\"\n"))
        assertTrue(entry.markdown.endsWith("---\n\n![Photo](2026-12-19-1430-photo.jpg)\n"))
        assertFalse(entry.markdown.contains("Captured image"))
    }

    @Test
    fun `file keeps its original name in the link text`() {
        val entry = MarkdownExport.entries(
            listOf(record(text = "Saved file", kind = MemoryKind.FILE, media = "media/x.pdf", raw = { it.copy(mediaName = "factuur-2026-1234.pdf") })),
            today
        ).single()
        assertEquals("2026-12-19-1430-factuur-2026-1234.pdf", entry.media.singleOrNull()?.name)
        assertTrue(entry.markdown.contains("file_name: \"factuur-2026-1234.pdf\"\n"))
        assertTrue(entry.markdown.endsWith("[factuur-2026-1234.pdf](2026-12-19-1430-factuur-2026-1234.pdf)\n"))
    }

    @Test
    fun `several files are numbered, all shown in the note, and a missing one is counted`() {
        val files = listOf("a.jpg" to MemoryKind.IMAGE, "gone.jpg" to MemoryKind.IMAGE, "bon.pdf" to MemoryKind.FILE)
            .mapIndexed { i, (name, kind) -> MemoryFile(i + 1L, i, kind, "media/$name", name) }
        val entry = MarkdownExport.entries(
            listOf(record(text = "Strand", kind = MemoryKind.IMAGE, media = "media/a.jpg").copy(files = files)),
            today,
            mediaExists = { it.name != "gone.jpg" }
        ).single()
        assertEquals(listOf("2026-12-19-1430-strand_1.jpg", "2026-12-19-1430-strand_3.pdf"), entry.media.map { it.name })
        assertTrue(entry.markdown.contains("file_names: [\"a.jpg\", \"gone.jpg\", \"bon.pdf\"]\n"))
        assertTrue(entry.markdown.contains("files: [\"2026-12-19-1430-strand_1.jpg\", \"2026-12-19-1430-strand_3.pdf\"]\nfiles_missing: 1\n"))
        assertTrue(entry.markdown.endsWith("Strand\n\n![Strand](2026-12-19-1430-strand_1.jpg)\n\n[bon.pdf](2026-12-19-1430-strand_3.pdf)\n"))
    }

    @Test
    fun `missing vault file is noted instead of linked`() {
        val entry = MarkdownExport.entries(
            listOf(record(kind = MemoryKind.IMAGE, media = "media/gone.jpg")),
            today,
            mediaExists = { false }
        ).single()
        assertEquals(null, entry.media.singleOrNull()?.name)
        assertTrue(entry.markdown.contains("file_missing: true\n"))
    }

    @Test
    fun `edits, tags, place, coordinates and AI extras go in the front matter`() {
        val entry = MarkdownExport.entries(
            listOf(
                record(
                    text = "nieuw",
                    raw = { it.copy(editedText = "Nieuwe \"tekst\"\nregel 2", editedAtIso = "2026-12-20T08:05:00") },
                    derived = { it.copy(tags = listOf("#receipt", "lidl", "#receipt"), summary = "Groceries at Lidl.", structuredFacts = "Lidl · 23,45 EUR") },
                    location = MemoryLocation(51.0543, 3.7174),
                    place = MemoryPlace(offlineLabel = "Gent, BE", knownPlaceId = 3, knownPlaceName = "Home")
                )
            ),
            today
        ).single()
        val md = entry.markdown
        assertTrue(md.contains("place: \"Home\"\n"))
        assertTrue(md.contains("latitude: 51.054300\nlongitude: 3.717400\n"))
        assertTrue(md.contains("tags: [\"receipt\", \"lidl\"]\n"))
        assertTrue(md.contains("edited: \"2026-12-20 08:05\"\n"))
        assertTrue(md.contains("original_text: \"nieuw\"\n"))
        assertTrue(md.contains("ai_summary: \"Groceries at Lidl.\"\n"))
        assertTrue(md.contains("receipt: \"Lidl · 23,45 EUR\"\n"))
        assertTrue(md.endsWith("\nNieuwe \"tekst\"\nregel 2\n"))
        assertEquals("2026-12-19-1430-nieuwe-tekst.md", entry.noteName)
    }

    @Test
    fun `user event fix wins and not-an-event is kept`() {
        val set = MarkdownExport.entries(
            listOf(record(raw = { it.copy(userEvent = UserEvent(EventDate(LocalDate.of(2027, 1, 9), LocalTime.of(10, 30)))) })),
            today
        ).single().markdown
        assertTrue(set.contains("event: \"2027-01-09T10:30\"\nevent_set_by_you: true\n"))

        val none = MarkdownExport.entries(
            listOf(record(text = "Concert 2027-02-01 20:00", raw = { it.copy(userEvent = UserEvent(null)) })),
            today
        ).single().markdown
        assertTrue(none.contains("event: none\nevent_set_by_you: true\n"))
    }

    @Test
    fun `index lists memories by month with relative links`() {
        val entries = MarkdownExport.entries(
            listOf(record(id = 2, text = "Nieuw [idee]"), record(id = 1, text = "Oud", date = "2026-11-02", time = "08:00")),
            today
        )
        val index = MarkdownExport.index(entries, "2026-12-19 19:42", mediaCount = 0)
        assertTrue(index.startsWith("# Kist export\n\nExported 2026-12-19 19:42 · 2 memories · 0 files."))
        assertTrue(index.contains("\n## 2026-12\n\n- 2026-12-19 14:30 · [Nieuw \\[idee\\]](2026/12/2026-12-19-1430-nieuw-idee.md)\n"))
        assertTrue(index.contains("\n## 2026-11\n\n- 2026-11-02 08:00 · [Oud](2026/11/2026-11-02-0800-oud.md)\n"))
    }

    @Test
    fun `yaml strings escape quotes, backslashes and control characters`() {
        val md = MarkdownExport.frontMatter(
            record(derived = { it.copy(summary = "a \\ b \"c\"\td") }), media = emptyList(), today = today
        )
        assertTrue(md.contains("ai_summary: \"a \\\\ b \\\"c\\\"\\td\"\n"))
    }

    @Test
    fun `linked notes point at each other by relative path`() {
        val records = listOf(
            record(id = 3, text = "Warranty"),
            record(id = 2, text = "Dishwasher [AEG]", date = "2025-03-14"),
            record(id = 1, text = "Manual")
        )
        val entries = MarkdownExport.entries(records, today, mapOf(3L to listOf(1L, 2L, 99L), 2L to listOf(3L), 1L to listOf(3L)))
        val (warranty, receipt, manual) = entries.map { it.markdown }
        assertTrue(warranty.contains("linked: [\"MEM·001\", \"MEM·002\"]\n"))
        assertTrue(
            warranty,
            warranty.endsWith(
                "\nWarranty\n\n## Linked\n\n- [Manual](2026-12-19-1430-manual.md)\n" +
                    "- [Dishwasher \\[AEG\\]](../../2025/03/2025-03-14-1430-dishwasher-aeg.md)\n"
            )
        )
        assertTrue(receipt.endsWith("- [Warranty](../../2026/12/2026-12-19-1430-warranty.md)\n"))
        assertTrue(manual.endsWith("- [Warranty](2026-12-19-1430-warranty.md)\n"))
        assertFalse(MarkdownExport.entries(records, today).any { it.markdown.contains("inked") })
    }
}
