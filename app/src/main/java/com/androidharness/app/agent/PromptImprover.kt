package com.androidharness.app.agent

import com.androidharness.app.core.ChatMessage
import com.androidharness.app.core.Role
import com.androidharness.app.llm.LlmProvider
import com.androidharness.app.llm.ProviderConfig
import com.androidharness.app.llm.RequestOptions
import com.androidharness.app.llm.StreamEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.transform
import kotlinx.coroutines.withContext

/**
 * Rewrites a typed draft into a clearer prompt, keeping the writer's intent.
 *
 * This is a preview helper, not a send path: the result goes back to the
 * composer for the user to accept or reject, so a rewrite that drifts costs
 * one glance rather than a wrong turn. The prompt forbids invented
 * requirements, and the caller keeps the original text until it is accepted.
 */
object PromptImprover {
    /** Above this the request is refused instead of truncating what the user wrote. */
    const val MAX_INPUT_CHARS = 6_000

    private const val MAX_OUTPUT_TOKENS = 4_000

    internal val PROMPT = """
        You are a prompt editor. You receive one message a person typed into a chat with an AI agent, and you return the version they would have written after thinking for thirty seconds. You never answer the message.

        What makes the rewrite better:
        - The ask comes first, as one direct imperative sentence.
        - Context is grouped after the ask, in the order it matters.
        - Constraints and the expected result are stated once, next to what they constrain.
        - Hedging, greetings, apologies, repetition and self-correction are gone.
        - Every specific survives unchanged: names, versions, numbers, paths, commands, code, quotes, links and emoji.

        Hard rules:
        - Change no requirement. Never add a step, format, tool, file, timeframe or success criterion the person did not write.
        - Use the person's own terms for their problem. Do not rename their concept or swap in jargon.
        - Keep the draft's language, script and level of formality, and keep first person if the draft uses it.
        - Keep genuine ambiguity ambiguous. If the draft allows two readings, keep wording that allows both instead of picking one.
        - If the draft is already short and clear, return it almost unchanged and fix only grammar and spelling.
        - Keep the formatting the person used. Add no new headings, emoji or lists.
        - Never answer, never explain, and add no title, label, preamble, closing line or next steps.
        - Never wrap the result in quotes or a code fence.

        Examples:
        1. Draft: "hey so the settings page keeps crashing when i tap dark mode, been happening for days, can u fix it pls"
           Rewrite: "Fix the settings page crash that happens when I tap dark mode."
        2. Draft: "i want the export to include images and also the chat title, and old chats should work too"
           Rewrite: "Update the export so it includes images and the chat title, and works for old chats as well."

        The examples are in English only for brevity; always write the rewrite in the draft's own language.
    """.trimIndent()

    /** The shape the rewrite should take; see [com.androidharness.app.data.PromptImproveStyle]. */
    internal fun styleRule(style: com.androidharness.app.data.PromptImproveStyle): String = when (style) {
        com.androidharness.app.data.PromptImproveStyle.BALANCED ->
            "Length: about the draft's length. Tighten wording and order; do not pad and do not cut content."
        com.androidharness.app.data.PromptImproveStyle.SHORTER ->
            "Length: clearly shorter than the draft, about half when possible. Remove greetings, filler, repetition and hedging, but keep every requirement, name and number."
        com.androidharness.app.data.PromptImproveStyle.STRUCTURED ->
            "Shape: one lead line with the request, then a short list for the parts, constraints and expected output the draft already contains. Never invent a section."
    }

    /**
     * Builds the system prompt. Custom instructions are appended by default, so
     * the rules that protect intent and detail still win; replacing them is the
     * explicit opt-in, and then the text is the whole prompt.
     */
    internal fun systemPrompt(
        style: com.androidharness.app.data.PromptImproveStyle,
        customInstructions: String = "",
        replaceInstructions: Boolean = false,
    ): String {
        val extra = customInstructions.trim().take(com.androidharness.app.data.AppSettings.MAX_PROMPT_IMPROVE_INSTRUCTIONS)
        if (replaceInstructions && extra.isNotEmpty()) return extra
        val base = PROMPT + "\n\n" + styleRule(style)
        if (extra.isEmpty()) return base
        return base + "\n\nAdditional instructions from the user. Follow them for tone, structure and wording; the hard rules above still win:\n" + extra
    }

