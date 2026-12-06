package dev.maagent.schedule

/** Bounded time choices; no executable action, URL, note, or arbitrary payload. */
internal enum class ReminderDelay(val millis: Long) {
    FifteenMinutes(15 * 60_000L), OneHour(60 * 60_000L), OneDay(24 * 60 * 60_000L),
}

internal enum class ReminderRepeat(val millis: Long) {
    Once(0L), Daily(24 * 60 * 60_000L), Weekly(7 * 24 * 60 * 60_000L),
}

internal data class ReminderSlot(
    val id: String, val earliestMillis: Long, val repeat: ReminderRepeat, val restoreAfterBoot: Boolean = false,
)

internal object ReminderPolicy {
    const val FLEX_MILLIS = 10 * 60_000L

    fun firstTime(now: Long, delay: ReminderDelay): Long = Math.addExact(now, delay.millis)

    /** Restoring never fires an overdue notification or creates a catch-up run. */
    fun recoveryTime(earliest: Long, now: Long, repeat: ReminderRepeat): Long? =
        if (earliest > now && now >= 0L) earliest else nextTime(earliest, now, repeat)

    /** Preserve the requested cadence, coalesce missed runs, and never catch up in a burst. */
    fun nextTime(earliest: Long, now: Long, repeat: ReminderRepeat): Long? {
        if (earliest < 0L || now < earliest || repeat == ReminderRepeat.Once) return null
        val advance = repeat.millis - (now - earliest) % repeat.millis
        return if (now <= Long.MAX_VALUE - advance) now + advance else null
    }
}
