package dev.maagent.ui.media

import dev.maagent.domain.engine.TaskEngine
import java.util.Locale

internal object MediaPolicy {
    private const val MAX_NAME_CODEPOINTS = 140
    private const val MAX_SPOKEN_CHARS = 240
    private const val MAX_METADATA_SCAN_CHARS = 1024
    private val transcriptBreaks = Regex("[\\p{Cc}\\p{Zl}\\p{Zp}]+")

    fun displayName(raw: String?): String? {
        if (raw == null) return null
        val name = StringBuilder()
        var offset = 0
        var retained = 0
        while (offset < minOf(raw.length, MAX_METADATA_SCAN_CHARS) && retained < MAX_NAME_CODEPOINTS) {
            val codePoint = raw.codePointAt(offset)
            offset += Character.charCount(codePoint)
            // Provider metadata is untrusted: suppress control characters and bidi overrides.
            val type = Character.getType(codePoint)
            if (Character.isISOControl(codePoint) || type == Character.FORMAT.toInt() ||
                type == Character.LINE_SEPARATOR.toInt() || type == Character.PARAGRAPH_SEPARATOR.toInt() ||
                codePoint in 0xD800..0xDFFF || codePoint == '/'.code || codePoint == '\\'.code) continue
            name.appendCodePoint(codePoint)
            retained++
        }
        return name.toString().trim().takeIf(String::isNotEmpty)
    }

    fun declaredSize(raw: Long?): Long? = raw?.takeIf { it >= 0L }

    fun editableTranscript(raw: String?): String? = raw
        ?.take(TaskEngine.MAX_INPUT_LENGTH + 1)
        ?.replace(transcriptBreaks, " ")
        ?.trim()
        ?.takeIf(String::isNotEmpty)

    fun speakableStatus(raw: String?): String? = raw
        ?.take(MAX_SPOKEN_CHARS)
        ?.trim()
        ?.takeIf(String::isNotEmpty)

    fun voiceLocaleScore(requested: Locale, voice: Locale): Int =
        when {
            requested.language.isBlank() || requested.language != voice.language -> 0
            requested == voice -> 2
            else -> 1
        }
}