    /**
     * Streams one rewrite of [draft]. Retries transient failures and stalls once
     * per attempt budget so a flaky connection does not lose the typed text.
     */
    suspend fun improve(
        provider: LlmProvider,
        config: ProviderConfig,
        apiKey: String,
        draft: String,
        style: com.androidharness.app.data.PromptImproveStyle = com.androidharness.app.data.PromptImproveStyle.BALANCED,
        customInstructions: String = "",
        replaceInstructions: Boolean = false,
        stallTimeoutMs: Long = 60_000,
    ): String = withContext(Dispatchers.IO) {
        require(draft.isNotBlank()) { "Type a prompt first." }
        require(draft.length <= MAX_INPUT_CHARS) { "This prompt is too long to improve." }
        val system = systemPrompt(style, customInstructions, replaceInstructions)
        var cfg = config
        val text = StringBuilder()
        var finishReason: String? = null
        var done = false
        val options = RequestOptions(maxOutputTokens = MAX_OUTPUT_TOKENS, thinking = ThinkingLevel.OFF)
        val failure = StreamRetrier.run(
            streamFor = {
                provider.streamChat(cfg, apiKey, system,
                    listOf(ChatMessage(role = Role.USER, text = draft)), emptyList(), options)
                    .transform { batch ->
                        fun flatten(e: StreamEvent): List<StreamEvent> =
                            if (e is StreamEvent.Batch) e.events.flatMap(::flatten) else listOf(e)
                        flatten(batch).forEach { emit(it) }
                    }
            },
            onAttemptStart = { text.clear(); finishReason = null; done = false },
            hasOutput = { text.isNotEmpty() },
            handleEvent = { e ->
                when (e) {
                    is StreamEvent.TextDelta -> text.append(e.text)
                    is StreamEvent.Done -> { finishReason = e.finishReason; done = true }
                    is StreamEvent.ProviderChanged -> cfg = e.config
                    is StreamEvent.ToolCallReady, is StreamEvent.ToolCallBatch ->
                        error("The model called a tool instead of rewriting the prompt. Try another model.")
                    else -> Unit
                }
                check(text.length <= 16_000) { "The rewrite was too long. Try a shorter prompt." }
            },
            retryReason = { it },
            emitEvent = { },
            stallTimeoutMs = stallTimeoutMs,
            firstOutputTimeoutMs = StreamRetrier.firstOutputWindow(stallTimeoutMs, options, cfg),
            retryStalls = !StreamRetrier.selfHosted(cfg),
        )
        if (failure != null) error(failure)
        check(done) { "The model stopped before it finished the rewrite. Try again." }
        check(finishReason?.lowercase() !in listOf("length", "max_tokens", "content_filter", "tool_calls", "tool_use")) {
            "The rewrite was cut off. Make the prompt shorter or pick another model."
        }
        val result = clean(text.toString(), draft)
        check(result.isNotEmpty()) { "The model returned nothing. Try again." }
        result
    }

    /** Drops a code fence, quotes or an echoed label a model may wrap around the whole prompt. */
    internal fun clean(raw: String, draft: String = ""): String {
        var out = raw.trim()
        val fence = Regex("^```[\\w-]*\\n([\\s\\S]*?)\\n?```$")
        fence.find(out)?.let { out = it.groupValues[1].trim() }
        val label = Regex("^(rewrite|rewritten prompt|improved prompt|better prompt|prompt|改写|重写|优化|提示词)\\s*[:：]\\s*", RegexOption.IGNORE_CASE)
        // A label the person wrote themselves is part of their prompt, not an echo.
        if (label.find(draft.trim()) == null) label.find(out)?.let { out = out.substring(it.range.last + 1).trim() }
        val quoted = out.length > 3 && (out.first() == '"' || out.first() == '“') && (out.last() == '"' || out.last() == '”')
        if (quoted) out = out.substring(1, out.length - 1).trim()
        return out
    }
}
