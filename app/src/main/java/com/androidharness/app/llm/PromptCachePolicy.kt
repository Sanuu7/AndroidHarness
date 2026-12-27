package com.androidharness.app.llm

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Optional session routing hints are endpoint-specific, not an OpenAI-compatible capability. */
internal object PromptCachePolicy {
    // OpenAI documents prompt_cache_key; OpenRouter accepts it for sticky routing:
    // https://developers.openai.com/api/docs/guides/prompt-caching
    // https://openrouter.ai/docs/guides/best-practices/prompt-caching
    // Other gateways may cache prompts automatically but reject these request fields (#42).
    fun supportsKey(baseUrl: String): Boolean = when (baseUrl.toHttpUrlOrNull()?.host) {
        "api.openai.com", "openrouter.ai" -> true
        else -> false
    }

    /**
     * GPT-6.2+ Responses models append top-level `instructions` after `input`,
     * beyond eligible cache breakpoints, and bill those tokens at the uncached
     * input rate on every request. Reusable guidance belongs in the first
     * `developer` message in `input` instead, where prefix matching can reuse
     * it. Older models keep the existing top-level instructions shape.
     * https://developers.openai.com/api/docs/guides/prompt-caching#how-prefix-matching-works
     */
    fun instructionsAsDeveloperMessage(model: String): Boolean {
        val id = model.substringAfterLast('/').trim().lowercase()
        val match = Regex("""^gpt-(\d+)(?:\.(\d+))?""").find(id) ?: return false
        val major = match.groupValues[1].toIntOrNull() ?: return false
        val minor = match.groupValues[2].toIntOrNull() ?: 0
        return major > 6 || (major == 6 && minor >= 2)
    }
}
