package com.androidharness.app.automation

import org.junit.Assert.*
import org.junit.Test
import java.time.ZonedDateTime

class AutomationPolicyTest {
    private fun at(time: String, day: Int = 7) = ZonedDateTime.parse("2026-09-%02dT%s:00+05:30[Asia/Kolkata]".format(day, time))
    private fun ms(time: ZonedDateTime) = time.toInstant().toEpochMilli()
    private fun daily(due: ZonedDateTime, hour: Int = due.hour) = AutomationTask(title = "t", prompt = "t", projectId = "p", projectName = "P",
        schedule = AutomationSchedule.DAILY, hour = hour, minute = due.minute, nextRunAt = ms(due))
    private fun hourly(due: ZonedDateTime) = daily(due).copy(schedule = AutomationSchedule.HOURLY)
    private val night = AutomationPolicy(quietHours = true, quietStart = 23 * 60, quietEnd = 7 * 60)
    private val skip = AutomationPolicy(skipMissed = true)

    @Test fun quietHoursCrossMidnight() {
        assertNull(night.quietUntil(at("22:59")))
        assertEquals(at("07:00", 8), night.quietUntil(at("23:00")))
        assertEquals(at("07:00"), night.quietUntil(at("06:59")))
        assertNull(night.quietUntil(at("07:00")))
        assertNull(night.copy(quietHours = false).quietUntil(at("02:00")))
    }
    @Test fun quietHoursWithinOneDay() {
        val lunch = AutomationPolicy(quietHours = true, quietStart = 12 * 60, quietEnd = 13 * 60 + 30)
        assertNull(lunch.quietUntil(at("11:59")))
        assertEquals(at("13:30"), lunch.quietUntil(at("12:00")))
        assertNull(lunch.quietUntil(at("13:30")))
    }
    @Test fun quietHoursEndAtLocalTimeWhenClocksChange() {
        val before = ZonedDateTime.parse("2026-03-08T01:00:00-05:00[America/New_York]")
        assertEquals(ZonedDateTime.parse("2026-03-08T07:00:00-04:00[America/New_York]"), night.quietUntil(before))
    }
    @Test fun dueRunWaitsForQuietHoursOrIsSkipped() {
        val task = daily(at("02:00"))
        assertEquals(AutomationDecision.WaitUntil(at("07:00")), night.decide(task, at("02:00")))
        assertEquals(AutomationDecision.Skip(quiet = true), night.copy(skipMissed = true).decide(task, at("02:00")))
        // Moved to 07:00, it then starts.
        assertEquals(AutomationDecision.Run, night.decide(daily(at("07:00"), hour = 2), at("07:00")))
    }
    @Test fun defaultsNeverHoldARunBack() {
        assertEquals(AutomationDecision.Run, AutomationPolicy().decide(daily(at("02:00")), at("22:00", 20)))
        assertEquals(AutomationDecision.Run, AutomationPolicy().decide(hourly(at("02:00")), at("02:59")))
    }
    @Test fun lateRunsAreSkippedOnlyPastTheGrace() {
        assertEquals(AutomationDecision.Run, skip.decide(daily(at("02:00")), at("03:00")))
        assertEquals(AutomationDecision.Skip(quiet = false), skip.decide(daily(at("02:00")), at("03:01")))
        assertEquals(AutomationDecision.Run, skip.decide(hourly(at("02:00")), at("02:15")))
        assertEquals(AutomationDecision.Skip(quiet = false), skip.decide(hourly(at("02:00")), at("02:16")))
    }
    @Test fun afterDaysOffTheCurrentRunIsJudgedByItsOwnTime() {
        assertEquals(AutomationDecision.Run, skip.decide(daily(at("08:00", 3)), at("08:10")))
        assertEquals(AutomationDecision.Skip(quiet = false), skip.decide(daily(at("08:00", 3)), at("07:50")))
        assertEquals(AutomationDecision.Run, skip.decide(hourly(at("08:00")), at("12:05")))
    }
    @Test fun oneTimeUnfinishedAndFutureRunsGoAhead() {
        val strict = night.copy(skipMissed = true)
        val task = daily(at("02:00"))
        assertEquals(AutomationDecision.Run, strict.decide(task.copy(schedule = AutomationSchedule.ONCE), at("03:30")))
        assertEquals(AutomationDecision.Run, strict.decide(task.copy(activeRun = AutomationRun(occurrence = "o", sessionId = "s")), at("03:30")))
        assertEquals(AutomationDecision.Run, strict.decide(task, at("01:59")))
    }
}
