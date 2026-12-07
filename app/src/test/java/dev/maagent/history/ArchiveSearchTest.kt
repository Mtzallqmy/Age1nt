package dev.maagent.history

import org.junit.Assert.*
import org.junit.Test

class ArchiveSearchTest {
    @Test fun matchesArabicAndEnglishLocallyAndPreservesSources() {
        val older = ArchivedTurn("تركيز: 15", ArchiveOutcome.Completed, 1)
        val newer = ArchivedTurn("focus: 30", ArchiveOutcome.Completed, 2)
        val note = ArchivedTurn("note: project", ArchiveOutcome.Completed, 3)
        val entries = listOf(note, newer, older)
        assertEquals(listOf(newer, older), ArchiveSearch.find(entries, "تَرْكِيز"))
        assertEquals(listOf(older, newer), ArchiveSearch.find(entries, "timer 15"))
        assertEquals(listOf(note), ArchiveSearch.find(entries, "ملاحظة"))
        assertTrue(ArchiveSearch.find(entries, "unrelated").isEmpty())
        assertEquals(entries, ArchiveSearch.find(entries, ""))
    }
}
