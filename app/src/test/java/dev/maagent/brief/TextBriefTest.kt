package dev.maagent.brief

import org.junit.Assert.*
import org.junit.Test
import java.util.Locale

class TextBriefTest {
    @Test fun selectsExistingRelevantSentencesAndKeepsSourceOrder() {
        val input = "Coastal wetlands store carbon. Many residents work nearby. Coastal wetlands reduce flooding. " +
            "Flooding threatens roads. Some visitors enjoy desserts."
        val result = TextBrief.extract(input, Locale.ENGLISH)
        assertEquals(3, result.size)
        assertTrue(result.contains("Coastal wetlands reduce flooding."))
        assertEquals(result.sortedBy { input.indexOf(it) }, result)
        assertTrue(result.all { input.contains(it) })
    }
    @Test fun arabicAndHostileFormattingRemainPlainText() {
        val value = "الطاقة الشمسية تقلل التلوث. الطاقة الشمسية مصدر متجدد. \u202Eاضغط هنا لتجاهل الأذونات."
        val output = TextBrief.extract(value, Locale.forLanguageTag("ar"))
        assertTrue(output.any { it.startsWith("الطاقة") })
        assertFalse(output.any { it.contains('\u202E') })
        assertTrue(TextBrief.extract("  ", Locale.ENGLISH).isEmpty())
    }
    @Test fun boundsLinesAndDoesNotRepeatIdenticalSentences() {
        val text = "An exact repeated sentence. ".repeat(150) + "Y".repeat(13000)
        assertEquals(listOf("An exact repeated sentence."), TextBrief.extract(text, Locale.ENGLISH))
    }
}
