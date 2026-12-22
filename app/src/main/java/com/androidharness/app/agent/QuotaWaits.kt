package com.androidharness.app.agent

import com.androidharness.app.llm.ProviderLimit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable

/** A goal holding still until its provider's usage limit resets. Saved with the goal so the chat can show it. */
@Serializable
data class QuotaWait(
    /** The run that hit the limit; a newer run in the chat ends the wait. */
    val runId: String,
    /** When the next try starts, in wall-clock milliseconds. */
    val until: Long,
    val attempt: Int = 1,
    /** When the first try of this streak failed. */
    val since: Long = until,
)

/** A request that ended on a usage limit, for callers that report failures as exceptions. */
internal class ProviderLimited(message: String, val limit: ProviderLimit?, val recoverable: Boolean = false) : IllegalStateException(message)

/**
 * Decides when a goal that ran out of quota tries again, and lets only one chat at a
 * time try a provider so several goals do not all spend a request on the same limit.
 * Lives in memory: once the process is gone, the user resumes the goal by hand.
 */
internal class QuotaWaits(
    private val now: () -> Long = System::currentTimeMillis,
    private val jitter: () -> Double = Math::random,
) {
    sealed interface Plan {
        data class Wait(val wait: QuotaWait) : Plan
        /** The limit outlasts [MAX_WAIT_MS], so waiting on is not worth it. */
        data object GiveUp : Plan
    }

    private val streaks = mutableMapOf<String, QuotaWait>()
    private val nextTry = mutableMapOf<String, Long>()
    /** Provider id to the chat trying it right now. */
    private val trying = MutableStateFlow<Map<String, String>>(emptyMap())

    /** Never earlier than the provider asked; without its own time, the gaps grow up to an hour. */
    @Synchronized fun plan(sid: String, providerId: String, runId: String, limit: ProviderLimit): Plan {
        val at = now()
        val last = streaks[sid]
        val attempt = (last?.attempt ?: 0) + 1
        val since = last?.since ?: at
        val asked = limit.retryAfterSeconds?.takeIf { it > 0 }?.let { it * 1_000 }
        val gap = when {
            asked == null -> step(attempt)
            // A short wait that did not help once is not trusted a second time.
            else -> maxOf(asked, if (attempt == 1) MIN_WAIT_MS else step(attempt - 1))
        }
        release(sid)
        if (at + gap - since > MAX_WAIT_MS) {
            streaks.remove(sid)
            return Plan.GiveUp
        }
        val until = at + gap + (jitter() * minOf(gap / 10, MAX_JITTER_MS)).toLong()
        nextTry[providerId] = until
        return Plan.Wait(QuotaWait(runId, until, attempt, since).also { streaks[sid] = it })
    }

    /** True between a planned wait and the provider's next answer. */
    @Synchronized fun recovering(sid: String): Boolean = sid in streaks

    /**
     * Takes the provider for one try. While another chat is trying it, this suspends; if that
     * try failed too, returns the time to wait for instead. Null means go ahead.
     */
    suspend fun enter(sid: String, providerId: String): Long? {
        var queued = false
        while (true) {
            synchronized(this) {
                val holder = trying.value[providerId]
                if (holder == null || holder == sid) {
                    nextTry[providerId]?.takeIf { queued && it > now() }?.let { return it }
                    trying.value += providerId to sid
                    return null
                }
            }
            queued = true
            trying.first { providerId !in it }
        }
    }

    /** The provider replied, so the limit is over for this chat and for others waiting on it. */
    @Synchronized fun answered(sid: String) {
        if (streaks.remove(sid) == null) return
        trying.value.filterValues { it == sid }.keys.forEach(nextTry::remove)
        release(sid)
    }

    @Synchronized fun release(sid: String) {
        if (sid in trying.value.values) trying.value = trying.value.filterValues { it != sid }
    }

    @Synchronized fun forget(sid: String) {
        streaks.remove(sid)
        release(sid)
    }

    private fun step(attempt: Int): Long = STEPS_MIN[(attempt - 1).coerceIn(0, STEPS_MIN.lastIndex)] * 60_000

    companion object {
        const val MAX_WAIT_MS = 24 * 60 * 60_000L
        private const val MIN_WAIT_MS = 30_000L
        private const val MAX_JITTER_MS = 60_000L
        private val STEPS_MIN = longArrayOf(5, 10, 20, 40, 60)
    }
}
