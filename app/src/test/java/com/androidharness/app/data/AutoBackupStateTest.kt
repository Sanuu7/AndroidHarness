package com.androidharness.app.data

import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoBackupStateTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val now = ZonedDateTime.of(2026, 12, 22, 10, 0, 0, 0, zone)
    private val on = AutoBackupState(enabled = true, folder = "content://folder")
    private fun ZonedDateTime.millis() = toInstant().toEpochMilli()

    @Test fun offByDefaultAndNeverDue() {
        assertFalse(AutoBackupState().isDue(Long.MAX_VALUE))
        assertNull(AutoBackupState(nextRunAt = 1).rescheduled(now).nextRunAt)
    }

    @Test fun nextBackupIsTheNextTimeOfDay() {
        assertEquals(now.plusDays(1).withHour(2).millis(), on.rescheduled(now).nextRunAt)
        assertEquals(now.withHour(23).withMinute(30).millis(), on.copy(time = 23 * 60 + 30).rescheduled(now).nextRunAt)
    }

    @Test fun missedBackupStaysDueInsteadOfMovingToTomorrow() {
        val missed = on.copy(nextRunAt = now.minusHours(8).millis())
        assertTrue(missed.isDue(now.millis()))
        assertEquals(missed, missed.rescheduled(now))
    }

    @Test fun followsATimeZoneChange() {
        val planned = on.rescheduled(now)
        val moved = now.withZoneSameInstant(ZoneId.of("Europe/Berlin"))
        val next = planned.rescheduled(moved).nextRunAt!!
        assertEquals(2, java.time.Instant.ofEpochMilli(next).atZone(moved.zone).hour)
    }

    @Test fun fileNameSortsByDateAndKeepsTheBackupExtension() {
        assertEquals("androidharness-auto-2026-12-22-0205.harnessbackup", AutoBackup.fileName(LocalDateTime.of(2026, 12, 22, 2, 5)))
    }
}
