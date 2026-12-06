package dev.maagent.ui.design

/** Display-only Markdown. No HTML, network assets, URL annotations, or executable content. */
internal object MarkdownDocument {
    const val MAX_CHARS = 16_384
    const val MAX_BLOCKS = 128
    private const val MAX_INLINE_SPAN = 512

    enum class Role { Plain, Bold, Italic, Strike, Code }
    data class Span(val text: String, val role: Role = Role.Plain)

    sealed interface Block {
        data class Heading(val level: Int, val spans: List<Span>) : Block
        data class Paragraph(val spans: List<Span>) : Block
        data class Quote(val spans: List<Span>) : Block
        data class ListItem(val marker: String, val spans: List<Span>) : Block
        data class Code(val text: String) : Block
        data object Rule : Block
    }

    data class Content(val blocks: List<Block>, val truncated: Boolean)

    private val heading = Regex("^(#{1,6})[ \\t]+(.+)$")
    private val ordered = Regex("^([0-9]{1,9}[.)])[ \\t]+(.+)$")
    private val unordered = Regex("^[-+*][ \\t]+(.+)$")
    private val tokens = listOf(
        "**" to Role.Bold,
        "__" to Role.Bold,
        "~~" to Role.Strike,
        "*" to Role.Italic,
        "_" to Role.Italic,
        "\u0060" to Role.Code,
    )
    private val punctuation = "\\\u0060*_{}[]()#+-.!>~|"

    fun parse(markdown: String): Content {
        val bounded = if (markdown.length > MAX_CHARS && markdown[MAX_CHARS - 1].isHighSurrogate()) {
            markdown.take(MAX_CHARS - 1)
        } else {
            markdown.take(MAX_CHARS)
        }
        // Keep normal Arabic shaping, but prevent hidden directional overrides and control characters.
        val lines = bounded.filterNot {
            it in '\u202A'..'\u202E' || it in '\u2066'..'\u2069' ||
                (it.isISOControl() && it != '\r' && it != '\n' && it != '\t')
        }.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        var index = 0
        val blocks = mutableListOf<Block>()
        while (index < lines.size && blocks.size < MAX_BLOCKS) {
            val line = lines[index++]
            val trimmed = line.trim()
            if (trimmed.isEmpty()) continue
            val fence = fence(trimmed)
            if (fence != null) {
                val start = index
                while (index < lines.size) {
                    val candidate = lines[index].trim()
                    if (candidate.length >= fence.second && candidate.all { it == fence.first }) break
                    index++
                }
                blocks += Block.Code(lines.subList(start, index).joinToString("\n"))
                if (index < lines.size) index++
            } else {
                val structural = structuralBlock(trimmed)
                if (structural != null) {
                    blocks += structural
                } else {
                    val start = index - 1
                    while (index < lines.size && !startsBlock(lines[index].trim())) index++
                    blocks += Block.Paragraph(inline(lines.subList(start, index).joinToString("\n")))
                }
            }
        }
        return Content(blocks, markdown.length > MAX_CHARS || lines.subList(index, lines.size).any { it.isNotBlank() })
    }

    private fun fence(line: String): Pair<Char, Int>? {
        val marker = line.firstOrNull()?.takeIf { it == '\u0060' || it == '~' } ?: return null
        val count = line.takeWhile { it == marker }.length
        return if (count >= 3) marker to count else null
    }

    private fun isRule(line: String): Boolean {
        val marker = line.firstOrNull() ?: return false
        return marker in "-*_" && line.count { it == marker } >= 3 &&
            line.all { it == marker || it == ' ' || it == '\t' }
    }

    private fun startsBlock(line: String): Boolean = line.isBlank() || fence(line) != null ||
        line.startsWith('>') || heading.matches(line) || isRule(line) ||
        ordered.matches(line) || unordered.matches(line)

    private fun structuralBlock(line: String): Block? {
        if (isRule(line)) return Block.Rule
        if (line.startsWith('>')) return Block.Quote(inline(line.drop(1).trimStart()))
        heading.matchEntire(line)?.let { return Block.Heading(it.groupValues[1].length, inline(it.groupValues[2])) }
        ordered.matchEntire(line)?.let { return Block.ListItem(it.groupValues[1], inline(it.groupValues[2])) }
        unordered.matchEntire(line)?.let { return Block.ListItem("•", inline(it.groupValues[1])) }
        return null
    }

    private fun inline(text: String): List<Span> {
        val result = mutableListOf<Span>()
        val plain = StringBuilder()
        fun flushPlain() {
            if (plain.isNotEmpty()) result += Span(plain.toString())
            plain.clear()
        }
        var index = 0
        while (index < text.length) {
            if (text[index] == '\\' && index + 1 < text.length && text[index + 1] in punctuation) {
                plain.append(text[index + 1])
                index += 2
                continue
            }
            val candidate = tokens.firstOrNull { (marker, _) -> text.startsWith(marker, index) }
            if (candidate == null) {
                plain.append(text[index++])
                continue
            }
            val (marker, role) = candidate
            val start = index + marker.length
            val canOpen = start < text.length && !text[start].isWhitespace() &&
                (marker.first() != '_' || index == 0 || !text[index - 1].isLetterOrDigit())
            val close = if (canOpen) findClosing(text, start, marker) else -1
            if (close >= 0) {
                flushPlain()
                result += Span(text.substring(start, close), role)
                index = close + marker.length
            } else {
                plain.append(marker)
                index = start
            }
        }
        flushPlain()
        return result
    }

    private fun findClosing(text: String, start: Int, marker: String): Int {
        var index = start
        val limit = minOf(start + MAX_INLINE_SPAN, text.length - marker.length)
        while (index <= limit) {
            if (text[index] == '\n') return -1
            if (marker != "\u0060" && text[index] == '\\') {
                index += 2
                continue
            }
            if (index > start && text.startsWith(marker, index) && !text[index - 1].isWhitespace() &&
                (marker.first() != '_' || text.getOrNull(index + marker.length)?.isLetterOrDigit() != true)
            ) return index
            index++
        }
        return -1
    }
}
