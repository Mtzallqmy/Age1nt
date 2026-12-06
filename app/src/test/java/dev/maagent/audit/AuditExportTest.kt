package dev.maagent.audit

import dev.maagent.data.Event
import org.junit.Assert.*
import org.junit.Test

class AuditExportTest {
    @Test fun containsOnlyCanonicalEnumsAndUtcDay() {
        val events = listOf(Event(987, 86_401_234, "NOTE", "DONE"), Event(12, 0, "=CMD()", "FAILED"),
            Event(23, 0, "WIFI", "private"), Event(34, Long.MAX_VALUE, "FOCUS", "DONE"))
        assertEquals("utc_day,operation,outcome\n1970-01-02,NOTE,DONE\n", AuditExport.encode(events).decodeToString())
    }
    @Test fun boundsTheExportToDashboardRetentionWindow() {
        val full = List(95) { Event(it.toLong(), 0, "FOCUS", "DONE") }
        assertEquals(21, AuditExport.encode(full).decodeToString().trim().lines().size)
    }
}
