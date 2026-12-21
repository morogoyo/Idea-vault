package com.morogoyo.ideavault.core.usecase

import com.morogoyo.ideavault.core.Clock
import com.morogoyo.ideavault.core.DefaultProjects
import com.morogoyo.ideavault.core.Idea
import com.morogoyo.ideavault.core.IdeaId
import com.morogoyo.ideavault.core.IdGenerator
import com.morogoyo.ideavault.core.Project
import com.morogoyo.ideavault.core.ProjectId
import com.morogoyo.ideavault.core.Prompt
import com.morogoyo.ideavault.core.ai.ProjectSuggestion
import com.morogoyo.ideavault.core.project.ProjectSuggestionEngine
import com.morogoyo.ideavault.core.prompt.PromptFrequency
import com.morogoyo.ideavault.core.prompt.PromptScheduler
import com.morogoyo.ideavault.core.storage.IdeaRepository
import com.morogoyo.ideavault.core.storage.ProjectRepository
import com.morogoyo.ideavault.core.storage.PromptRepository
import com.morogoyo.ideavault.core.storage.SettingsRepository
import com.morogoyo.ideavault.core.storage.SuggestionDismissalRepository
import com.morogoyo.ideavault.core.storage.VaultSettingsKeys

class SeedProjectsUseCase(
    private val projects: ProjectRepository,
    private val clock: Clock,
) {
    fun seedIfEmpty(): List<Project> {
        if (projects.listAll().isNotEmpty()) return projects.listAll()
        val now = clock.nowEpochMs()
        DefaultProjects.seeds.forEach { seed ->
            projects.upsert(seed.copy(createdAtEpochMs = now, updatedAtEpochMs = now))
        }
        return projects.listAll()
    }
}

class CreateProjectUseCase(
    private val projects: ProjectRepository,
    private val clock: Clock,
    private val ids: IdGenerator,
) {
    fun create(name: String): Project {
        val trimmed = name.trim()
        require(trimmed.isNotEmpty()) { "Project name must not be blank" }
        val now = clock.nowEpochMs()
        val project = Project(
            id = ProjectId(ids.nextId()),
            name = trimmed,
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )
        projects.upsert(project)
        return project
    }
}

class RenameProjectUseCase(
    private val projects: ProjectRepository,
    private val clock: Clock,
) {
    fun rename(id: ProjectId, name: String): Project? {
        val existing = projects.get(id) ?: return null
        val trimmed = name.trim()
        require(trimmed.isNotEmpty()) { "Project name must not be blank" }
        val updated = existing.copy(
            name = trimmed,
            updatedAtEpochMs = maxOf(clock.nowEpochMs(), existing.createdAtEpochMs),
        )
        projects.upsert(updated)
        return updated
    }
}

class ArchiveProjectUseCase(
    private val projects: ProjectRepository,
    private val clock: Clock,
) {
    fun archive(id: ProjectId): Project? {
        val existing = projects.get(id) ?: return null
        val updated = existing.copy(
            archived = true,
            updatedAtEpochMs = maxOf(clock.nowEpochMs(), existing.createdAtEpochMs),
        )
        projects.upsert(updated)
        return updated
    }
}

class ListProjectsUseCase(
    private val projects: ProjectRepository,
) {
    fun active(): List<Project> = projects.listActive()
    fun all(): List<Project> = projects.listAll()
}

class AssignProjectUseCase(
    private val ideas: IdeaRepository,
    private val projects: ProjectRepository,
    private val clock: Clock,
) {
    fun assign(ideaId: IdeaId, projectId: ProjectId): Idea? {
        val idea = ideas.get(ideaId) ?: return null
        val project = projects.get(projectId) ?: return null
        val updated = idea.copy(
            projectId = project.id,
            updatedAtEpochMs = maxOf(clock.nowEpochMs(), idea.createdAtEpochMs),
            revision = idea.revision + 1,
            parentRevision = idea.revision,
        )
        ideas.upsert(updated)
        return updated
    }

    fun unassign(ideaId: IdeaId): Idea? {
        val idea = ideas.get(ideaId) ?: return null
        val updated = idea.copy(
            projectId = null,
            updatedAtEpochMs = maxOf(clock.nowEpochMs(), idea.createdAtEpochMs),
            revision = idea.revision + 1,
            parentRevision = idea.revision,
        )
        ideas.upsert(updated)
        return updated
    }
}

class SuggestProjectUseCase(
    private val ideas: IdeaRepository,
    private val projects: ProjectRepository,
    private val dismissals: SuggestionDismissalRepository,
    private val engine: ProjectSuggestionEngine = ProjectSuggestionEngine(),
) {
    fun suggest(ideaId: IdeaId): ProjectSuggestion? {
        val idea = ideas.get(ideaId) ?: return null
        val recent = ideas.listRecent(20).mapNotNull { it.projectId }
        return engine.suggest(
            idea = idea,
            projects = projects.listAll(),
            recentlyAssigned = recent,
            dismissedProjectIds = dismissals.dismissedFor(ideaId),
        )
    }

    fun accept(ideaId: IdeaId, projectId: ProjectId, assign: AssignProjectUseCase): Idea? =
        assign.assign(ideaId, projectId)

    fun dismiss(ideaId: IdeaId, projectId: ProjectId) {
        dismissals.dismiss(ideaId, projectId)
    }
}

