package com.kyrope.ahr.core

import kotlinx.serialization.Serializable

/** The kind of model output preserved in an ordered activity segment. */
@Serializable
enum class ActivitySegmentKind {
    /** Hidden model reasoning shown in a thinking block. */
    REASONING,

    /** Visible model text. A committed parent with tools treats this as commentary. */
    TEXT,
}

/**
 * One ordered piece of a model response.
 *
 * Providers may interleave reasoning and visible text in one response. Keeping the
 * boundaries here means a renewed reasoning span always becomes its own block and
 * commentary already shown on screen is never folded into that later block.
 */
@Serializable
data class ActivitySegment(
    val kind: ActivitySegmentKind,
    val text: String,
    /** Time spent receiving this reasoning span, when it can be measured. */
    val durationMs: Long = 0,
)

/** Merge adjacent segments of the same kind while preserving their order and text. */
internal fun mergeActivitySegments(segments: List<ActivitySegment>): List<ActivitySegment> {
    val merged = ArrayList<ActivitySegment>(segments.size)
    for (segment in segments) {
        if (segment.text.isEmpty()) continue
        val previous = merged.lastOrNull()
        if (previous != null && previous.kind == segment.kind) {
            merged[merged.lastIndex] = previous.copy(
                text = previous.text + segment.text,
                durationMs = previous.durationMs + segment.durationMs,
            )
        } else {
            merged += segment
        }
    }
    return merged
}
