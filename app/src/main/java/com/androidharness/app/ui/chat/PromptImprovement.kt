package com.androidharness.app.ui.chat

/**
 * One preview of a rewritten draft. Null in [ChatUiState] while the sheet is
 * closed; the composer keeps the original text until the rewrite is accepted.
 */
data class PromptImprovementUi(
    val original: String = "",
    val improved: String = "",
    val busy: Boolean = false,
    val error: String? = null,
) {
    val ready: Boolean get() = improved.isNotBlank() && !busy && error == null
}
