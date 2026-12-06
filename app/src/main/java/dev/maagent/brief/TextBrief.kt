package dev.maagent.brief

import java.text.BreakIterator
import java.util.Locale

/** A local extractive brief: it copies original sentences, never generates claims or actions. */
internal object TextBrief {
    const val MAX_INPUT = 6000
    private const val MAX_SENTENCES = 72
    private const val MAX_LINE = 320
    private val whitespace = Regex("\\s+")
    private val term = Regex("[\\p{L}\\p{N}]{2,}")

    fun extract(source: String, locale: Locale): List<String> {
        val safe = source.take(MAX_INPUT).filterNot {
            Character.getType(it) == Character.FORMAT.toInt() ||
                (it.isISOControl() && it != '\n' && it != '\t')
        }
        val iterator = BreakIterator.getSentenceInstance(locale).apply { setText(safe) }
        val candidates = mutableListOf<ListedSentence>()
        val unique = hashSetOf<String>()
        var from = iterator.first()
        var to = iterator.next()
        var inspected = 0
        while (to != BreakIterator.DONE && inspected < MAX_SENTENCES) {
            val original = safe.substring(from, to).trim().replace(whitespace, " ")
            val terms = words(original).toSet()
            if (original.length in 12..MAX_LINE && terms.size > 1 && unique.add(original.lowercase(locale))) {
                candidates += ListedSentence(inspected, original, terms)
            }
            inspected++
            from = to
            to = iterator.next()
        }
        val counts = candidates.flatMap { it.words }.groupingBy { it }.eachCount()
        return candidates.sortedWith(compareByDescending<ListedSentence> { sentence ->
            sentence.words.sumOf { (counts.getValue(it) - 1).coerceAtMost(4) }.toDouble() / sentence.words.size
        }.thenBy { it.index }).take(3).sortedBy { it.index }.map { it.text }
    }

    private data class ListedSentence(val index: Int, val text: String, val words: Set<String>)
    private fun words(line: String) = term.findAll(line.lowercase(Locale.ROOT)).map { it.value }.toList()
}
