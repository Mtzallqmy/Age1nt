package dev.maagent.brief

import java.io.InputStream
import java.util.Locale
import java.util.concurrent.CancellationException

/**
 * A bounded, offline text extractor, not a browser or a sanitizer for rendering HTML.
 * Only plain text leaves this class; never render the input or output as HTML.
 */
internal object SavedHtmlImport {
    const val MAX_BYTES = 96 * 1024
    private const val MAX_TAG_CHARS = 4096
    private const val MAX_DEPTH = 96
    private val hidden = setOf("head", "script", "style", "template", "noscript", "iframe", "object",
        "audio", "video", "picture", "svg", "math", "canvas", "form", "button", "select", "textarea",
        "datalist", "title", "xmp", "noembed", "noframes", "plaintext", "nav", "aside", "footer")
    private val raw = setOf("script", "style", "textarea", "title", "iframe", "xmp", "noembed", "noframes")
    private val void = setOf("area", "base", "br", "col", "embed", "hr", "img", "input", "link", "meta",
        "param", "source", "track", "wbr")
    private val blocks = setOf("article", "address", "blockquote", "br", "dd", "div", "dl", "dt",
        "figcaption", "figure", "h1", "h2", "h3", "h4", "h5", "h6", "header", "hr", "li",
        "main", "ol", "p", "pre", "section", "table", "td", "th", "tr", "ul")
    private val named = mapOf(
        "amp" to '&'.code, "lt" to '<'.code, "gt" to '>'.code, "quot" to '"'.code,
        "apos" to '\''.code, "nbsp" to ' '.code, "ensp" to ' '.code, "emsp" to ' '.code,
        "ndash" to '–'.code, "mdash" to '—'.code, "hellip" to '…'.code,
        "lsquo" to '‘'.code, "rsquo" to '’'.code, "ldquo" to '“'.code, "rdquo" to '”'.code,
        "laquo" to '«'.code, "raquo" to '»'.code, "bull" to '•'.code, "copy" to '©'.code)

    fun read(stream: InputStream, cancelled: () -> Boolean = { false }): String? {
        val html = PlainPageImport.readUtf8(stream, MAX_BYTES, cancelled) ?: return null
        return readable(html, cancelled)
    }

    private fun readable(html: String, cancelled: () -> Boolean): String? {
        val output = Sink(TextBrief.MAX_INPUT)
        val frames = mutableListOf<Frame>()
        var i = 0
        while (i < html.length && !output.full) {
            if (cancelled()) throw CancellationException()
            val suppressed = frames.lastOrNull()?.suppressed == true
            if (html[i] != '<') {
                val end = html.indexOf('<', i).let { if (it == -1) html.length else it }
                if (!suppressed) output.text(html, i, end)
                i = end
                continue
            }
            if (html.startsWith("<!--", i)) {
                val end = html.indexOf("-->", i + 4)
                if (end < 0) break
                i = end + 3
                continue
            }
            if (html.startsWith("<!", i) || html.startsWith("<?", i)) {
                val end = tagEnd(html, i)
                if (end < 0) return null
                i = end + 1
                continue
            }
            var nameStart = i + 1
            val closing = nameStart < html.length && html[nameStart] == '/'
            if (closing) nameStart++
            if (nameStart >= html.length || !html[nameStart].asciiLetter()) {
                if (!suppressed) output.code('<'.code)
                i++
                continue
            }
            var nameEnd = nameStart + 1
            while (nameEnd < html.length && html[nameEnd].nameChar()) nameEnd++
            val end = tagEnd(html, i)
            if (end < 0 || nameEnd > end) return null
            val name = html.substring(nameStart, nameEnd).lowercase(Locale.ROOT)
            if (name == "plaintext" && !closing) break
            if (closing) {
                val match = frames.indexOfLast { it.name == name }
                // Unrelated malformed closing tags must not reveal a suppressed subtree.
                val boundary = frames.indexOfLast { it.suppressed && it.boundary }
                if (match >= 0 && match >= boundary) {
                    while (frames.size > match) frames.removeAt(frames.lastIndex)
                }
                if (!suppressed && name in blocks) output.separate(true)
                i = end + 1
                continue
            }
            if (name in raw) {
                val at = endRaw(html, name, end + 1)
                if (at < 0) break
                i = at
                continue
            }
            val suppressElement = name in hidden || hiddenAttributes(html, nameEnd, end)
            if (!suppressed && name in blocks) output.separate(true)
            if (name !in void) {
                // This limited extractor does not try to recover arbitrary browser errors.
                // Foreign tags self-close, but a slash cannot self-close ordinary HTML tags.
                val selfClosed = (name == "svg" || name == "math") &&
                    html.substring(nameEnd, end).trimEnd().endsWith('/')
                if (!selfClosed) {
                    if (frames.size >= MAX_DEPTH) return null
                    frames.add(Frame(name, suppressed || suppressElement, !suppressed && suppressElement))
                }
            }
            i = end + 1
        }
        return output.result().takeIf(String::isNotBlank)
    }

