package com.morogoyo.ideavault.core.prompt

import com.morogoyo.ideavault.core.CaptureMode
import com.morogoyo.ideavault.core.Clock
import com.morogoyo.ideavault.core.Idea
import com.morogoyo.ideavault.core.IdGenerator
import com.morogoyo.ideavault.core.Prompt
import com.morogoyo.ideavault.core.PromptState
import com.morogoyo.ideavault.core.PromptType

/**
 * Assistive deferred enrichment. Prompts never interrupt capture.
 */
object PromptFrequency {
    const val MIN_AGE_AFTER_CAPTURE_MS: Long = 10L * 60L * 1000L
    const val MAX_SURFACED_PER_DAY: Int = 3
    const val MAX_SHOWS_PER_PROMPT: Int = 3
    const val MIN_RESHOW_GAP_MS: Long = 24L * 60L * 60L * 1000L
    const val SKIP_DELAY_MS: Long = 24L * 60L * 60L * 1000L
    const val SNOOZE_LATER_TODAY_MS: Long = 4L * 60L * 60L * 1000L
    const val SNOOZE_TOMORROW_MS: Long = 24L * 60L * 60L * 1000L
    const val SNOOZE_NEXT_WEEK_MS: Long = 7L * 24L * 60L * 60L * 1000L
}

class PromptScheduler(
    private val clock: Clock,
    private val ids: IdGenerator,
) {
    fun enqueueForIdea(idea: Idea): List<Prompt> {
        if (idea.deleted) return emptyList()
        val now = clock.nowEpochMs()
        return when {
            idea.title.isBlank() -> listOf(prompt(idea, PromptType.CONTEXT, titleQuestion(idea), now))
            idea.projectId == null -> listOf(prompt(idea, PromptType.PROJECT_SUGGESTION, "Add a project to this idea?", now))
            else -> listOf(prompt(idea, PromptType.NEXT_STEP, "What's the next step for this idea?", now))
        }
    }

    fun nextVisible(
        prompts: List<Prompt>,
        ideas: Map<com.morogoyo.ideavault.core.IdeaId, Idea>,
        nowEpochMs: Long,
        promptsEnabled: Boolean,
        surfacedToday: Int,
    ): Prompt? {
        if (!promptsEnabled) return null
        if (surfacedToday >= PromptFrequency.MAX_SURFACED_PER_DAY) return null
        return prompts
            .filter { prompt -> isEligible(prompt, ideas[prompt.ideaId], nowEpochMs) }
            .minByOrNull { it.createdAtEpochMs }
    }

    fun markShown(prompt: Prompt, nowEpochMs: Long): Prompt =
        prompt.copy(
            shownCount = prompt.shownCount + 1,
            lastShownAtEpochMs = nowEpochMs,
            state = if (prompt.shownCount + 1 >= PromptFrequency.MAX_SHOWS_PER_PROMPT) {
                PromptState.SNOOZED
            } else {
                PromptState.OPEN
            },
            snoozeUntilEpochMs = if (prompt.shownCount + 1 >= PromptFrequency.MAX_SHOWS_PER_PROMPT) {
                Long.MAX_VALUE
            } else {
                prompt.snoozeUntilEpochMs
            },
        )

    fun enrich(prompt: Prompt, answer: String): Prompt =
        prompt.copy(
            state = PromptState.ANSWERED,
            answer = answer.trim().ifBlank { prompt.answer },
            snoozeUntilEpochMs = null,
        )

    fun skip(prompt: Prompt, nowEpochMs: Long): Prompt =
        prompt.copy(
            state = PromptState.SKIPPED,
            snoozeUntilEpochMs = nowEpochMs + PromptFrequency.SKIP_DELAY_MS,
        )

    fun snooze(prompt: Prompt, untilEpochMs: Long): Prompt =
        prompt.copy(
            state = PromptState.SNOOZED,
            snoozeUntilEpochMs = untilEpochMs,
        )

    fun dismiss(prompt: Prompt): Prompt =
        prompt.copy(
            state = PromptState.DISMISSED,
            snoozeUntilEpochMs = null,
        )

    private fun isEligible(prompt: Prompt, idea: Idea?, nowEpochMs: Long): Boolean {
        if (idea == null || idea.deleted) return false
        if (prompt.state == PromptState.DISMISSED || prompt.state == PromptState.ANSWERED) return false
        if (nowEpochMs < idea.createdAtEpochMs + PromptFrequency.MIN_AGE_AFTER_CAPTURE_MS) return false
        val until = prompt.snoozeUntilEpochMs
        if (until != null && nowEpochMs < until) return false
        if (prompt.shownCount >= PromptFrequency.MAX_SHOWS_PER_PROMPT) return false
        val lastShown = prompt.lastShownAtEpochMs
        if (lastShown != null && nowEpochMs < lastShown + PromptFrequency.MIN_RESHOW_GAP_MS) return false
        return prompt.state == PromptState.OPEN ||
            prompt.state == PromptState.SNOOZED ||
            prompt.state == PromptState.SKIPPED
    }

    private fun prompt(idea: Idea, type: PromptType, question: String, now: Long): Prompt = Prompt(
        id = ids.nextId(),
        ideaId = idea.id,
        type = type,
        question = question,
        createdAtEpochMs = now,
    )

    private fun titleQuestion(idea: Idea): String = when (idea.mode) {
        CaptureMode.VOICE -> "Give this voice idea a short title?"
        CaptureMode.STYLUS -> "Give this handwritten idea a short title?"
        CaptureMode.TEXT -> "Give this idea a short title?"
    }
}
