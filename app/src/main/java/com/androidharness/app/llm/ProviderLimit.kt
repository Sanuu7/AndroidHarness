package com.androidharness.app.llm

/** The provider refuses work until a limit resets. [retryAfterSeconds] is its own wait, when it named one. */
data class ProviderLimit(val retryAfterSeconds: Long? = null)

private val unpaidCodes = setOf("insufficient_quota", "credit_balance_too_low", "billing_hard_limit_reached")
private val unpaidText = Regex("insufficient (?:credits|balance|funds)|credit balance.{0,20}(?:low|exhausted)", RegexOption.IGNORE_CASE)
private val limitCodes = setOf("rate_limit_exceeded", "rate_limit_error", "resource_exhausted")
private val tooLargeText = Regex("(?:request|prompt|input) (?:is )?too large", RegexOption.IGNORE_CASE)

/**
 * The limit behind [failure], or null when waiting cannot help: a rejected key, empty
 * credits, or one request larger than the whole allowance. Empty credits with an
 * explicit reset time still count, because then the provider says waiting helps.
 */
internal fun providerLimit(failure: StreamEvent.Failure): ProviderLimit? {
    failure.limit?.let { return it }
    if (failure.code == 401 || failure.code == 403 || tooLargeText.containsMatchIn(failure.message)) return null
    val code = failure.errorCode?.lowercase()
    val asked = failure.retryAfterSeconds?.takeIf { it > 0 }
    if (failure.code == 402 || code in unpaidCodes || unpaidText.containsMatchIn(failure.message)) return asked?.let(::ProviderLimit)
    val limited = failure.code == 429 || (failure.code == null && code in limitCodes) ||
        fallbackFailureKind(failure) == FallbackFailureKind.QUOTA
    return if (limited) ProviderLimit(asked) else null
}

/** The same check for a request that threw instead of reporting a failure event. */
internal fun providerLimit(cause: Throwable?): ProviderLimit? =
    generateSequence(cause) { it.cause }.take(8).filterIsInstance<ApiException>().firstOrNull()?.let {
        providerLimit(StreamEvent.Failure(it.message.orEmpty(), it.code, it.errorCode, retryAfterSeconds = it.retryAfterSeconds))
    }

/** Several routes hit a limit: the first one to reset decides when trying again makes sense. */
internal fun earliestLimit(first: ProviderLimit?, second: ProviderLimit?): ProviderLimit? =
    if (first == null || second == null) first ?: second
    else ProviderLimit(listOfNotNull(first.retryAfterSeconds, second.retryAfterSeconds).minOrNull())
