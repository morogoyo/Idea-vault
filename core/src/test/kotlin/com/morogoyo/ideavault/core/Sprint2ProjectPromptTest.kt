package com.morogoyo.ideavault.core

import com.morogoyo.ideavault.core.project.ProjectSuggestionEngine
import com.morogoyo.ideavault.core.prompt.PromptFrequency
import com.morogoyo.ideavault.core.prompt.PromptScheduler
import com.morogoyo.ideavault.core.prompt.PromptSurfacePaths
import com.morogoyo.ideavault.core.storage.VaultSettingsKeys
import com.morogoyo.ideavault.core.storage.InMemoryIdeaRepository
import com.morogoyo.ideavault.core.storage.InMemoryProjectRepository
import com.morogoyo.ideavault.core.storage.InMemoryPromptRepository
import com.morogoyo.ideavault.core.storage.InMemorySettingsRepository
import com.morogoyo.ideavault.core.storage.InMemorySuggestionDismissalRepository
import com.morogoyo.ideavault.core.storage.JdbcSqlEngine
import com.morogoyo.ideavault.core.storage.LocalSchema
import com.morogoyo.ideavault.core.storage.SchemaMigrator
import com.morogoyo.ideavault.core.storage.SchemaVersion
import com.morogoyo.ideavault.core.storage.SqlProjectStore
import com.morogoyo.ideavault.core.storage.SqlVaultStore
import com.morogoyo.ideavault.core.usecase.AfterCaptureUseCase
import com.morogoyo.ideavault.core.usecase.ArchiveProjectUseCase
import com.morogoyo.ideavault.core.usecase.AssignProjectUseCase
import com.morogoyo.ideavault.core.usecase.CreateProjectUseCase
import com.morogoyo.ideavault.core.usecase.ListProjectsUseCase
import com.morogoyo.ideavault.core.usecase.PromptUseCases
import com.morogoyo.ideavault.core.usecase.RenameProjectUseCase
import com.morogoyo.ideavault.core.usecase.SeedProjectsUseCase
import com.morogoyo.ideavault.core.usecase.SuggestProjectUseCase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.nio.file.Files

class Sprint2ProjectPromptTest {
    private val clock = MutableClock(1_000_000L)
    private val ids = SequentialIds()
    private val device = DeviceId("tablet-a")

    @Test
    fun projectsCrudRenameArchiveAndSeed() {
        val projects = InMemoryProjectRepository()
        SeedProjectsUseCase(projects, clock).seedIfEmpty()
        assertEquals(listOf("Personal", "Side Projects", "Work"), ListProjectsUseCase(projects).active().map { it.name })

        val created = CreateProjectUseCase(projects, clock, ids).create("Garden")
        assertEquals("Garden", projects.get(created.id)!!.name)

        RenameProjectUseCase(projects, clock).rename(created.id, "Kitchen garden")
        assertEquals("Kitchen garden", projects.get(created.id)!!.name)

        ArchiveProjectUseCase(projects, clock).archive(created.id)
        assertTrue(ListProjectsUseCase(projects).active().none { it.id == created.id })
        assertTrue(ListProjectsUseCase(projects).all().any { it.id == created.id && it.archived })
    }

    @Test
    fun e16ArchivedProjectsStayHiddenWhileIdeasKeepTheirLabel() {
        val ideas = InMemoryIdeaRepository()
        val projects = InMemoryProjectRepository()
        SeedProjectsUseCase(projects, clock).seedIfEmpty()
        val idea = sampleIdea("idea-work", typed = "client meeting notes")
        ideas.upsert(idea)
        val assign = AssignProjectUseCase(ideas, projects, clock)
        assign.assign(idea.id, ProjectId("work"))
        ArchiveProjectUseCase(projects, clock).archive(ProjectId("work"))

        val stored = ideas.get(idea.id)!!
        assertEquals(ProjectId("work"), stored.projectId)
        assertEquals("Work", projects.get(ProjectId("work"))!!.name)
        assertTrue(projects.get(ProjectId("work"))!!.archived)
        assertTrue(ListProjectsUseCase(projects).active().none { it.id.value == "work" })

        val suggestion = SuggestProjectUseCase(
            ideas,
            projects,
            InMemorySuggestionDismissalRepository(),
        ).suggest(sampleIdea("idea-2", typed = "client meeting follow-up").also { ideas.upsert(it) }.id)
        assertTrue(suggestion == null || suggestion.projectId != "work")
    }

