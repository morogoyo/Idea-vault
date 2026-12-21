package com.morogoyo.ideavault.core.prompt

import com.morogoyo.ideavault.core.Prompt
import com.morogoyo.ideavault.core.usecase.PromptUseCases

/**
 * Shared Library and widget prompt-surfacing paths. Both record a prompt once
 * per display window through [PromptUseCases.displayVisible].
 */
object PromptSurfacePaths {
    fun library(prompts: PromptUseCases): Prompt? = prompts.displayVisible()

    fun widgetLoader(prompts: PromptUseCases): Prompt? = prompts.displayVisible()
}
