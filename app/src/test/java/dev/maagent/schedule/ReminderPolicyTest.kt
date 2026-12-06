package dev.maagent.schedule

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReminderPolicyTest {
    @Test fun recoveryRearmsOnlyAFutureNotice() {
        val earliest = 10_000L
        assertEquals(earliest, ReminderPolicy.recoveryTime(earliest, 5_000L, ReminderRepeat.Once))
        assertNull(ReminderPolicy.recoveryTime(earliest, 15_000L, ReminderRepeat.Once))
        assertEquals(earliest + ReminderRepeat.Daily.millis,
            ReminderPolicy.recoveryTime(earliest, 15_000L, ReminderRepeat.Daily))
    }

    @Test
    fun delaysUseBoundedPositiveChoices() {
        val now = 2_000L
        assertEquals(now + 900_000L, ReminderPolicy.firstTime(now, ReminderDelay.FifteenMinutes))
        assertEquals(now + 3_600_000L, ReminderPolicy.firstTime(now, ReminderDelay.OneHour))
        assertEquals(now + 86_400_000L, ReminderPolicy.firstTime(now, ReminderDelay.OneDay))
    }

    @Test
    fun oneTimeAlarmNeverRearms() {
        assertNull(ReminderPolicy.nextTime(1_000L, 2_000L, ReminderRepeat.Once))
    }

    @Test
    fun recurringAlarmPreservesCadenceAndCoalescesMissedPeriods() {
        val due = 1_000L
        val day = 86_400_000L
        assertEquals(due + day, ReminderPolicy.nextTime(due, due + 10L, ReminderRepeat.Daily))
        assertEquals(due + 4 * day, ReminderPolicy.nextTime(due, due + 3 * day + 20L, ReminderRepeat.Daily))
        assertEquals(due + 14 * day, ReminderPolicy.nextTime(due, due + 7 * day, ReminderRepeat.Weekly))
    }

    @Test
    fun invalidOrOverflowingSchedulesFailClosed() {
        assertNull(ReminderPolicy.nextTime(200L, 100L, ReminderRepeat.Daily))
        assertNull(ReminderPolicy.nextTime(-1L, 100L, ReminderRepeat.Daily))
        assertNull(ReminderPolicy.nextTime(Long.MAX_VALUE - 5, Long.MAX_VALUE - 2, ReminderRepeat.Daily))
    }
}
