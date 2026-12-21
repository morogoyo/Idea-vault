package com.morogoyo.ideavault.core.storage

import com.morogoyo.ideavault.core.IdeaId
import com.morogoyo.ideavault.core.Project
import com.morogoyo.ideavault.core.ProjectId
import com.morogoyo.ideavault.core.Prompt
import com.morogoyo.ideavault.core.PromptState
import com.morogoyo.ideavault.core.PromptType

class SqlProjectStore(
    private val engine: SqlEngine,
) : ProjectRepository {
    override fun upsert(project: Project) {
        engine.execute(
            """
            INSERT INTO projects (id, name, archived, created_at, updated_at)
            VALUES (?, ?, ?, ?, ?)
            ON CONFLICT(id) DO UPDATE SET
              name = excluded.name,
              archived = excluded.archived,
              created_at = excluded.created_at,
              updated_at = excluded.updated_at
            """.trimIndent(),
            listOf(
                project.id.value,
                project.name,
                if (project.archived) 1 else 0,
                project.createdAtEpochMs,
                project.updatedAtEpochMs,
            ),
        )
    }

    override fun get(id: ProjectId): Project? =
        engine.query("SELECT * FROM projects WHERE id = ?", listOf(id.value)).firstOrNull()?.toProject()

    override fun listActive(): List<Project> =
        engine.query("SELECT * FROM projects WHERE archived = 0 ORDER BY name COLLATE NOCASE ASC")
            .map { it.toProject() }

    override fun listAll(): List<Project> =
        engine.query("SELECT * FROM projects ORDER BY name COLLATE NOCASE ASC").map { it.toProject() }
}

class SqlPromptStore(
    private val engine: SqlEngine,
) : PromptRepository {
    override fun upsert(prompt: Prompt) {
        engine.execute(
            """
            INSERT INTO prompts (
              id, idea_id, type, question, state, snooze_until, answer, shown_count, last_shown_at, created_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT(id) DO UPDATE SET
              idea_id = excluded.idea_id,
              type = excluded.type,
              question = excluded.question,
              state = excluded.state,
              snooze_until = excluded.snooze_until,
              answer = excluded.answer,
              shown_count = excluded.shown_count,
              last_shown_at = excluded.last_shown_at,
              created_at = excluded.created_at
            """.trimIndent(),
            listOf(
                prompt.id,
                prompt.ideaId.value,
                prompt.type.name,
                prompt.question,
                prompt.state.name,
                prompt.snoozeUntilEpochMs,
                prompt.answer,
                prompt.shownCount,
                prompt.lastShownAtEpochMs,
                prompt.createdAtEpochMs,
            ),
        )
    }

    override fun get(id: String): Prompt? =
        engine.query("SELECT * FROM prompts WHERE id = ?", listOf(id)).firstOrNull()?.toPrompt()

    override fun listAll(): List<Prompt> =
        engine.query("SELECT * FROM prompts ORDER BY created_at ASC").map { it.toPrompt() }

    override fun listForIdea(ideaId: IdeaId): List<Prompt> =
        engine.query("SELECT * FROM prompts WHERE idea_id = ? ORDER BY created_at ASC", listOf(ideaId.value))
            .map { it.toPrompt() }
}

class SqlSuggestionDismissalStore(
    private val engine: SqlEngine,
) : SuggestionDismissalRepository {
    override fun dismiss(ideaId: IdeaId, projectId: ProjectId) {
        engine.execute(
            "INSERT OR IGNORE INTO suggestion_dismissals (idea_id, project_id) VALUES (?, ?)",
            listOf(ideaId.value, projectId.value),
        )
    }

    override fun isDismissed(ideaId: IdeaId, projectId: ProjectId): Boolean =
        engine.query(
            "SELECT 1 FROM suggestion_dismissals WHERE idea_id = ? AND project_id = ?",
            listOf(ideaId.value, projectId.value),
        ).isNotEmpty()

    override fun dismissedFor(ideaId: IdeaId): Set<ProjectId> =
        engine.query(
            "SELECT project_id FROM suggestion_dismissals WHERE idea_id = ?",
            listOf(ideaId.value),
        ).map { ProjectId(it.string("project_id")) }.toSet()
}

class SqlSettingsStore(
    private val engine: SqlEngine,
) : SettingsRepository {
    override fun get(key: String): String? =
        engine.query("SELECT value FROM settings WHERE key = ?", listOf(key))
            .firstOrNull()
            ?.string("value")
            ?.takeIf { it.isNotEmpty() }

    override fun put(key: String, value: String) {
        engine.execute(
            """
            INSERT INTO settings (key, value) VALUES (?, ?)
            ON CONFLICT(key) DO UPDATE SET value = excluded.value
            """.trimIndent(),
            listOf(key, value),
        )
    }
}

private fun Map<String, Any?>.toProject(): Project = Project(
    id = ProjectId(string("id")),
    name = string("name"),
    archived = long("archived") != 0L,
    createdAtEpochMs = long("created_at"),
    updatedAtEpochMs = long("updated_at"),
)

private fun Map<String, Any?>.toPrompt(): Prompt = Prompt(
    id = string("id"),
    ideaId = IdeaId(string("idea_id")),
    type = PromptType.valueOf(string("type")),
    question = string("question"),
    state = PromptState.valueOf(string("state")),
    snoozeUntilEpochMs = optionalLong("snooze_until"),
    answer = optionalString("answer"),
    shownCount = long("shown_count").toInt(),
    lastShownAtEpochMs = optionalLong("last_shown_at"),
    createdAtEpochMs = long("created_at"),
)

private fun Map<String, Any?>.string(key: String): String = this[key]?.toString().orEmpty()

private fun Map<String, Any?>.optionalString(key: String): String? =
    this[key]?.toString()?.takeIf { it.isNotEmpty() }

private fun Map<String, Any?>.long(key: String): Long = when (val value = this[key]) {
    is Number -> value.toLong()
    is String -> value.toLong()
    else -> 0L
}

private fun Map<String, Any?>.optionalLong(key: String): Long? = when (val value = this[key]) {
    null -> null
    is Number -> value.toLong()
    is String -> value.toLongOrNull()
    else -> null
}
