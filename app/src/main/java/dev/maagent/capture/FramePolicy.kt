package dev.maagent.capture

import java.nio.ByteBuffer
import java.util.UUID

internal object FramePolicy {
    const val MAX_SIDE = 640
    const val PICKER_TTL = 90_000L
    const val FRAME_TTL = 5_000L
    const val PREVIEW_TTL = 20_000L

    fun size(width: Int, height: Int): Pair<Int, Int>? {
        if (width !in 1..32768 || height !in 1..32768) return null
        val largest = maxOf(width, height)
        val scale = minOf(MAX_SIDE, largest)
        return maxOf(1, width * scale / largest) to maxOf(1, height * scale / largest)
    }

    /** A fully transparent or essentially black source is indeterminate, not verified content. */
    fun hasVisibleContent(rgba: ByteBuffer): Boolean {
        val bytes = rgba.duplicate()
        if (bytes.remaining() > MAX_SIDE * MAX_SIDE * 4 || bytes.remaining() % 4 != 0) return false
        while (bytes.remaining() >= 4) {
            val r = bytes.get().toInt() and 255
            val g = bytes.get().toInt() and 255
            val b = bytes.get().toInt() and 255
            val a = bytes.get().toInt() and 255
            if (a > 16 && maxOf(r, g, b) > 8) return true
        }
        return false
    }

    /** Strip row padding. Reject malformed planes before allocating more than 1.6 MiB. */
    fun pack(source: ByteBuffer, width: Int, height: Int, pixelStride: Int, rowStride: Int): ByteBuffer? {
        if (width !in 1..MAX_SIDE || height !in 1..MAX_SIDE || pixelStride != 4) return null
        val row = width * 4
        if (rowStride < row || rowStride.toLong() * (height - 1) + row > source.remaining().toLong()) return null
        val from = source.duplicate()
        val base = from.position()
        val out = ByteBuffer.allocate(row * height)
        repeat(height) { index ->
            val start = (base.toLong() + index.toLong() * rowStride).toInt()
            from.limit(source.limit())
            from.position(start)
            from.limit(start + row)
            out.put(from)
        }
        out.flip()
        return out
    }
}

/** Only a current picker result can produce a one-shot service ticket; a reset revokes all IDs. */
internal class FrameGate(private val now: () -> Long, private val nextId: () -> String = { UUID.randomUUID().toString() }) {
    enum class Stage { IDLE, PICKER, APPROVED, CAPTURING, PREVIEW }
    var stage = Stage.IDLE; private set
    private var id: String? = null
    private var at = 0L
    fun reset() { id = null; stage = Stage.IDLE; at = 0L }
    fun begin(): String {
        reset()
        val token = nextId()
        id = token; at = now(); stage = Stage.PICKER
        return token
    }
    fun matches(token: String, expected: Stage): Boolean {
        if (id != token || stage != expected) return false
        val ttl = when (expected) {
            Stage.PICKER -> FramePolicy.PICKER_TTL
            Stage.APPROVED, Stage.CAPTURING -> FramePolicy.FRAME_TTL
            Stage.PREVIEW -> FramePolicy.PREVIEW_TTL
            Stage.IDLE -> return false
        }
        val elapsed = now() - at
        return elapsed in 0 until ttl
    }
    fun approve(token: String): Boolean {
        if (!matches(token, Stage.PICKER)) return false
        stage = Stage.APPROVED; at = now(); return true
    }
    fun claim(token: String): Boolean {
        if (!matches(token, Stage.APPROVED)) return false
        stage = Stage.CAPTURING; return true
    }
    fun finish(token: String): Boolean {
        if (!matches(token, Stage.CAPTURING)) return false
        stage = Stage.PREVIEW; at = now(); return true
    }
}
