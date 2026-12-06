package dev.maagent.history

import org.junit.Assert.*
import org.junit.Test

class ArchivePolicyTest {
    @Test fun archiveRoundTripsArabicEnglishAndExactOutcome() {
        val note = ArchivedTurn("ملاحظة: قراءة كتاب 📝\nواي فاي", ArchiveOutcome.Completed, 500L)
        val dispatch = ArchivedTurn("wifi", ArchiveOutcome.SettingsHandedOff, 600L)
        val items = listOf(dispatch, note)
        assertEquals(items, ArchivePolicy.decode(ArchivePolicy.encode(items)))
        assertFalse(note.toString().contains("كتاب"))
    }

    @Test fun retentionIsBoundedAndKeepsNewestFirst() {
        var archive = emptyList<ArchivedTurn>()
        for (time in 1L..40L) {
            archive = ArchivePolicy.append(archive, ArchivedTurn("wifi", ArchiveOutcome.Completed, time))
        }
        assertEquals(ArchivePolicy.MAX_ENTRIES, archive.size)
        assertEquals((40L downTo (41L - ArchivePolicy.MAX_ENTRIES)).toList(), archive.map { it.savedAtMillis })
    }

    @Test fun onlyVisibleCommandTextAndWellFormedUnicodeIsRetained() {
        assertEquals("اكتب\nملاحظة", ArchivePolicy.commandForDisplay(" اكتب\r\n\u202Eملاحظة\u2066 "))
        assertNull(ArchivePolicy.commandForDisplay("\u202e\u0000"))
        assertNull(ArchivePolicy.commandForDisplay("\uD83D"))
        assertNull(ArchivePolicy.commandForDisplay("x".repeat(3000)))
    }

    @Test fun malformedUnknownAndTrailingDataFailClosed() {
        val encoded = ArchivePolicy.encode(listOf(ArchivedTurn("wifi", ArchiveOutcome.Stopped, 1L)))
        assertTrue(runCatching { ArchivePolicy.decode(encoded.copyOf().apply { this[0] = 126 }) }.isFailure)
        assertTrue(runCatching { ArchivePolicy.decode(encoded.copyOf().apply { this[1] = 126 }) }.isFailure)
        assertTrue(runCatching { ArchivePolicy.decode(encoded.copyOf(encoded.size - 1)) }.isFailure)
        assertTrue(runCatching { ArchivePolicy.decode(encoded + 0.toByte()) }.isFailure)
        assertTrue(runCatching { ArchivePolicy.encode(listOf(ArchivedTurn("secret", ArchiveOutcome.Stopped, 0L))) }.isFailure)
    }
}
