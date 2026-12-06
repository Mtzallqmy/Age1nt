package dev.maagent.brief

import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.util.concurrent.CancellationException

internal object PlainPageImport {
    const val MAX_BYTES = 24 * 1024

    /** Do not recognize HTML, documents, executables or auto-linked destinations. */
    fun read(input: InputStream, cancelled: () -> Boolean = { false }): String? {
        val bytes = ByteArray(MAX_BYTES + 1)
        var count = 0
        while (count < bytes.size) {
            if (cancelled()) throw CancellationException()
            val read = input.read(bytes, count, bytes.size - count)
            if (read < 0) break
            if (read == 0) return null
            count += read
        }
        if (count == 0 || count > MAX_BYTES) return null
        val decoded = try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes, 0, count)).toString().removePrefix("\uFEFF")
        } catch (_: java.nio.charset.CharacterCodingException) {
            return null
        }
        if (decoded.any { it.isISOControl() && it !in "\r\n\t" }) return null
        val plain = decoded.replace("\r\n", "\n").replace('\r', '\n')
            .filterNot { Character.getType(it) == Character.FORMAT.toInt() }.trim()
        return plain.takeIf { it.length in 1..TextBrief.MAX_INPUT }
    }
}
