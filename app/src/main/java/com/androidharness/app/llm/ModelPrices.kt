package com.androidharness.app.llm

/** Rough list prices ($ per 1M tokens) for common model families, backed by models.dev. */
object ModelPrices {
    data class Cost(
        val input: Double, // $/1M prompt tokens
        val output: Double, // $/1M completion tokens
        /** Cache-read multiplier vs input price (0.1x to 0.5x). */
        val cacheRead: Double = 0.25,
        /** Cache-write multiplier vs input price (1.0x to 1.25x). */
        val cacheWrite: Double = 1.0,
    )

    private val table = listOf(
        // prefix to the *input* (input $/M, output $/M, cache-read $/M multiplier, cache-write $/M multiplier)
        "claude-opus-4" to Cost(15.0, 75.0, cacheRead = 0.1, cacheWrite = 1.25),
        "claude-opus" to Cost(15.0, 75.0, cacheRead = 0.1, cacheWrite = 1.25),
        "claude-sonnet-4.5" to Cost(3.0, 15.0, cacheRead = 0.1, cacheWrite = 1.25),
        "claude-sonnet-4" to Cost(3.0, 15.0, cacheRead = 0.1, cacheWrite = 1.25),
        "claude-sonnet" to Cost(3.0, 15.0, cacheRead = 0.1, cacheWrite = 1.25),
        "claude-3-7-sonnet" to Cost(3.0, 15.0, cacheRead = 0.1, cacheWrite = 1.25),
        "claude-3-5-sonnet" to Cost(3.0, 15.0, cacheRead = 0.1, cacheWrite = 1.25),
        "claude-haiku" to Cost(0.80, 4.0, cacheRead = 0.1, cacheWrite = 1.25),
        "gpt-4o-mini" to Cost(0.15, 0.60, cacheRead = 0.5, cacheWrite = 1.0),
        "gpt-4o" to Cost(2.50, 10.0, cacheRead = 0.5, cacheWrite = 1.0),
        "gpt-4.1-mini" to Cost(0.40, 1.60, cacheRead = 0.5, cacheWrite = 1.0),
        "gpt-4.1" to Cost(2.0, 8.0, cacheRead = 0.5, cacheWrite = 1.0),
        "gpt-5-mini" to Cost(0.25, 2.0, cacheRead = 0.25, cacheWrite = 1.0),
        "gpt-5" to Cost(1.25, 10.0, cacheRead = 0.25, cacheWrite = 1.0),
        "o1-mini" to Cost(1.10, 4.40, cacheRead = 0.5, cacheWrite = 1.0),
        "o1" to Cost(15.0, 60.0, cacheRead = 0.5, cacheWrite = 1.0),
        "o3-mini" to Cost(1.10, 4.40, cacheRead = 0.5, cacheWrite = 1.0),
        "o3" to Cost(10.0, 40.0, cacheRead = 0.5, cacheWrite = 1.0),
        "o4-mini" to Cost(1.10, 4.40, cacheRead = 0.5, cacheWrite = 1.0),
        "gemini-2.5-flash" to Cost(0.30, 2.50, cacheRead = 0.25, cacheWrite = 1.0),
        "gemini-2.5-pro" to Cost(1.25, 10.0, cacheRead = 0.25, cacheWrite = 1.0),
        "gemini-2.0-flash" to Cost(0.10, 0.40, cacheRead = 0.25, cacheWrite = 1.0),
        "gemini-1.5-pro" to Cost(1.25, 5.0, cacheRead = 0.25, cacheWrite = 1.0),
        "gemini-1.5-flash" to Cost(0.075, 0.30, cacheRead = 0.25, cacheWrite = 1.0),
        "deepseek-chat" to Cost(0.28, 0.42, cacheRead = 0.25, cacheWrite = 1.0),
        "deepseek-v3" to Cost(0.28, 0.42, cacheRead = 0.25, cacheWrite = 1.0),
        "deepseek-r1" to Cost(0.55, 2.19, cacheRead = 0.25, cacheWrite = 1.0),
        // DeepSeek V4.1 list rates are the peak rates; off-peak is half.
        "deepseek-v4.1" to Cost(0.30, 1.20, cacheRead = 0.02, cacheWrite = 1.0),
        "llama-3.3-70b" to Cost(0.59, 0.79, cacheRead = 0.25, cacheWrite = 1.0),
        "llama-3.1-8b" to Cost(0.05, 0.08, cacheRead = 0.25, cacheWrite = 1.0),
        "llama-3.1-70b" to Cost(0.59, 0.79, cacheRead = 0.25, cacheWrite = 1.0),
        "llama-3.1-405b" to Cost(2.50, 5.0, cacheRead = 0.25, cacheWrite = 1.0),
        "qwen3" to Cost(0.30, 1.20, cacheRead = 0.25, cacheWrite = 1.0),
        "qwen-2.5-coder" to Cost(0.30, 1.20, cacheRead = 0.25, cacheWrite = 1.0),
        "mistral-large" to Cost(2.0, 6.0, cacheRead = 0.25, cacheWrite = 1.0),
        "mistral-small" to Cost(0.20, 0.60, cacheRead = 0.25, cacheWrite = 1.0),
        "codestral" to Cost(0.30, 0.90, cacheRead = 0.25, cacheWrite = 1.0),
        "grok-2" to Cost(2.0, 10.0, cacheRead = 0.25, cacheWrite = 1.0),
        "grok-beta" to Cost(5.0, 15.0, cacheRead = 0.25, cacheWrite = 1.0),
    )

