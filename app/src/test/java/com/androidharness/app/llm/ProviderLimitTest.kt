package com.androidharness.app.llm

import com.androidharness.app.agent.StreamRetrier
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ProviderLimitTest {
    private fun limit(message: String, code: Int? = null, error: String? = null, after: Long? = null, retryable: Boolean? = null) =
        providerLimit(StreamEvent.Failure(message, code, error, retryable, after))

    @Test fun `usage limits are recognized with their reset time`() {
        assertEquals(ProviderLimit(1_800), limit("Too many requests", 429, after = 1_800))
        assertEquals(ProviderLimit(), limit("Usage limit reached", 429, "usage_limit_reached", retryable = false))
        assertEquals(ProviderLimit(), limit("Rate limited", error = "rate_limit_error"))
        assertEquals(ProviderLimit(), limit("Quota exceeded for this key"))
        assertEquals(ProviderLimit(), limit("ChatGPT usage limit reached.", 429, "subscription_sharing_usage_limit_exceeded", retryable = false))
        // Gemini words its daily free limit like a billing problem, but it resets.
        assertEquals(ProviderLimit(), limit("You exceeded your current quota, please check your plan and billing details.", 429, "RESOURCE_EXHAUSTED"))
        val free = HarnessFreeLimit.normalize(StreamEvent.Failure("Free model usage limit reached", 429, retryAfterSeconds = 900))
        assertEquals(ProviderLimit(900), providerLimit(free))
    }

    @Test fun `failures that waiting cannot fix are not limits`() {
        assertNull(limit("Invalid key", 401))
        assertNull(limit("Forbidden: quota exceeded", 403))
        assertNull(limit("Your credit balance is too low", 400, "invalid_request_error"))
        assertNull(limit("Insufficient credits", 402))
        assertNull(limit("You exceeded your current quota", 429, "insufficient_quota"))
        assertNull(limit("Request too large for gpt on tokens per min: Limit 30000, Requested 45000", 429, "rate_limit_exceeded"))
        assertNull(limit("Internal error", 500))
        assertNull(limit("overloaded", 503))
        assertNull(limit("Connection reset"))
    }

    @Test fun `a billing error with its own reset time is worth waiting for`() {
        assertEquals(ProviderLimit(600), limit("Insufficient credits", 402, after = 600))
    }

    @Test fun `the earliest reset wins across routes`() {
        assertEquals(ProviderLimit(60), earliestLimit(ProviderLimit(60), ProviderLimit(900)))
        assertEquals(ProviderLimit(900), earliestLimit(ProviderLimit(), ProviderLimit(900)))
        assertEquals(ProviderLimit(900), earliestLimit(null, ProviderLimit(900)))
        assertNull(earliestLimit(null, null))
    }

    private suspend fun retry(stream: () -> kotlinx.coroutines.flow.Flow<StreamEvent>): Pair<Boolean?, ProviderLimit?> {
        var recoverable: Boolean? = null
        var limit: ProviderLimit? = null
        StreamRetrier.run(streamFor = stream, onAttemptStart = {}, hasOutput = { false }, handleEvent = {}, retryReason = { it },
            emitEvent = {}, sleep = {}, onTerminalFailure = { recoverable = it }, onLimit = { limit = it })
        return recoverable to limit
    }

    @Test fun `the retry layer reports the limit from events and exceptions`() = runBlocking {
        assertEquals(false to ProviderLimit(), retry { flowOf(StreamEvent.Failure("quota exhausted", 429, "quota_exceeded", false)) })
        assertEquals(true to ProviderLimit(120), retry { flow { throw ApiException(429, "slow down", 120) } })
        assertEquals(true to null, retry { flow { throw java.io.IOException("Connection reset") } })
        assertEquals(false to null, retry { flow { throw ApiException(401, "bad key") } })
    }
}
