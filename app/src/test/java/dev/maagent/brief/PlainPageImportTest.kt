package dev.maagent.brief

import java.io.ByteArrayInputStream
import java.util.concurrent.CancellationException
import org.junit.Assert.*
import org.junit.Test

class PlainPageImportTest {
    private fun read(value: String) = PlainPageImport.read(value.byteInputStream())

    @Test fun preservesArabicAndStripsInvisibleControlsWithoutInterpretingContent() {
        assertEquals("مثال عربي\nhttps://example.org", read("\uFEFFمثال عربي\r\nhttps://exam\u202Eple.org"))
        assertEquals("<script>alert(1)</script>", read("<script>alert(1)</script>"))
    }

    @Test fun rejectsOversizedBinaryEmptyAndMalformedDocuments() {
        assertNull(read("x".repeat(TextBrief.MAX_INPUT + 1)))
        assertNull(read("𐍈".repeat(PlainPageImport.MAX_BYTES / 4 + 5)))
        assertNull(read("  "))
        assertNull(read("hello\u0000there"))
        assertNull(PlainPageImport.read(ByteArrayInputStream(byteArrayOf(0xC0.toByte(), 0x80.toByte()))))
    }

    @Test(expected = CancellationException::class)
    fun cancellationStopsBeforeReadingProviderContent() {
        PlainPageImport.read("data".byteInputStream()) { true }
    }
}
