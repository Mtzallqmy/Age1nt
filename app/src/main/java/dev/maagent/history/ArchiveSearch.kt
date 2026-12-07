package dev.maagent.history

import java.text.Normalizer
import java.util.Locale
import kotlin.math.ln

/** Rank only the turns the person saved. The bounded index exists for this search alone. */
internal object ArchiveSearch {
    private val tokens = Regex("[\\p{L}\\p{N}]+")
    private val marks = Regex("\\p{M}+")
    private val terms = mapOf(
        "ملاحظة" to "note", "ملاحظه" to "note", "notes" to "note",
        "تركيز" to "focus", "مؤقت" to "focus", "timer" to "focus",
        "بحث" to "research", "search" to "research",
        "واي" to "wifi", "فاي" to "wifi"
    )
    private fun words(text: String): Set<String> {
        val normalized = marks.replace(Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFD), "")
        return tokens.findAll(normalized).map { terms[it.value] ?: it.value }.toSet()
    }

    fun find(entries: List<ArchivedTurn>, query: String): List<ArchivedTurn> {
        if (query.isBlank()) return entries
        val requested = words(query.take(160))
        val documents = entries.map { words(it.command) }
        val weights = requested.associateWith { word ->
            ln(1.0 + (entries.size + 1.0) / (1.0 + documents.count { word in it }))
        }
        return entries.mapIndexed { index, turn ->
            turn to requested.filter { it in documents[index] }.sumOf { weights.getValue(it) }
        }.filter { it.second > 0 }.sortedWith(compareByDescending<Pair<ArchivedTurn, Double>> { it.second }
            .thenByDescending { it.first.savedAtMillis }).map { it.first }
    }
}
