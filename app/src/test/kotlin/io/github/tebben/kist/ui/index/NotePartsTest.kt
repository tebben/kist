package io.github.tebben.kist.ui.index

import org.junit.Assert.assertEquals
import org.junit.Test

class NotePartsTest {

    private val long = "This is the first sentence. It goes on for a good while after that, well past a title."

    @Test
    fun `parts put together are the note as written`() {
        listOf("Title", "Title\nrest", "Title\n\n\nrest\n\nmore", "Title\n  - indented\nrest", long, "$long\n\nrest", "x".repeat(80) + "\n\nrest").forEach { note ->
            val parts = noteParts(note)
            assertEquals(note, parts.title.orEmpty() + parts.gap + parts.body)
            assertEquals(note, parts.rejoin(parts.title.orEmpty(), parts.body))
        }
    }

    @Test
    fun `empty lines under the title are counted`() {
        assertEquals(0, noteParts("Title\nrest").blankLines)
        assertEquals(2, noteParts("Title\n\n\nrest").blankLines)
        assertEquals(1, noteParts("Title\r\n\r\nrest").blankLines)
        assertEquals(0, noteParts(long).blankLines)
    }

    @Test
    fun `an edit keeps the space between title and note`() {
        val parts = noteParts("Title\n\nrest")
        assertEquals("New\n\nrest", parts.rejoin("New", "rest"))
        assertEquals("Title\n\none\n\ntwo", parts.rejoin("Title", "one\n\ntwo\n"))
        assertEquals("rest", parts.rejoin("", "rest"))
        assertEquals("Title", parts.rejoin("Title", ""))
    }

    @Test
    fun `a sentence stays on its line until it becomes another title`() {
        val parts = noteParts(long)
        assertEquals("This is the first sentence. Short now.", parts.rejoin(parts.title!!, "Short now."))
        assertEquals("New title\n" + parts.body, parts.rejoin("New title", parts.body))
        assertEquals("New\nnote", NoteParts(null, "").rejoin("New", "note"))
    }
}
