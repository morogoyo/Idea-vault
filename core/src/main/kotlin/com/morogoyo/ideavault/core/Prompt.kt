package com.morogoyo.ideavault.core

enum class PromptType {
    CONTEXT,
    NEXT_STEP,
    PRIORITY,
    PROJECT_SUGGESTION,
}

enum class PromptState {
    OPEN,
    SNOOZED,
    SKIPPED,
    DISMISSED,
    ANSWERED,
}

data class Prompt(
    val id: String,
    val ideaId: IdeaId,
    val type: PromptType,
    val question: String,
    val state: PromptState = PromptState.OPEN,
    val snoozeUntilEpochMs: Long? = null,
    val answer: String? = null,
    val shownCount: Int = 0,
    val lastShownAtEpochMs: Long? = null,
    val createdAtEpochMs: Long = 0L,
) {
    init {
        require(id.isNotBlank()) { "Prompt id must not be blank" }
        require(question.isNotBlank()) { "Prompt question must not be blank" }
        require(shownCount >= 0) { "shownCount must be >= 0" }
        require(createdAtEpochMs >= 0) { "createdAtEpochMs must be >= 0" }
    }

    fun isDismissedForever(): Boolean = state == PromptState.DISMISSED

    fun isAnswered(): Boolean = state == PromptState.ANSWERED
}
