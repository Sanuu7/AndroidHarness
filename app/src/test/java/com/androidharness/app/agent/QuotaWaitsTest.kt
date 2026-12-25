package com.androidharness.app.agent

import com.androidharness.app.llm.ProviderLimit
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.*
import org.junit.Test

class QuotaWaitsTest {
    private val minute = 60_000L
    private var clock = 1_000_000L
    private val waits = QuotaWaits(now = { clock }, jitter = { 0.0 })

    private fun plan(sid: String = "a", provider: String = "p", after: Long? = null) =
        waits.plan(sid, provider, "run", ProviderLimit(after))
    private fun QuotaWaits.Plan.until() = (this as QuotaWaits.Plan.Wait).wait.until

    @Test fun `unknown resets back off up to an hour`() {
        val gaps = (1..7).map { plan().until().let { until -> (until - clock).also { clock = until } } / minute }
        assertEquals(listOf(5L, 10L, 20L, 40L, 60L, 60L, 60L), gaps)
    }

    @Test fun `the provider's own wait is never cut short`() {
        for (seconds in listOf(45L, 3_600L, 20 * 3_600L)) {
            waits.forget("a")
            assertEquals(clock + seconds * 1_000, plan(after = seconds).until())
        }
        val jittered = QuotaWaits(now = { clock }, jitter = { 0.99 })
        val until = (jittered.plan("a", "p", "r", ProviderLimit(3_600)) as QuotaWaits.Plan.Wait).wait.until
        assertTrue(until - clock in 3_600_000..3_660_000)
    }

    @Test fun `tiny waits get a floor and do not loop quickly`() {
        assertEquals(clock + 30_000, plan(after = 1).until())
        assertEquals(clock + 5 * minute, plan(after = 1).until())
        assertEquals(clock + 10 * minute, plan(after = 1).until())
    }

    @Test fun `limits beyond a day stop the goal`() {
        assertEquals(QuotaWaits.Plan.GiveUp, plan(after = 25 * 3_600))
        assertFalse(waits.recovering("a"))
    }

    @Test fun `an unknown limit is given up after a day of tries`() {
        val start = clock
        var tries = 0
        while (true) {
            val next = plan() as? QuotaWaits.Plan.Wait ?: break
            clock = next.wait.until
            assertTrue(++tries < 40)
        }
        assertTrue(clock - start in 22 * 60 * minute..24 * 60 * minute)
    }

    @Test fun `an answer starts the next limit from the beginning`() {
        plan(); plan()
        assertTrue(waits.recovering("a"))
        waits.answered("a")
        assertFalse(waits.recovering("a"))
        assertEquals(1, (plan() as QuotaWaits.Plan.Wait).wait.attempt)
    }

    @Test fun `one chat tries a provider while the others hold`() = runBlocking {
        plan("a"); plan("b")
        clock += 10 * minute
        assertNull(waits.enter("a", "p"))
        val other = async { waits.enter("b", "p") }
        repeat(5) { yield() }
        assertFalse(other.isCompleted)
        // Another provider is not held up.
        assertNull(waits.enter("c", "q"))
        val moved = plan("a").until()
        assertEquals(moved, other.await())
    }

    @Test fun `a working try lets the next chat go ahead`() = runBlocking {
        plan("a"); plan("b")
        clock += 10 * minute
        assertNull(waits.enter("a", "p"))
        val other = async { waits.enter("b", "p") }
        repeat(5) { yield() }
        waits.answered("a")
        assertNull(other.await())
    }

    @Test fun `stopping the chat that is trying frees the provider`() = runBlocking {
        plan("a"); plan("b")
        clock += 10 * minute
        waits.enter("a", "p")
        val other = async { waits.enter("b", "p") }
        repeat(5) { yield() }
        waits.forget("a")
        assertNull(other.await())
    }
}
