package io.github.tebben.kist.core.data

import io.github.tebben.kist.core.model.DerivedEnrichment
import io.github.tebben.kist.core.model.EnrichmentStatus
import io.github.tebben.kist.core.model.MemoryKind
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.core.model.RawMemory
import io.github.tebben.kist.core.model.Space
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.time.LocalDate

class MarkdownVaultExporterTest {

    @get:Rule val tmp = TemporaryFolder()

    private val space = Space(id = 1, code = "INBOX", name = "Inbox", colorHex = 0xFF888888)

    private fun record(id: Long, text: String, kind: MemoryKind, media: String?, date: String) = MemoryRecord(
        raw = RawMemory(
            id = id, code = "MEM·$id", kind = kind, rawText = text, mediaRelPath = media,
            capturedAtIso = "${date}T10:00:00", capturedDate = date, capturedTime = "10:00", exifLocation = null
        ),
        derived = DerivedEnrichment(
            memoryId = id, spaceId = 1, ocrText = null, summary = null, structuredFacts = null, tags = emptyList(),
            pipelineVersion = 1, modelId = "stub", status = EnrichmentStatus.INDEXED
        ),
        space = space
    )

    @Test
    fun `writes notes, media next to them and an index`() = runBlocking {
        val vault = tmp.newFolder("vault")
        File(vault, "media").mkdirs()
        val photoBytes = ByteArray(3000) { it.toByte() }
        File(vault, "media/p.jpg").writeBytes(photoBytes)
        val records = listOf(
            record(3, "Fiets slot code", MemoryKind.FACT, null, "2026-12-19"),
            record(2, "Captured image", MemoryKind.IMAGE, "media/p.jpg", "2026-12-18"),
            record(1, "Oude scan", MemoryKind.IMAGE, "media/gone.jpg", "2025-03-01")
        )
        val exporter = MarkdownVaultExporter({ records }, { rel -> rel?.let { File(vault, it) }?.takeIf { it.exists() } })
        val out = tmp.newFolder("out")
        val progress = mutableListOf<Pair<Int, Int>>()

        val result = exporter.export(FileExportFolder(out), "Kist export 2026-12-19 1942", "2026-12-19 19:42", LocalDate.of(2026, 12, 19)) { d, t ->
            progress += d to t
        }

        val root = File(out, "Kist export 2026-12-19 1942")
        assertEquals(3, result.memoryCount)
        assertEquals(1, result.mediaCount)
        assertEquals(1, result.missingMediaCount)
        assertTrue(File(root, "2026/12/2026-12-19-1000-fiets-slot-code.md").readText().endsWith("\nFiets slot code\n"))
        assertArrayEquals(photoBytes, File(root, "2026/12/2026-12-18-1000-photo.jpg").readBytes())
        assertTrue(File(root, "2026/12/2026-12-18-1000-photo.md").readText().contains("![Photo](2026-12-18-1000-photo.jpg)"))
        assertTrue(File(root, "2025/03/2025-03-01-1000-oude-scan.md").readText().contains("file_missing: true"))
        assertTrue(File(root, "index.md").readText().contains("[Fiets slot code](2026/12/2026-12-19-1000-fiets-slot-code.md)"))
        assertEquals(listOf(0 to 3, 1 to 3, 2 to 3, 3 to 3), progress)
    }

    @Test
    fun `a failed write removes the half-written export folder`() = runBlocking {
        val out = tmp.newFolder("out")
        val records = (1L..3L).map { record(it, "Note $it", MemoryKind.FACT, null, "2026-12-19") }
        var writes = 0
        val flaky = object : ExportFolder {
            val real = FileExportFolder(out)
            fun wrap(f: ExportFolder): ExportFolder = object : ExportFolder {
                override fun folder(name: String) = wrap(f.folder(name))
                override fun openFile(name: String, mimeType: String): OutputStream {
                    if (++writes == 2) throw IOException("disk full")
                    return f.openFile(name, mimeType)
                }
                override fun deleteQuietly() = f.deleteQuietly()
            }
            override fun folder(name: String) = wrap(real.folder(name))
            override fun openFile(name: String, mimeType: String) = real.openFile(name, mimeType)
            override fun deleteQuietly() = real.deleteQuietly()
        }
        try {
            MarkdownVaultExporter({ records }, { null }).export(flaky, "export", "now", LocalDate.of(2026, 12, 19))
            fail("expected the write to fail")
        } catch (e: IOException) {
            assertEquals("disk full", e.message)
        }
        assertFalse(File(out, "export").exists())
    }
}
