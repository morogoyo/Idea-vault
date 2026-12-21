package com.morogoyo.ideavault.data

import android.content.Context
import com.morogoyo.ideavault.core.Clock
import com.morogoyo.ideavault.core.Idea
import com.morogoyo.ideavault.core.SystemClock
import com.morogoyo.ideavault.core.UuidIdGenerator
import com.morogoyo.ideavault.core.ai.OfflineSpeechToText
import com.morogoyo.ideavault.core.ai.SpeechToTextProvider
import com.morogoyo.ideavault.core.ai.UnavailableHandwritingOcr
import com.morogoyo.ideavault.core.prompt.PromptScheduler
import com.morogoyo.ideavault.core.usecase.AfterCaptureUseCase
import com.morogoyo.ideavault.core.usecase.ArchiveProjectUseCase
import com.morogoyo.ideavault.core.usecase.AssignProjectUseCase
import com.morogoyo.ideavault.core.usecase.CreateIdeaUseCase
import com.morogoyo.ideavault.core.usecase.CreateProjectUseCase
import com.morogoyo.ideavault.core.usecase.DeleteIdeaUseCase
import com.morogoyo.ideavault.core.usecase.DraftUseCases
import com.morogoyo.ideavault.core.usecase.EditIdeaUseCase
import com.morogoyo.ideavault.core.usecase.ListIdeasUseCase
import com.morogoyo.ideavault.core.usecase.ListProjectsUseCase
import com.morogoyo.ideavault.core.usecase.PromptUseCases
import com.morogoyo.ideavault.core.usecase.RenameProjectUseCase
import com.morogoyo.ideavault.core.usecase.SearchIdeasUseCase
import com.morogoyo.ideavault.core.usecase.SeedProjectsUseCase
import com.morogoyo.ideavault.core.usecase.SuggestProjectUseCase
import com.morogoyo.ideavault.core.usecase.TranscribeQueuedUseCase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Opens the encrypted store off the first capture frame (A5). No AI model is
 * loaded here; transcription uses the offline fallback until a later sprint.
 */
class VaultSession(
    context: Context,
    private val speech: SpeechToTextProvider = OfflineSpeechToText,
    private val clock: Clock = SystemClock,
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val _ready = MutableStateFlow(false)
    val ready: StateFlow<Boolean> = _ready

    @Volatile
    private var database: VaultDatabase? = null

    @Volatile
    var startupLeftoverPaths: Set<String> = emptySet()
        private set

    fun snapshotStartupLeftovers() {
        startupLeftoverPaths = com.morogoyo.ideavault.capture.VoiceRecorder
            .leftoverPlaintextFiles(appContext)
            .map { it.absolutePath }
            .toSet()
    }

    val ocr = UnavailableHandwritingOcr

    fun openInBackground() {
        if (database != null) return
        scope.launch { ensureOpen() }
    }

    suspend fun ensureOpen(): VaultDatabase = mutex.withLock {
        database ?: withContext(Dispatchers.IO) {
            VaultDatabase.open(appContext).also {
                database = it
                SeedProjectsUseCase(it.projects, clock).seedIfEmpty()
                _ready.value = true
                salvagePlaintextAudioLocked(it)
            }
        }
    }

    suspend fun createIdea(): CreateIdeaUseCase {
        val db = ensureOpen()
        return CreateIdeaUseCase(db.store, db.blobs, db.store, clock, UuidIdGenerator, db.deviceId)
    }

    suspend fun drafts(): DraftUseCases {
        val db = ensureOpen()
        return DraftUseCases(db.store, db.blobs, clock)
    }

    suspend fun listIdeas(): ListIdeasUseCase = ListIdeasUseCase(ensureOpen().store)

    suspend fun searchIdeas(): SearchIdeasUseCase = SearchIdeasUseCase(ensureOpen().store)

    suspend fun editIdea(): EditIdeaUseCase = EditIdeaUseCase(ensureOpen().store, clock)

    suspend fun deleteIdea(): DeleteIdeaUseCase {
        val db = ensureOpen()
        return DeleteIdeaUseCase(db.store, clock, db.blobs, db.store)
    }

    suspend fun listProjects(): ListProjectsUseCase = ListProjectsUseCase(ensureOpen().projects)

    suspend fun createProject(): CreateProjectUseCase =
        CreateProjectUseCase(ensureOpen().projects, clock, UuidIdGenerator)

    suspend fun renameProject(): RenameProjectUseCase = RenameProjectUseCase(ensureOpen().projects, clock)

    suspend fun archiveProject(): ArchiveProjectUseCase = ArchiveProjectUseCase(ensureOpen().projects, clock)

    suspend fun assignProject(): AssignProjectUseCase {
        val db = ensureOpen()
        return AssignProjectUseCase(db.store, db.projects, clock)
    }

    suspend fun suggestProject(): SuggestProjectUseCase {
        val db = ensureOpen()
        return SuggestProjectUseCase(db.store, db.projects, db.dismissals)
    }

    suspend fun prompts(): PromptUseCases {
        val db = ensureOpen()
        return PromptUseCases(
            prompts = db.prompts,
            ideas = db.store,
            settings = db.settings,
            scheduler = PromptScheduler(clock, UuidIdGenerator),
            clock = clock,
        )
    }

    suspend fun afterCapture(idea: Idea) {
        AfterCaptureUseCase(prompts()).onSaved(idea)
        recordIdeaChange(idea)
    }

    suspend fun recordIdeaChange(idea: Idea) {
        val db = ensureOpen()
        com.morogoyo.ideavault.sync.SyncCoordinator(appContext, db).recordIdea(idea)
        com.morogoyo.ideavault.sync.SyncWorker.enqueue(appContext)
    }

    fun appScope(): CoroutineScope = scope

    private fun salvagePlaintextAudioLocked(db: VaultDatabase) {
        val leftovers = com.morogoyo.ideavault.capture.VoiceRecorder.leftoverPlaintextFiles(appContext)
        leftovers.forEach { file ->
            val salvage = com.morogoyo.ideavault.capture.VoiceSalvagePolicy.shouldSalvage(
                file = file,
                startupSnapshot = startupLeftoverPaths,
                activeRecordingPath = com.morogoyo.ideavault.capture.VoiceRecorder.activeRecordingPath,
            )
            if (!salvage) return@forEach
            val bytes = runCatching { file.readBytes() }.getOrDefault(ByteArray(0))
            val existing = db.store.getDraft("draft-voice")
            if (bytes.isNotEmpty() &&
                file.name.endsWith(".m4a") &&
                file.parentFile?.name == "voice-capture" &&
                existing?.audioBlob == null
            ) {
                DraftUseCases(db.store, db.blobs, clock).autosaveVoice("draft-voice", bytes)
            }
            file.delete()
        }
    }

    suspend fun transcribeQueued(): TranscribeQueuedUseCase {
        val db = ensureOpen()
        return TranscribeQueuedUseCase(db.store, db.blobs, db.store, speech, clock)
    }
}
