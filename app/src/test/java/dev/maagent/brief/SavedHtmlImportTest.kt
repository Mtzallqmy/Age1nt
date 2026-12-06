package dev.maagent.brief

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.util.Locale
import java.util.concurrent.CancellationException

class SavedHtmlImportTest {
    private fun read(value: String) = SavedHtmlImport.read(value.byteInputStream())

    @Test fun extractsArabicAndEnglishArticleTextOffline() {
        val html = """<!DOCTYPE html><html><head><title>Private metadata</title></head>
            <body><main><h1>المقال</h1><p>كانت <strong>القراءة</strong> ممتعة&nbsp;&amp; مفيدة.</p>
            <p>Public &#x1F4DA; article from <a href="https://example.net/secret">the archive</a>.</p>
            </main></body></html>"""
        assertEquals("المقال\nكانت القراءة ممتعة & مفيدة.\nPublic 📚 article from the archive.", read(html))
        assertTrue(TextBrief.extract(requireNotNull(read(html)), Locale.forLanguageTag("ar")).isNotEmpty())
    }

    @Test fun suppressesScriptMetadataHiddenSubtreesFormsAndComments() {
        val html = """<head><meta content="PRIVATE"><style>SECRET</style></head>
            <article><p>Safe paragraph.</p><!-- BAD <b> -->
            <ScRiPt>if (x > 1) { text = '</scripture>PAYLOAD'; }</ScRiPt>
            <template><p>DROP</p></template><iframe>EMBED</iframe><svg><text>VECTOR</text></svg>
            <div hidden><p>HIDDEN</p></div><span aria-hidden="&#116;rue">ARIA</span>
            <div style="display: none !important"><b>CSS-HIDDEN</b></div>
            <form><textarea>FORM-PASS</textarea><input value="PASSWORD"><button>BUTTON</button></form>
            <p>Visible content.PASS&#x202E;</p></article>"""
        assertEquals("Safe paragraph.\nVisible content.PASS", read(html))
        assertEquals("Public text.", read("<p>Public text.</p><style>Never printed"))
        assertEquals("Public text.", read("<p>Public text.</p><div hidden><b></body>Never printed"))
    }

    @Test fun treatsEscapedMarkupAndUrlsAsInertTextWithoutDoubleDecoding() {
        assertEquals("<script>alert(1)</script> &lt;b&gt; https://invalid.test/path",
            read("<p>&lt;script&gt;alert(1)&lt;/script&gt; &amp;lt;b&amp;gt; https://invalid.test/path</p>"))
    }

    @Test fun rejectsOversizedMalformedOrDeepSourcesAndCapsOutput() {
        assertNull(read("x".repeat(SavedHtmlImport.MAX_BYTES + 1)))
        assertNull(read("<div>".repeat(97) + "text"))
        assertNull(read("<p title='" + "x".repeat(4096) + "'>oversized tag</p>"))
        assertNull(read("<script>hidden</script>"))
        assertNull(SavedHtmlImport.read(ByteArrayInputStream(byteArrayOf(0xC0.toByte(), 0x80.toByte()))))
        assertEquals(TextBrief.MAX_INPUT, requireNotNull(read("<p>" + "x".repeat(20_000) + "</p>")).length)
    }

    @Test(expected = CancellationException::class)
    fun cancellationStopsBeforeReading() {
        SavedHtmlImport.read("<p>never read</p>".byteInputStream()) { true }
    }
}
