package dev.maagent.history

import dev.maagent.domain.engine.TaskEngine
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream

internal enum class ArchiveOutcome(val code: Int) {
    Completed(1), Stopped(2), Failed(3), Expired(4), SettingsHandedOff(5),
}

/** Audit/status strings deliberately exclude the command text. */
internal data class ArchivedTurn(val command: String, val outcome: ArchiveOutcome, val savedAtMillis: Long) {
    override fun toString() = "ArchivedTurn(redacted)"
}

internal object ArchivePolicy {
    const val MAX_ENTRIES = 12
    private const val MAX_COMMAND_CHARS = TaskEngine.MAX_INPUT_LENGTH
    private const val MAX_BYTES_PER_ENTRY = MAX_COMMAND_CHARS * 3
    private const val ENTRY_HEADER_BYTES = 13
    const val MAX_PLAINTEXT_BYTES = 1 + MAX_ENTRIES * (ENTRY_HEADER_BYTES + MAX_BYTES_PER_ENTRY)

    fun commandForDisplay(input: String): String? {
        if (input.isBlank() || input.length > MAX_COMMAND_CHARS) return null
        val cleaned = input.replace("\r\n", "\n").filterNot {
            (it.isISOControl() && it != '\n' && it != '\t') || it in '\u202a'..'\u202e' ||
                it in '\u2066'..'\u2069'
        }.trim()
        if (cleaned.isEmpty() || cleaned != cleaned.toByteArray(Charsets.UTF_8).toString(Charsets.UTF_8)) return null
        return cleaned
    }

    fun append(prior: List<ArchivedTurn>, turn: ArchivedTurn): List<ArchivedTurn> =
        (listOf(turn) + prior).take(MAX_ENTRIES)

    fun encode(entries: List<ArchivedTurn>): ByteArray {
        require(entries.size <= MAX_ENTRIES)
        return ByteArrayOutputStream().apply {
            DataOutputStream(this).use { stream ->
                stream.writeByte(entries.size)
                for (entry in entries) {
                    require(commandForDisplay(entry.command) == entry.command)
                    require(entry.savedAtMillis > 0L)
                    val command = entry.command.toByteArray(Charsets.UTF_8)
                    try {
                        require(command.size in 1..MAX_BYTES_PER_ENTRY)
                        stream.writeByte(entry.outcome.code)
                        stream.writeLong(entry.savedAtMillis)
                        stream.writeInt(command.size)
                        stream.write(command)
                    } finally {
                        command.fill(0)
                    }
                }
            }
        }.toByteArray()
    }

    fun decode(data: ByteArray): List<ArchivedTurn> {
        require(data.size in 1..MAX_PLAINTEXT_BYTES)
        return DataInputStream(ByteArrayInputStream(data)).use { stream ->
            val count = stream.readUnsignedByte()
            require(count <= MAX_ENTRIES)
            List(count) {
                val code = stream.readUnsignedByte()
                val outcome = ArchiveOutcome.entries.firstOrNull { it.code == code }
                    ?: throw IllegalArgumentException("Unknown archive outcome")
                val time = stream.readLong()
                val size = stream.readInt()
                require(time > 0 && size in 1..MAX_BYTES_PER_ENTRY && size <= stream.available())
                val encoded = ByteArray(size)
                val command = try {
                    stream.readFully(encoded)
                    Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(encoded)).toString()
                } finally {
                    encoded.fill(0)
                }
                require(commandForDisplay(command) == command)
                ArchivedTurn(command, outcome, time)
            }.also { require(stream.read() == -1) }
        }
    }
}