    private fun Char.asciiLetter() = this in 'a'..'z' || this in 'A'..'Z'
    private fun Char.nameChar() = asciiLetter() || this in '0'..'9' || this in ":_-"

    private fun tagEnd(html: String, start: Int): Int {
        var quote = '\u0000'
        for (p in start + 1 until minOf(html.length, start + MAX_TAG_CHARS)) {
            val c = html[p]
            if (quote != '\u0000') {
                if (quote == c) quote = '\u0000'
            } else when (c) {
                '\'', '"' -> quote = c
                '>' -> return p
            }
        }
        return -1
    }

    private fun endRaw(html: String, name: String, start: Int): Int {
        var at = html.indexOf("</", start)
        while (at >= 0) {
            val boundary = at + 2 + name.length
            if (boundary < html.length && html.regionMatches(at + 2, name, 0, name.length, ignoreCase = true) &&
                (html[boundary].isWhitespace() || html[boundary] in "/>")) {
                val end = tagEnd(html, at)
                return if (end < 0) -1 else end + 1
            }
            at = html.indexOf("</", at + 2)
        }
        return -1
    }

    private fun hiddenAttributes(html: String, start: Int, end: Int): Boolean {
        var i = start
        while (i < end) {
            if (html[i].isWhitespace() || html[i] == '/') {
                i++
                continue
            }
            val nameStart = i
            while (i < end && !html[i].isWhitespace() && html[i] !in "=/") i++
            if (i == nameStart) { i++; continue }
            val name = html.substring(nameStart, i).lowercase(Locale.ROOT)
            if (name in setOf("hidden", "inert")) return true
            while (i < end && html[i].isWhitespace()) i++
            if (i >= end || html[i] != '=') continue
            i++
            while (i < end && html[i].isWhitespace()) i++
            if (i >= end) break
            val quote = html[i].takeIf { it == '\'' || it == '"' }
            if (quote != null) i++
            val valueStart = i
            while (i < end && if (quote == null) !html[i].isWhitespace() else html[i] != quote) i++
            if (name == "aria-hidden" || name == "style") {
                val value = Sink(MAX_TAG_CHARS).apply { text(html, valueStart, i) }.result()
                    .lowercase(Locale.ROOT).filterNot(Char::isWhitespace)
                if (name == "aria-hidden" && value == "true") return true
                if (name == "style" && value.split(';').any {
                        it.substringBefore('!') in setOf("display:none", "visibility:hidden",
                            "visibility:collapse", "content-visibility:hidden", "opacity:0")
                    }) return true
            }
            if (quote != null && i < end) i++
        }
        return false
    }

    private data class Frame(val name: String, val suppressed: Boolean, val boundary: Boolean)

    private class Sink(private val limit: Int) {
        private val result = StringBuilder()
        private var separator = '\u0000'
        val full: Boolean get() = result.length >= limit
        fun separate(line: Boolean) {
            if (result.isNotEmpty() && (line || separator == '\u0000')) separator = if (line) '\n' else ' '
        }
        fun code(value: Int) {
            if (!Character.isValidCodePoint(value) || value in 0xd800..0xdfff) return
            if (Character.isWhitespace(value) || Character.isSpaceChar(value)) { separate(false); return }
            if (Character.isISOControl(value) || Character.getType(value) == Character.FORMAT.toInt()) return
            val size = Character.charCount(value) + if (separator != '\u0000') 1 else 0
            if (result.length + size > limit) return
            if (separator != '\u0000') result.append(separator)
            result.appendCodePoint(value)
            separator = '\u0000'
        }
        fun text(source: String, start: Int, end: Int) {
            var i = start
            while (i < end && !full) {
                if (source[i] == '&') {
                    var semi = i + 1
                    while (semi < minOf(end, i + 16) && (source[semi].nameChar() || source[semi] == '#')) semi++
                    if (semi < end && source[semi] == ';') {
                        val entity = source.substring(i + 1, semi)
                        val decoded = when {
                            entity.startsWith("#x", ignoreCase = true) -> entity.drop(2).toIntOrNull(16)
                            entity.startsWith('#') -> entity.drop(1).toIntOrNull()
                            else -> named[entity]
                        }
                        if (decoded != null) { code(decoded); i = semi + 1; continue }
                    }
                }
                val value = source.codePointAt(i)
                code(value)
                i += Character.charCount(value)
            }
        }
        fun result() = result.toString()
    }
}