class PromptUseCases(
    private val prompts: PromptRepository,
    private val ideas: IdeaRepository,
    private val settings: SettingsRepository,
    private val scheduler: PromptScheduler,
    private val clock: Clock,
) {
    fun enqueueAfterCapture(idea: Idea): List<Prompt> {
        val existing = prompts.listForIdea(idea.id)
        val open = existing.filter {
            it.state != com.morogoyo.ideavault.core.PromptState.DISMISSED &&
                it.state != com.morogoyo.ideavault.core.PromptState.ANSWERED
        }
        if (open.isNotEmpty()) return open
        val created = scheduler.enqueueForIdea(idea).filter { candidate ->
            existing.none { it.type == candidate.type }
        }
        created.forEach { prompts.upsert(it) }
        return created
    }

    fun promptsEnabled(): Boolean =
        settings.get(VaultSettingsKeys.PROMPTS_ENABLED)?.equals("false", ignoreCase = true) != true

    fun setPromptsEnabled(enabled: Boolean) {
        settings.put(VaultSettingsKeys.PROMPTS_ENABLED, if (enabled) "true" else "false")
    }

    fun peekVisible(): Prompt? {
        val now = clock.nowEpochMs()
        currentlySurfaced(now)?.let { return it }
        val ideaMap = ideas.listRecent(Int.MAX_VALUE).associateBy { it.id }
        return scheduler.nextVisible(
            prompts = prompts.listAll(),
            ideas = ideaMap,
            nowEpochMs = now,
            promptsEnabled = promptsEnabled(),
            surfacedToday = surfacedToday(now),
        )
    }

    /**
     * Records one surface for the current prompt. Repeated Library reloads and
     * Glance renders reuse the already-counted prompt instead of incrementing.
     */
    fun displayVisible(): Prompt? {
        if (!promptsEnabled()) return null
        val now = clock.nowEpochMs()
        currentlySurfaced(now)?.let { return it }
        return nextVisible()
    }

    fun nextVisible(): Prompt? {
        val now = clock.nowEpochMs()
        currentlySurfaced(now)?.let { return it }
        val ideaMap = ideas.listRecent(Int.MAX_VALUE).associateBy { it.id }
        val next = scheduler.nextVisible(
            prompts = prompts.listAll(),
            ideas = ideaMap,
            nowEpochMs = now,
            promptsEnabled = promptsEnabled(),
            surfacedToday = surfacedToday(now),
        ) ?: return null
        val shown = scheduler.markShown(next, now)
        prompts.upsert(shown)
        recordSurface(now)
        return shown
    }

    private fun currentlySurfaced(now: Long): Prompt? {
        if (!promptsEnabled()) return null
        return prompts.listAll().firstOrNull { prompt ->
            val lastShown = prompt.lastShownAtEpochMs ?: return@firstOrNull false
            if (now >= lastShown + PromptFrequency.MIN_RESHOW_GAP_MS) return@firstOrNull false
            val idea = ideas.get(prompt.ideaId)
            if (idea == null || idea.deleted) return@firstOrNull false
            when (prompt.state) {
                com.morogoyo.ideavault.core.PromptState.OPEN -> true
                com.morogoyo.ideavault.core.PromptState.SNOOZED ->
                    prompt.snoozeUntilEpochMs == Long.MAX_VALUE
                else -> false
            }
        }
    }

    fun enrich(promptId: String, answer: String): Prompt? {
        val prompt = prompts.get(promptId) ?: return null
        val updated = scheduler.enrich(prompt, answer)
        prompts.upsert(updated)
        if (prompt.type == com.morogoyo.ideavault.core.PromptType.CONTEXT && answer.isNotBlank()) {
            val idea = ideas.get(prompt.ideaId)
            if (idea != null && idea.title.isBlank()) {
                val titled = idea.copy(
                    title = answer.trim(),
                    updatedAtEpochMs = maxOf(clock.nowEpochMs(), idea.createdAtEpochMs),
                    revision = idea.revision + 1,
                    parentRevision = idea.revision,
                )
                ideas.upsert(titled)
                enqueueAfterCapture(titled)
            }
        }
        return updated
    }

    fun skip(promptId: String): Prompt? {
        val prompt = prompts.get(promptId) ?: return null
        val updated = scheduler.skip(prompt, clock.nowEpochMs())
        prompts.upsert(updated)
        return updated
    }

    fun snooze(promptId: String, durationMs: Long = PromptFrequency.SNOOZE_TOMORROW_MS): Prompt? {
        val prompt = prompts.get(promptId) ?: return null
        val updated = scheduler.snooze(prompt, clock.nowEpochMs() + durationMs)
        prompts.upsert(updated)
        return updated
    }

    fun dismiss(promptId: String): Prompt? {
        val prompt = prompts.get(promptId) ?: return null
        val updated = scheduler.dismiss(prompt)
        prompts.upsert(updated)
        return updated
    }

    private fun surfacedToday(now: Long): Int {
        val day = now / DAY_MS
        val storedDay = settings.get(VaultSettingsKeys.PROMPTS_SURFACED_DAY)?.toLongOrNull()
        if (storedDay != day) return 0
        return settings.get(VaultSettingsKeys.PROMPTS_SURFACED_COUNT)?.toIntOrNull() ?: 0
    }

    private fun recordSurface(now: Long) {
        val day = now / DAY_MS
        val count = surfacedToday(now) + 1
        settings.put(VaultSettingsKeys.PROMPTS_SURFACED_DAY, day.toString())
        settings.put(VaultSettingsKeys.PROMPTS_SURFACED_COUNT, count.toString())
    }

    companion object {
        private const val DAY_MS: Long = 24L * 60L * 60L * 1000L
    }
}

class AfterCaptureUseCase(
    private val prompts: PromptUseCases,
) {
    fun onSaved(idea: Idea) {
        prompts.enqueueAfterCapture(idea)
    }
}
