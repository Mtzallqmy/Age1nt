package dev.maagent.ui.browser

import org.junit.Assert.*
import org.junit.Test

class BrowserPolicyTest {
    @Test fun acceptsExplicitHttpsAndEncodesArabicPathsWithoutChangingDestination() {
        val target = requireNotNull(BrowserPolicy.address("  https://en.wikipedia.org/wiki/صنعاء  "))
        assertEquals("en.wikipedia.org", target.host)
        assertTrue(target.url.endsWith("%D8%B5%D9%86%D8%B9%D8%A7%D8%A1"))
        assertEquals("https://example.org/a%20b?x=1#s", BrowserPolicy.address("HTTPS://EXAMPLE.ORG:443/a%20b?x=1#s")?.url)
    }
    @Test fun rejectsCredentialsPortConfusionAndAmbiguousUriSchemes() {
        for (input in listOf("javascript:print(1)", "content://notes/", "file:///sdcard/test", "intent://open",
            "http://example.org", "https://example.org:80", "https://example.org:", "https://example.org:0443",
            "https://me:secret@example.org", "https://example.org@other.org", "https://example.org%40other.org",
            "https://safe.org\\@other.org", "https://safe.org/%5C", "https://safe.org/%0D%0A", "//example.org")) {
            assertNull(input, BrowserPolicy.address(input))
        }
    }
    @Test fun rejectsPrivateIpAddressesLocalSuffixesAndSpoofedHosts() {
        for (host in listOf("localhost", "host.local", "a.home.arpa", "server.internal", "x.onion",
            "192.168.0.1", "[::1]", "127.1", "0x7f000001", "0177.0.0.1", "xn--e1awd7f.com",
            "bad..com", "example.org.", "مثال.إختبار")) {
            assertNull(host, BrowserPolicy.address("https://$host/"))
        }
        assertNull(BrowserPolicy.address("https://example.org/a\u202Eevil"))
        assertNull(BrowserPolicy.address("https://example.org/%E2%80%AE"))
    }
    @Test fun searchOnlyTargetsFixedEngineAndCannotBePromotedToNavigation() {
        val result = requireNotNull(BrowserPolicy.search("  صنعاء &url=https://evil.org/?x=1  "))
        assertEquals("duckduckgo.com", result.host)
        assertTrue(result.url.startsWith("https://duckduckgo.com/?q=%D8"))
        assertTrue(result.url.contains("%26url%3Dhttps%3A%2F%2Fevil.org"))
        assertFalse(result.toString().contains("evil"))
    }
    @Test fun blanksLengthAndHiddenControlsFailClosed() {
        assertNull(BrowserPolicy.address("https://example.org/" + "x".repeat(BrowserPolicy.MAX_URL)))
        assertNull(BrowserPolicy.search("x".repeat(BrowserPolicy.MAX_QUERY + 1)))
        assertNull(BrowserPolicy.search("    "))
        assertNull(BrowserPolicy.search("first\nsecond"))
        assertNull(BrowserPolicy.search("lookup\u2069"))
        assertNotNull(BrowserPolicy.search("مرحبا بالعالم"))
    }
}