    @Test
    fun suggestionsNeverAutoApplyAndSupportAcceptDismiss() {
        val ideas = InMemoryIdeaRepository()
        val projects = InMemoryProjectRepository()
        val dismissals = InMemorySuggestionDismissalRepository()
        SeedProjectsUseCase(projects, clock).seedIfEmpty()
        val idea = sampleIdea("idea-s", typed = "weekend hobby prototype notes")
        ideas.upsert(idea)
        val suggest = SuggestProjectUseCase(ideas, projects, dismissals)
        val suggestion = suggest.suggest(idea.id)
        assertNotNull(suggestion)
        assertEquals("side-projects", suggestion!!.projectId)
        assertNull(ideas.get(idea.id)!!.projectId)

        suggest.dismiss(idea.id, ProjectId(suggestion.projectId))
        assertNull(suggest.suggest(idea.id))
        assertNull(ideas.get(idea.id)!!.projectId)

        val other = sampleIdea("idea-s2", typed = "office client meeting")
        ideas.upsert(other)
        val work = suggest.suggest(other.id)!!
        val assigned = suggest.accept(other.id, ProjectId(work.projectId), AssignProjectUseCase(ideas, projects, clock))
        assertEquals(ProjectId("work"), assigned!!.projectId)
        assertEquals(ProjectId("work"), ideas.get(other.id)!!.projectId)
    }

    @Test
    fun assignChangeAndClearProjectManually() {
        val ideas = InMemoryIdeaRepository()
        val projects = InMemoryProjectRepository()
        SeedProjectsUseCase(projects, clock).seedIfEmpty()
        val idea = sampleIdea("idea-m", typed = "plain note")
        ideas.upsert(idea)
        val assign = AssignProjectUseCase(ideas, projects, clock)
        assign.assign(idea.id, ProjectId("personal"))
        assertEquals(ProjectId("personal"), ideas.get(idea.id)!!.projectId)
        assign.assign(idea.id, ProjectId("work"))
        assertEquals(ProjectId("work"), ideas.get(idea.id)!!.projectId)
        assign.unassign(idea.id)
        assertNull(ideas.get(idea.id)!!.projectId)
    }

    @Test
    fun followUpPromptsEnrichSkipSnoozeAndDismiss() {
        val ideas = InMemoryIdeaRepository()
        val prompts = InMemoryPromptRepository()
        val settings = InMemorySettingsRepository()
        val idea = sampleIdea("idea-p", typed = "untitled thought", createdAt = clock.nowEpochMs())
        ideas.upsert(idea)
        val scheduler = PromptScheduler(clock, ids)
        val useCases = PromptUseCases(prompts, ideas, settings, scheduler, clock)
        AfterCaptureUseCase(useCases).onSaved(idea)
        assertTrue(prompts.listForIdea(idea.id).isNotEmpty())
        assertNull(useCases.peekVisible())

        clock.now = idea.createdAtEpochMs + PromptFrequency.MIN_AGE_AFTER_CAPTURE_MS + 1
        val visible = useCases.nextVisible()
        assertNotNull(visible)

        val skipped = useCases.skip(visible!!.id)!!
        assertEquals(PromptState.SKIPPED, skipped.state)
        assertNull(useCases.peekVisible())

        clock.now = skipped.snoozeUntilEpochMs!! + 1
        val again = useCases.peekVisible()
        assertNotNull(again)
        val snoozed = useCases.snooze(again!!.id, PromptFrequency.SNOOZE_TOMORROW_MS)!!
        assertEquals(PromptState.SNOOZED, snoozed.state)
        clock.now = snoozed.snoozeUntilEpochMs!! + 1

        val enrichTarget = useCases.peekVisible()!!
        val answered = useCases.enrich(enrichTarget.id, "Garden plan")!!
        assertEquals(PromptState.ANSWERED, answered.state)

        assertEquals("Garden plan", ideas.get(idea.id)!!.title)
        useCases.enqueueAfterCapture(ideas.get(idea.id)!!)
        val followUp = prompts.listForIdea(idea.id).first { it.state == PromptState.OPEN }
        clock.now += PromptFrequency.MIN_AGE_AFTER_CAPTURE_MS + PromptFrequency.MIN_RESHOW_GAP_MS
        val dismissed = useCases.dismiss(followUp.id)!!
        assertEquals(PromptState.DISMISSED, dismissed.state)
        clock.now += PromptFrequency.MIN_RESHOW_GAP_MS * 3
        assertTrue(useCases.peekVisible()?.id != dismissed.id)
    }

