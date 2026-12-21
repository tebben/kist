package io.github.tebben.kist.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class NoteKindTest {
    @Test
    fun listsLinksAndPlainNotes() {
        assertEquals(NoteKind.Checklist(3, 0), noteKindOf("Packing\n- rain shell\n- merino\n- charger"))
        assertEquals(NoteKind.Checklist(3, 1), noteKindOf("- [x] milk\n- [ ] eggs\n1. bread"))
        assertEquals(NoteKind.Link("YOUTUBE"), noteKindOf("watch later https://www.youtube.com/watch?v=abc"))
        assertEquals(NoteKind.Link("BBC"), noteKindOf("https://www.bbc.co.uk/news/1"))
        assertEquals(NoteKind.Plain, noteKindOf("Call Marieke about Sunday dinner"))
        assertEquals(NoteKind.Plain, noteKindOf("- just one dash line"))
        assertEquals(
            NoteKind.Plain,
            noteKindOf("Long thoughts about the design review that mention https://example.com somewhere in the middle of it")
        )
    }
}
