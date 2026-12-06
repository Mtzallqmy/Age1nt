package dev.maagent.observation

import java.util.zip.CRC32
import java.nio.ByteBuffer

/** Older BitmapFactory can return a partial bitmap. Accept only a complete, static PNG container. */
internal object OreoPng {
    private val signature = byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10)

    fun dimensions(bytes: ByteArray): Pair<Int, Int>? {
        if (bytes.size !in 45..OcrPolicy.MAX_ENCODED_BYTES ||
            !signature.indices.all { bytes[it] == signature[it] }) return null
        val input = ByteBuffer.wrap(bytes)
        input.position(signature.size)
        var dimensions: Pair<Int, Int>? = null
        var hasData = false
        var count = 0
        while (input.remaining() >= 12 && ++count <= 4096) {
            val length = input.int
            if (length !in 0..input.remaining() - 8) return null
            val offset = input.position()
            val type = input.int
            val payload = input.position()
            input.position(payload + length)
            val crc = CRC32().apply { update(bytes, offset, length + 4) }.value
            if (input.int.toLong() and 0xffffffffL != crc) return null
            when (type) {
                0x49484452 -> { // IHDR
                    if (count != 1 || length != 13) return null
                    val width = input.getInt(payload)
                    val height = input.getInt(payload + 4)
                    if (OcrPolicy.targetSize(width, height) == null) return null
                    dimensions = width to height
                }
                0x49444154 -> hasData = hasData || length > 0 // IDAT
                0x6163544c, 0x6663544c, 0x66644154 -> return null // APNG
                0x49454e44 -> return dimensions.takeIf { hasData && length == 0 && !input.hasRemaining() }
            }
            if (dimensions == null) return null
        }
        return null
    }
}
