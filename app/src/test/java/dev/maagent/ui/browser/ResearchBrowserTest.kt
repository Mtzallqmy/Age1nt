package dev.maagent.ui.browser

import org.junit.Assert.*
import org.junit.Test

class ResearchBrowserTest {
    @Test fun readsVisibleTextAndResolvesLinksAgainstApprovedPage() {
        val page = ResearchBrowser.parse(
            """<base href="https://unapproved.example.net/"><h1>Public report</h1>
                <div hidden>hidden text</div><script>untrusted code</script>
                <a href="/next">Next</a><a href="file:///local">File</a>""",
            requireNotNull(BrowserPolicy.address("https://example.org/report")))
        assertTrue(page.text.contains("Public report"))
        assertFalse(page.text.contains("hidden text"))
        assertFalse(page.text.contains("untrusted code"))
        assertEquals(listOf("https://example.org/next"), page.links.map { it.url })
    }
}
