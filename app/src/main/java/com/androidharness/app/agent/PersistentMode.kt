package com.androidharness.app.agent

/**
 * Universal Persistent Mode: an agent-managed loop that keeps a normal Code task running,
 * turn after turn, until a separate check says it is done.
 *
 * It is built on the goal loop ([GoalJudge]) rather than on provider features, so every
 * tool-capable model gets the same behavior: after each turn a separate check reads the
 * conversation and either ends the task or starts the next turn with what is still missing.
 * The loop needs no model support and no special prompt, and it stops when the task is done,
 * the goal's turns or the task budget run out, or the user stops the run.
 */
object PersistentMode {
    /**
     * Turns a task may take before the check stops continuing it: the most a goal allows,
     * so a long task is not cut short. The budget, a stop, or the task's own end finish it sooner.
     */
    const val TURN_LIMIT = GoalJudge.MAX_TURN_LIMIT

    /**
     * Whether a run starting in [RunManager.startRun] is a new user task that persistent mode
     * may turn into a goal. Resumes, subagent turns, goal turns and scheduled runs carry on with
     * what they already have; Plan mode and Chat conversations keep their own behavior.
     */
    fun isEligible(
        resume: Boolean,
        subagentContinuation: Boolean,
        goalContinuation: Boolean,
        automationRunId: String?,
        isChat: Boolean,
        isActMode: Boolean,
    ): Boolean = !resume && !subagentContinuation && !goalContinuation &&
        automationRunId == null && !isChat && isActMode

    /**
     * The goal persistent mode starts for [prompt], or null when this run keeps the goal it
     * already has (or gets none).
     *
     * A goal the user set with `/goal` is always kept, so an explicit goal is never replaced.
     * A goal persistent mode started for an earlier task is replaced by the new task, except
     * while it waits for the user's answer: a reply to a blocked task goes on as the same goal.
     */
    fun goalFor(prompt: String, existing: GoalState?, enabled: Boolean, eligible: Boolean): GoalState? {
        if (!enabled || !eligible) return null
        // A goal's own resume or continuation message carries on with that goal, not a new task.
        if (GoalJudge.isResume(prompt) || GoalJudge.checkpoint(prompt) != null) return null
        if (existing != null && (!existing.auto || existing.status == GoalState.Status.BLOCKED)) return null
        return goalText(prompt)?.let { GoalState(text = it, turnLimit = TURN_LIMIT, auto = true) }
    }

    /** The task as a goal: a goal kickoff gives the goal it wraps, and long prompts are cut to the goal limit. */
    fun goalText(prompt: String): String? {
        val text = (GoalJudge.kickoffGoal(prompt) ?: prompt).trim()
        return text.take(GoalJudge.MAX_GOAL_CHARS).trim().takeIf { it.isNotEmpty() }
    }
}
