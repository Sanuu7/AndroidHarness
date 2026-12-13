package com.kyrope.ahr.data

import kotlinx.serialization.Serializable

/**
 * How much web research a Chat turn may do. The limit counts distinct result
 * URLs across the whole turn, not a single request, so a large budget can be
 * spent over several focused searches. AUTO leaves the amount to the model.
 */
@Serializable
enum class SearchDepth(val maxSources: Int?) {
    OFF(0),
    INSTANT(5),
    DEEP(20),
    AUTO(null),
    DEEP_RESEARCH(50),
    MAX_RESEARCH(100),
    /** User-selected search allowance; its exact size lives in AppSettings. */
    CUSTOM(null);

    companion object {
        const val CUSTOM_SEARCH_MIN = 5
        const val CUSTOM_SEARCH_MAX = 300
        const val CUSTOM_SEARCH_DEFAULT = 25

        fun fromStored(value: String?): SearchDepth =
            entries.firstOrNull { it.name == value } ?: AUTO

        fun clampCustomCount(value: Int): Int = value.coerceIn(CUSTOM_SEARCH_MIN, CUSTOM_SEARCH_MAX)

        /** The prompt states an exact whole number, never a percentage. */
        fun requiredCustomSearches(value: Int): Int = clampCustomCount(value) * 4 / 5
    }
}
