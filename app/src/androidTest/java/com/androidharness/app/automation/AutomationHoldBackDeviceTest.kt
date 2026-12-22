package com.androidharness.app.automation

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.androidharness.app.HarnessApp
import com.androidharness.app.data.AppSettings
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Missed runs and quiet hours through the real worker. The workspace does not exist, so a run that starts ends as blocked. */
@RunWith(AndroidJUnit4::class)
class AutomationHoldBackDeviceTest {
    private val c = (InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as HarnessApp).container
    private lateinit var saved: AppSettings
    private val now = ZonedDateTime.now()
    private val dueAt = now.minusHours(3)
    private val task = AutomationTask(title = "Hold back", prompt = "Hold back", projectId = "missing", projectName = "Missing",
        providerId = "missing", model = "missing", schedule = AutomationSchedule.DAILY, hour = dueAt.hour, minute = dueAt.minute)

    @Before fun setUp(): Unit = runBlocking {
        saved = c.settings.settings.first()
        c.settings.setSkipMissedAutomations(false); c.settings.setAutomationQuietHours(false)
        withTimeout(30000) { c.automation.connection.first { it.connected } }
    }

    @After fun tearDown(): Unit = runBlocking {
        c.automation.delete(task.id)
        c.settings.setSkipMissedAutomations(saved.skipMissedAutomations)
        c.settings.setAutomationQuietTimes(saved.automationQuietStart, saved.automationQuietEnd)
        c.settings.setAutomationQuietHours(saved.automationQuietHours)
    }

    /** Saves the task as if its last run had come due three hours ago, then lets the app start what is waiting. */
    private fun missARun() {
        c.automation.save(task)
        c.automation.repository.updateTask(task.id) { it.copy(nextRunAt = dueAt.toInstant().toEpochMilli()) }
        c.automation.startWaiting()
    }

    private suspend fun awaitTask(check: (AutomationTask) -> Boolean): AutomationTask = withTimeout(30000) {
        while (c.automation.repository.task(task.id)?.let(check) != true) delay(50)
        c.automation.repository.task(task.id)!!
    }

    private suspend fun nextWork(): Long = withTimeout(10000) {
        val work = WorkManager.getInstance(c.appContext)
        fun info() = work.getWorkInfosForUniqueWork("automation-schedule-${task.id}").get().single()
        while (info().state != WorkInfo.State.ENQUEUED) delay(50)
        info().nextScheduleTimeMillis
    }

    @Test fun aLateRunStartsWhenPossibleByDefault(): Unit = runBlocking {
        missARun()
        val done = awaitTask { it.lastStatus == AutomationStatus.BLOCKED }
        assertEquals("Workspace was removed. Edit this schedule.", done.lastMessage)
        assertTrue(done.nextRunAt!! > System.currentTimeMillis())
    }

    @Test fun aMissedRunIsSkippedAndTheNextOneIsScheduled(): Unit = runBlocking {
        c.settings.setSkipMissedAutomations(true)
        missARun()
        val skipped = awaitTask { it.lastMessage?.startsWith("Skipped") == true }
        assertTrue(skipped.lastMessage!!.endsWith("because it was missed"))
        assertEquals(AutomationStatus.IDLE, skipped.lastStatus)
        assertNull(skipped.activeRun); assertNull(skipped.lastRunAt)
        assertTrue(c.automation.repository.history.value.none { it.taskId == task.id })
        val next = Instant.ofEpochMilli(skipped.nextRunAt!!).atZone(ZoneId.systemDefault())
        assertTrue(next.isAfter(ZonedDateTime.now())); assertEquals(dueAt.hour to dueAt.minute, next.hour to next.minute)
        assertEquals(skipped.nextRunAt, nextWork())
    }

    @Test fun aRunWaitsForQuietHoursAndStartsOnceTheyAreTurnedOff(): Unit = runBlocking {
        fun minutes(time: ZonedDateTime) = time.hour * 60 + time.minute
        c.settings.setAutomationQuietTimes(minutes(now.minusHours(4)), minutes(now.plusHours(2)))
        c.settings.setAutomationQuietHours(true)
        missARun()
        val waiting = awaitTask { it.lastMessage == WAITING_FOR_QUIET_HOURS }
        assertEquals(now.plusHours(2).withSecond(0).withNano(0).toInstant().toEpochMilli(), waiting.nextRunAt)
        assertNull(waiting.activeRun)
        assertEquals(waiting.nextRunAt, nextWork())
        // Opening the app again must not break the wait.
        c.automation.startWaiting()
        delay(1500)
        assertEquals(waiting, c.automation.repository.task(task.id))
        c.settings.setAutomationQuietHours(false)
        awaitTask { it.lastStatus == AutomationStatus.BLOCKED }
    }
}
