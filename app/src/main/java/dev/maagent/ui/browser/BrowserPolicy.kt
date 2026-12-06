package dev.maagent.ui.browser

import java.net.URI
import java.net.URLEncoder
import java.util.Locale

/** A displayable destination, not a network capability. The app does not resolve or fetch it. */
internal class BrowserDestination(val url: String, val host: String) {
    override fun toString() = "BrowserDestination(redacted)"
}

internal object BrowserPolicy {
    const val MAX_URL = 2048
    const val MAX_QUERY = 240
    private val label = Regex("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?")
    private val tld = Regex("[a-z]{2,63}")
    private val local = setOf("local", "localhost", "localdomain", "lan", "home", "corp", "internal",
        "intranet", "private", "onion", "i2p", "arpa", "test", "invalid", "example", "alt")
    private val forbiddenEscapes = Regex("%(?:0[0-9a-f]|1[0-9a-f]|7f|5c|e2%80%(?:a[a-e]|8[be-f])|e2%81%a[6-9])",
        RegexOption.IGNORE_CASE)

    private fun invisible(c: Char): Boolean = c.isISOControl() || c == '\u061c' || c == '\u200b' ||
        c == '\u200e' || c == '\u200f' || c in '\u202a'..'\u202e' || c in '\u2066'..'\u2069'

    /** Accept ASCII DNS spelling only, HTTPS default port and no URI-embedded credentials. */
    fun address(input: String): BrowserDestination? {
        if (input.length !in 1..MAX_URL || input.any(::invisible)) return null
        val raw = input.trim()
        if (raw.isEmpty() || raw.any { it.isWhitespace() || it == '\\' } || forbiddenEscapes.containsMatchIn(raw)) return null
        val uri = try { URI(raw) } catch (_: Exception) { return null }
        val host = uri.host?.lowercase(Locale.ROOT) ?: return null
        if (!uri.scheme.equals("https", ignoreCase = true) || uri.isOpaque || uri.rawUserInfo != null ||
            uri.port !in setOf(-1, 443) || host.length > 253) return null
        val authority = uri.rawAuthority ?: return null
        if (!authority.equals(host, true) && !authority.equals("$host:443", true)) return null
        val labels = host.split('.')
        if (labels.size < 2 || labels.any { !label.matches(it) || it.startsWith("xn--") } ||
            !tld.matches(labels.last()) || labels.last() in local) return null
        // The handoff is never dereferenced here. The browser handles DNS and security interstitials.
        // Android's intent filters match the scheme case-sensitively. Rebuild only the authority;
        // keep raw components (including existing percent escapes) untouched.
        val normalized = buildString {
            append("https://").append(host).append(uri.rawPath.orEmpty())
            uri.rawQuery?.let { append('?').append(it) }
            uri.rawFragment?.let { append('#').append(it) }
        }
        val ascii = URI(normalized).toASCIIString()
        return if (ascii.length <= MAX_URL) BrowserDestination(ascii, host) else null
    }

    fun search(input: String): BrowserDestination? {
        if (input.length !in 1..MAX_QUERY || input.any(::invisible)) return null
        val query = input.trim().takeIf { it.isNotEmpty() } ?: return null
        val encoded = URLEncoder.encode(query, "UTF-8")
        return address("https://duckduckgo.com/?q=$encoded")
    }
}
