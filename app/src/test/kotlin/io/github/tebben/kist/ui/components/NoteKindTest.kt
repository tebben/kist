package io.github.tebben.kist.ui.components

import java.time.LocalDate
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

    @Test
    fun slotStampAddsOnlyWhatTheDayBarLacks() {
        val today = LocalDate.parse("2026-12-19") // Saturday
        assertEquals("12:18", compactSlotStamp("2026-12-19", "12:18", today))
        assertEquals("08:10", compactSlotStamp("2026-12-18", "08:10", today))
        assertEquals("MON 09:00", compactSlotStamp("2026-12-14", "09:00", today))
        assertEquals("TUE 17:30", compactSlotStamp("2026-12-08", "17:30", today))
        assertEquals("29 OCT", compactSlotStamp("2026-10-29", "10:00", today))
        assertEquals("2 NOV 2025", compactSlotStamp("2025-11-02", "10:00", today))
    }
}
