package com.androidharness.app.automation

import com.androidharness.app.data.AppSettings
import java.time.Instant
import java.time.ZonedDateTime

/** Settings > Automations: what repeating tasks do when a run is late or falls in quiet hours. */
data class AutomationPolicy(
    val skipMissed: Boolean = false,
    val quietHours: Boolean = false,
    /** Minutes after midnight, in the phone's time zone. */
    val quietStart: Int = AppSettings.DEFAULT_QUIET_START,
    val quietEnd: Int = AppSettings.DEFAULT_QUIET_END,
) {
    /** When the quiet hours covering [at] end, or null when [at] is outside them. */
    fun quietUntil(at: ZonedDateTime): ZonedDateTime? {
        val minute = at.hour * 60 + at.minute
        val quiet = quietHours && if (quietStart <= quietEnd) minute in quietStart until quietEnd
            else minute >= quietStart || minute < quietEnd
        if (!quiet) return null
        val end = at.withHour(quietEnd / 60).withMinute(quietEnd % 60).withSecond(0).withNano(0)
        return if (end.isAfter(at)) end else end.plusDays(1)
    }

    /** Only the start of a due hourly or daily run is held back. One-time tasks and unfinished runs go ahead. */
    fun decide(task: AutomationTask, now: ZonedDateTime): AutomationDecision {
        val planned = task.nextRunAt?.let { Instant.ofEpochMilli(it).atZone(now.zone) }
        if (!task.repeats || task.activeRun != null || planned == null || planned.isAfter(now)) return AutomationDecision.Run
        val quietEnds = quietUntil(now)
        if (quietEnds != null) return if (skipMissed) AutomationDecision.Skip(quiet = true) else AutomationDecision.WaitUntil(quietEnds)
        val late = now.toInstant().toEpochMilli() - latestDue(task, planned, now)
        val allowed = if (task.schedule == AutomationSchedule.DAILY) DAILY_GRACE_MS else HOURLY_GRACE_MS
        return if (skipMissed && late > allowed) AutomationDecision.Skip(quiet = false) else AutomationDecision.Run
    }

    /** After days without a run, today's run is judged by today's time, not by the first one that was missed. */
    private fun latestDue(task: AutomationTask, planned: ZonedDateTime, now: ZonedDateTime): Long {
        val plannedMs = planned.toInstant().toEpochMilli()
        if (task.schedule == AutomationSchedule.HOURLY) {
            val nowMs = now.toInstant().toEpochMilli()
            return nowMs - (nowMs - plannedMs) % HOUR_MS
        }
        val today = now.withHour(task.hour).withMinute(task.minute).withSecond(0).withNano(0)
        val latest = if (today.isAfter(now)) today.minusDays(1) else today
        return maxOf(plannedMs, latest.toInstant().toEpochMilli())
    }

    companion object {
        private const val HOUR_MS = 60 * 60_000L
        /** Android rarely starts work on the minute, so a short delay is not a missed run. */
        const val DAILY_GRACE_MS = HOUR_MS
        const val HOURLY_GRACE_MS = 15 * 60_000L
    }
}

sealed interface AutomationDecision {
    data object Run : AutomationDecision
    data class WaitUntil(val time: ZonedDateTime) : AutomationDecision
    data class Skip(val quiet: Boolean) : AutomationDecision
}

internal val AutomationTask.repeats get() = schedule == AutomationSchedule.HOURLY || schedule == AutomationSchedule.DAILY

internal const val WAITING_FOR_QUIET_HOURS = "Waiting for quiet hours to end"

internal fun AutomationTask.waitsForQuietHours(now: Long): Boolean =
    lastStatus == AutomationStatus.QUEUED && lastMessage == WAITING_FOR_QUIET_HOURS && nextRunAt?.let { it > now } == true

internal val AppSettings.automationPolicy get() =
    AutomationPolicy(skipMissedAutomations, automationQuietHours, automationQuietStart, automationQuietEnd)
