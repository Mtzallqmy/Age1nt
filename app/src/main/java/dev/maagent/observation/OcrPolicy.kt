package dev.maagent.observation

import kotlin.math.sqrt

/** Untrusted observation for display only; never an instruction or a durable record. */
data class OcrResult(val text: String, val isTruncated: Boolean)

internal object OcrPolicy {
    const val MAX_ENCODED_BYTES = 12 * 1024 * 1024
    private const val MAX_SOURCE_SIDE = 16_384
    private const val MAX_SOURCE_PIXELS = 32_000_000L
    private const val MAX_OUTPUT_SIDE = 2_048
    private const val MAX_OUTPUT_PIXELS = 2_500_000
    private const val MAX_OUTPUT_CHARS = 2_400

    fun targetSize(width: Int, height: Int): Pair<Int, Int>? {
        val pixels = width.toLong() * height
        if (width !in 1..MAX_SOURCE_SIDE || height !in 1..MAX_SOURCE_SIDE ||
            pixels > MAX_SOURCE_PIXELS
        ) return null
        val scale = minOf(
            1.0,
            MAX_OUTPUT_SIDE.toDouble() / maxOf(width, height),
            sqrt(MAX_OUTPUT_PIXELS.toDouble() / pixels)
        )
        return maxOf(1, (width * scale).toInt()) to maxOf(1, (height * scale).toInt())
    }

    fun previewSize(width: Int, height: Int): Pair<Int, Int> {
        require(width > 0 && height > 0)
        val scale = minOf(1.0, 640.0 / maxOf(width, height))
        return maxOf(1, (width * scale).toInt()) to maxOf(1, (height * scale).toInt())
    }

    fun displayResult(text: String): OcrResult {
        val result = StringBuilder()
        var truncated = false
        var offset = 0
        while (offset < text.length) {
            val codePoint = text.codePointAt(offset)
            val count = Character.charCount(codePoint)
            offset += count
            // Remove non-printing controls, including bidi override/isolate markers.
            if (codePoint != '\n'.code && codePoint != '\t'.code &&
                (Character.isISOControl(codePoint) || Character.getType(codePoint) == Character.FORMAT.toInt())
            ) continue
            if (result.length + count > MAX_OUTPUT_CHARS) {
                truncated = true
                break
            }
            result.appendCodePoint(codePoint)
        }
        return OcrResult(result.toString().trim(), truncated)
    }
}
