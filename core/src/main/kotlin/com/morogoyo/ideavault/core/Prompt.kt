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
) {
    init {
        require(id.isNotBlank()) { "Prompt id must not be blank" }
        require(question.isNotBlank()) { "Prompt question must not be blank" }
    }
}