    @Test
    fun dismissedPromptsDoNotReturnAndPromptsCanBeTurnedOff() {
        val ideas = InMemoryIdeaRepository()
        val prompts = InMemoryPromptRepository()
        val settings = InMemorySettingsRepository()
        val idea = sampleIdea("idea-d", typed = "keep private", createdAt = clock.nowEpochMs())
        ideas.upsert(idea)
        val useCases = PromptUseCases(prompts, ideas, settings, PromptScheduler(clock, ids), clock)
        useCases.enqueueAfterCapture(idea)
        clock.now = idea.createdAtEpochMs + PromptFrequency.MIN_AGE_AFTER_CAPTURE_MS + 10
        val visible = useCases.nextVisible()!!
        useCases.dismiss(visible.id)
        clock.now += PromptFrequency.MIN_RESHOW_GAP_MS * 4
        assertTrue(prompts.get(visible.id)!!.isDismissedForever())
        assertTrue(useCases.peekVisible()?.id != visible.id)

        useCases.setPromptsEnabled(false)
        assertFalse(useCases.promptsEnabled())
        assertNull(useCases.peekVisible())
    }

    @Test
    fun sqliteV1ToV2MigrationSeedsProjectsAndKeepsIdeas() {
        val (engine, dbPath) = JdbcSqlEngine.temporary()
        LocalSchema.applyV1(engine)
        val ideas = SqlVaultStore(engine)
        ideas.upsert(sampleIdea("keep", typed = "survives upgrade"))
        SchemaMigrator(
            engine = engine,
            snapshots = com.morogoyo.ideavault.core.storage.FileSnapshotStore(engine, dbPath),
        ).migrateTo(SchemaVersion.CURRENT)
        assertEquals(3, engine.userVersion())
        val projects = SqlProjectStore(engine)
        assertEquals(3, projects.listActive().size)
        assertEquals("survives upgrade", SqlVaultStore(engine).get(IdeaId("keep"))!!.typedText)
        engine.close()
        Files.deleteIfExists(dbPath)
    }

    @Test
    fun failedV2MigrationRollsBackToVacuumIntoSnapshot() {
        val (engine, dbPath) = JdbcSqlEngine.temporary()
        LocalSchema.applyV1(engine)
        SqlVaultStore(engine).upsert(sampleIdea("keep-me", typed = "survives rollback"))
        val migrator = SchemaMigrator(
            engine = engine,
            snapshots = com.morogoyo.ideavault.core.storage.FileSnapshotStore(engine, dbPath),
            migrations = listOf(
                com.morogoyo.ideavault.core.storage.Migration(
                    from = 1,
                    to = 2,
                    statements = listOf("CREATE TABLE projects (id TEXT)", "SELECT * FROM definitely_missing"),
                ),
            ),
        )
        try {
            migrator.migrateTo(2)
            fail("migration should fail")
        } catch (error: com.morogoyo.ideavault.core.storage.MigrationFailedException) {
            assertTrue(error.message!!.contains("snapshot"))
        }
        assertEquals(1, engine.userVersion())
        assertEquals("survives rollback", SqlVaultStore(engine).get(IdeaId("keep-me"))!!.typedText)
        engine.close()
        Files.deleteIfExists(dbPath)
    }

    @Test
    fun librarySurfaceRecordsOnceAndHonorsDailyCapAndMaxShown() {
        assertSurfacePathRecordsLimits { useCases -> PromptSurfacePaths.library(useCases) }
    }

    @Test
    fun widgetLoaderSurfaceRecordsOnceAndHonorsDailyCapAndMaxShown() {
        assertSurfacePathRecordsLimits { useCases -> PromptSurfacePaths.widgetLoader(useCases) }
    }