    fun costFor(model: String, providerKey: String? = null): Cost {
        if (com.androidharness.app.local.LocalModelCatalog.isLocal(model)) return Cost(0.0, 0.0, 0.0, 0.0)
        // Zen's free lane bills nothing whatever the live catalog says; the
        // suffix check runs before any catalog or family-table match so
        // deepseek-v4.1-flash-free cannot inherit paid deepseek-v4.1 rates
        // through findCost's substring fallback or the table's prefix match.
        if (model.endsWith("-free", ignoreCase = true)) return Cost(0.0, 0.0, 0.0, 0.0)
        // 1. Check live / cached ModelsDev catalog
        ModelsDev.findCost(providerKey, model)?.let {
            val cr = if (it.input > 0) (it.cacheRead / it.input) else 0.25
            val cw = if (it.input > 0) (it.cacheWrite / it.input) else 1.0
            return Cost(it.input, it.output, cr, cw)
        }

        // 2. Check offline static table
        val normalized = model.lowercase().replace(":", "-").replace("/", "-")
        val hit = table.firstOrNull { (prefix, _) ->
            val pNorm = prefix.lowercase().replace(":", "-").replace("/", "-")
            normalized.contains(pNorm) || pNorm.contains(normalized)
        }?.second
        if (hit != null) return hit

        // 3. Fallback heuristic based on model name keywords
        return when {
            normalized.contains("free") ->
                Cost(input = 0.0, output = 0.0, cacheRead = 0.0, cacheWrite = 0.0)
            normalized.contains("flash") || normalized.contains("mini") || normalized.contains("nano") || normalized.contains("8b") ->
                Cost(input = 0.15, output = 0.60, cacheRead = 0.25, cacheWrite = 1.0)
            normalized.contains("opus") || normalized.contains("large") || normalized.contains("max") || normalized.contains("405b") ->
                Cost(input = 5.0, output = 25.0, cacheRead = 0.25, cacheWrite = 1.0)
            normalized.contains("pro") || normalized.contains("sonnet") || normalized.contains("r1") || normalized.contains("70b") ->
                Cost(input = 1.5, output = 6.0, cacheRead = 0.25, cacheWrite = 1.0)
            else ->
                Cost(input = 0.50, output = 2.0, cacheRead = 0.25, cacheWrite = 1.0)
        }
    }

    /** Estimated cost in USD based on live catalog prices or standard rates. */
    fun estimate(
        model: String,
        totalInputTokens: Long,
        outputTokens: Long,
        cachedTokens: Long = 0,
        cacheWriteTokens: Long = 0,
        providerKey: String? = null,
    ): Double? {
        val cost = costFor(model, providerKey)
        val uncached = (totalInputTokens - cachedTokens - cacheWriteTokens).coerceAtLeast(0)
        return (uncached / 1_000_000.0 * cost.input) +
            (cachedTokens / 1_000_000.0 * cost.input * cost.cacheRead) +
            (cacheWriteTokens / 1_000_000.0 * cost.input * cost.cacheWrite) +
            (outputTokens / 1_000_000.0 * cost.output)
    }

    /** DeepSeek bills peak hours at double the off-peak rate. The window is UTC. */
    internal fun deepSeekOffPeak(atMillis: Long): Boolean {
        val utc = java.time.Instant.ofEpochMilli(atMillis).atZone(java.time.ZoneOffset.UTC)
        val weekday = utc.dayOfWeek.value in 1..5
        return !weekday || (utc.hour !in 1..3 && utc.hour !in 6..9)
    }

    private fun isDeepSeek(model: String) = model.contains("deepseek", ignoreCase = true)

    /** Live cost for a request that just happened. */
    fun estimateAt(
        model: String,
        totalInputTokens: Long,
        outputTokens: Long,
        cachedTokens: Long = 0,
        cacheWriteTokens: Long = 0,
        providerKey: String? = null,
        atMillis: Long,
    ): Double? {
        val base = estimate(model, totalInputTokens, outputTokens, cachedTokens, cacheWriteTokens, providerKey)
            ?: return null
        return if (isDeepSeek(model) && deepSeekOffPeak(atMillis)) base * 0.5 else base
    }

    /**
     * Cost for tokens aggregated over time. [peakInputTokens] and friends are
     * the subsets that fell inside the peak window; the rest are billed at half.
     * Non-DeepSeek models ignore the split and use list prices for everything.
     */
    fun estimateSplit(
        model: String,
        totalInputTokens: Long,
        outputTokens: Long,
        cachedTokens: Long = 0,
        cacheWriteTokens: Long = 0,
        peakInputTokens: Long = 0,
        peakOutputTokens: Long = 0,
        peakCachedTokens: Long = 0,
        peakCacheWriteTokens: Long = 0,
        providerKey: String? = null,
    ): Double? {
        val base = estimate(model, totalInputTokens, outputTokens, cachedTokens, cacheWriteTokens, providerKey)
            ?: return null
        if (!isDeepSeek(model)) return base
        val offInput = (totalInputTokens - peakInputTokens).coerceAtLeast(0)
        val offOutput = (outputTokens - peakOutputTokens).coerceAtLeast(0)
        val offCached = (cachedTokens - peakCachedTokens).coerceAtLeast(0)
        val offCacheWrite = (cacheWriteTokens - peakCacheWriteTokens).coerceAtLeast(0)
        if (offInput == 0L && offOutput == 0L && offCached == 0L && offCacheWrite == 0L) return base
        val offPeakCost = estimate(model, offInput, offOutput, offCached, offCacheWrite, providerKey) ?: return base
        return base - offPeakCost * 0.5
    }
}
