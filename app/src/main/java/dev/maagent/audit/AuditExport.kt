package dev.maagent.audit

import dev.maagent.data.Event
import dev.maagent.data.Outcome
import dev.maagent.domain.Kind
import java.time.Instant
import java.time.ZoneOffset

/** No IDs, parameters, API keys, exact event time, result payload, URLs or free-form fields. */
internal object AuditExport {
    private val kinds = Kind.entries.map { it.name }.toSet()
    private val results = Outcome.entries.map { it.name }.toSet()
    fun encode(events: List<Event>): ByteArray = buildString {
        append("utc_day,operation,outcome\n")
        for (e in events.take(20)) {
            if (e.kind !in kinds || e.outcome !in results || e.time !in 0..253402300799999L) continue
            append(Instant.ofEpochMilli(e.time).atOffset(ZoneOffset.UTC).toLocalDate())
            append(','); append(e.kind); append(','); append(e.outcome); append('\n')
        }
    }.encodeToByteArray()
}