    @Test
    fun keywordEngineIgnoresArchivedProjects() {
        val engine = ProjectSuggestionEngine()
        val idea = sampleIdea("k1", typed = "office client meeting")
        val archivedWork = Project(ProjectId("work"), "Work", archived = true)
        val personal = Project(ProjectId("personal"), "Personal")
        val suggestion = engine.suggest(idea, listOf(archivedWork, personal))
        assertTrue(suggestion == null || suggestion.projectId != "work")
    }

    private fun assertSurfacePathRecordsLimits(surface: (PromptUseCases) -> Prompt?) {
        val ideas = InMemoryIdeaRepository()
        val prompts = InMemoryPromptRepository()
        val settings = InMemorySettingsRepository()
        val first = sampleIdea("surf-1", typed = "untitled one", createdAt = clock.nowEpochMs())
        ideas.upsert(first)
        val useCases = PromptUseCases(prompts, ideas, settings, PromptScheduler(clock, ids), clock)
        useCases.enqueueAfterCapture(first)
        clock.now = first.createdAtEpochMs + PromptFrequency.MIN_AGE_AFTER_CAPTURE_MS + 1

        val shown = surface(useCases)
        assertNotNull(shown)
        assertEquals(1, prompts.get(shown!!.id)!!.shownCount)
        assertEquals("1", settings.get(VaultSettingsKeys.PROMPTS_SURFACED_COUNT))

        val again = surface(useCases)
        assertEquals(shown.id, again!!.id)
        assertEquals(1, prompts.get(shown.id)!!.shownCount)
        assertEquals("1", settings.get(VaultSettingsKeys.PROMPTS_SURFACED_COUNT))

        clock.now += PromptFrequency.MIN_RESHOW_GAP_MS + 1
        val secondShow = surface(useCases)
        assertEquals(shown.id, secondShow!!.id)
        assertEquals(2, prompts.get(shown.id)!!.shownCount)

        clock.now += PromptFrequency.MIN_RESHOW_GAP_MS + 1
        val thirdShow = surface(useCases)
        assertEquals(shown.id, thirdShow!!.id)
        assertEquals(3, prompts.get(shown.id)!!.shownCount)

        clock.now += PromptFrequency.MIN_RESHOW_GAP_MS + 1
        assertNull(surface(useCases))

        val capIdeas = InMemoryIdeaRepository()
        val capPrompts = InMemoryPromptRepository()
        val capSettings = InMemorySettingsRepository()
        val capClock = MutableClock(5_000_000L)
        val capIds = SequentialIds()
        val capUseCases = PromptUseCases(capPrompts, capIdeas, capSettings, PromptScheduler(capClock, capIds), capClock)
        repeat(4) { index ->
            val idea = Idea(
                id = IdeaId("cap-$index"),
                createdAtEpochMs = capClock.nowEpochMs(),
                updatedAtEpochMs = capClock.nowEpochMs(),
                mode = CaptureMode.TEXT,
                typedText = "untitled cap $index",
                deviceId = device,
            )
            capIdeas.upsert(idea)
            capUseCases.enqueueAfterCapture(idea)
        }
        capClock.now += PromptFrequency.MIN_AGE_AFTER_CAPTURE_MS + 1
        val surfacedIds = mutableSetOf<String>()
        repeat(3) {
            val prompt = surface(capUseCases)
            assertNotNull(prompt)
            surfacedIds += prompt!!.id
            capUseCases.dismiss(prompt.id)
        }
        assertEquals(3, surfacedIds.size)
        assertEquals("3", capSettings.get(VaultSettingsKeys.PROMPTS_SURFACED_COUNT))
        assertNull(surface(capUseCases))
    }

    private fun sampleIdea(
        id: String,
        typed: String,
        createdAt: Long = clock.nowEpochMs(),
    ): Idea = Idea(
        id = IdeaId(id),
        createdAtEpochMs = createdAt,
        updatedAtEpochMs = createdAt,
        mode = CaptureMode.TEXT,
        typedText = typed,
        deviceId = device,
    )
}

private class MutableClock(var now: Long) : Clock {
    override fun nowEpochMs(): Long = now
}

private class SequentialIds : IdGenerator {
    private var next = 1
    override fun nextId(): String = "id-${next++}"
}
