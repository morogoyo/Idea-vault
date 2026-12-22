package com.morogoyo.ideavault.ui

import android.graphics.BitmapFactory
import android.media.MediaPlayer
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier as ComposeModifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.morogoyo.ideavault.capture.InkPreview
import com.morogoyo.ideavault.core.CaptureMode
import com.morogoyo.ideavault.core.Idea
import com.morogoyo.ideavault.core.IdeaId
import com.morogoyo.ideavault.core.InkCodec
import com.morogoyo.ideavault.core.Project
import com.morogoyo.ideavault.core.ProjectId
import com.morogoyo.ideavault.core.Prompt
import com.morogoyo.ideavault.core.TranscriptStatus
import com.morogoyo.ideavault.core.ai.ProjectSuggestion
import com.morogoyo.ideavault.data.VaultSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun LibraryScreen(
    session: VaultSession,
    refreshToken: Int,
    onCapture: (String) -> Unit,
    initialIdeaId: String? = null,
    onOpenProjects: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onOpenConflicts: () -> Unit = {},
    onOpenRestore: () -> Unit = {},
) {
    var query by rememberSaveable { mutableStateOf("") }
    var ideas by remember { mutableStateOf<List<Idea>>(emptyList()) }
    var selectedIdValue by rememberSaveable { mutableStateOf(initialIdeaId) }
    val selectedId = selectedIdValue?.let { IdeaId(it) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var projects by remember { mutableStateOf<List<Project>>(emptyList()) }
    var allProjects by remember { mutableStateOf<List<Project>>(emptyList()) }
    var projectFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var prompt by remember { mutableStateOf<Prompt?>(null) }
    var promptAnswer by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    fun reload() {
        scope.launch {
            loading = true
            error = null
            runCatching {
                val list = if (query.isBlank()) {
                    session.listIdeas().list()
                } else {
                    session.searchIdeas().search(query)
                }
                val filtered = projectFilter?.let { id ->
                    list.filter { it.projectId?.value == id }
                } ?: list
                ideas = filtered
                projects = session.listProjects().active()
                allProjects = session.listProjects().all()
                prompt = com.morogoyo.ideavault.core.prompt.PromptSurfacePaths.library(session.prompts())
                if (selectedId != null && filtered.none { it.id == selectedId } && initialIdeaId == null) {
                    selectedIdValue = filtered.firstOrNull()?.id?.value
                }
                if (selectedId == null && filtered.isNotEmpty()) {
                    selectedIdValue = filtered.first().id.value
                }
            }.onFailure {
                error = "Couldn't load ideas"
            }
            loading = false
        }
    }

    LaunchedEffect(refreshToken, query, projectFilter, initialIdeaId) { reload() }

    BoxWithConstraints(modifier = ComposeModifier.fillMaxSize()) {
        val twoPane = maxWidth >= 600.dp
        val selected = ideas.firstOrNull { it.id == selectedId }
        if (twoPane) {
            Row(modifier = ComposeModifier.fillMaxSize()) {
                IdeaListPane(
                    query = query,
                    onQueryChange = { query = it },
                    ideas = ideas,
                    selectedId = selectedId,
                    loading = loading,
                    error = error,
                    onRetry = { reload() },
                    onSelect = { selectedIdValue = it.value },
                    onCapture = onCapture,
                    projects = projects,
                    projectFilter = projectFilter,
                    onProjectFilter = { projectFilter = it },
                    prompt = prompt,
                    promptAnswer = promptAnswer,
                    onPromptAnswerChange = { promptAnswer = it },
                    onEnrichPrompt = {
                        val current = prompt ?: return@IdeaListPane
                        scope.launch {
                            session.prompts().enrich(current.id, promptAnswer)
                            promptAnswer = ""
                            reload()
                        }
                    },
                    onSkipPrompt = {
                        val current = prompt ?: return@IdeaListPane
                        scope.launch {
                            session.prompts().skip(current.id)
                            reload()
                        }
                    },
                    onSnoozePrompt = {
                        val current = prompt ?: return@IdeaListPane
                        scope.launch {
                            session.prompts().snooze(current.id)
                            reload()
                        }
                    },
                    onDismissPrompt = {
                        val current = prompt ?: return@IdeaListPane
                        scope.launch {
                            session.prompts().dismiss(current.id)
                            reload()
                        }
                    },
                    onOpenProjects = onOpenProjects,
                    onOpenSettings = onOpenSettings,
                    onOpenConflicts = onOpenConflicts,
                    onOpenRestore = onOpenRestore,
                    modifier = ComposeModifier
                        .width(400.dp)
                        .fillMaxHeight(),
                )
                Box(
                    modifier = ComposeModifier
                        .weight(1f)
                        .fillMaxHeight()
                        .background(MaterialTheme.colorScheme.surface),
                ) {
                    if (selected == null) {
                        EmptyDetail()
                    } else {
                        IdeaDetailPane(
                            idea = selected,
                            session = session,
                            projects = allProjects,
                            onChanged = { reload() },
                            showBack = false,
                            onBack = {},
                        )
                    }
                }
            }
        } else if (selected != null && selectedId != null && ideas.any { it.id == selectedId }) {
            IdeaDetailPane(
                idea = selected,
                session = session,
                projects = allProjects,
                onChanged = { reload() },
                showBack = true,
                onBack = { selectedIdValue = null },
            )
        } else {
            IdeaListPane(
                query = query,
                onQueryChange = { query = it },
                ideas = ideas,
                selectedId = selectedId,
                loading = loading,
                error = error,
                onRetry = { reload() },
                onSelect = { selectedIdValue = it.value },
                onCapture = onCapture,
                projects = projects,
                projectFilter = projectFilter,
                onProjectFilter = { projectFilter = it },
                prompt = prompt,
                promptAnswer = promptAnswer,
                onPromptAnswerChange = { promptAnswer = it },
                onEnrichPrompt = {
                    val current = prompt ?: return@IdeaListPane
                    scope.launch {
                        session.prompts().enrich(current.id, promptAnswer)
                        promptAnswer = ""
                        reload()
                    }
                },
                onSkipPrompt = {
                    val current = prompt ?: return@IdeaListPane
                    scope.launch {
                        session.prompts().skip(current.id)
                        reload()
                    }
                },
                onSnoozePrompt = {
                    val current = prompt ?: return@IdeaListPane
                    scope.launch {
                        session.prompts().snooze(current.id)
                        reload()
                    }
                },
                onDismissPrompt = {
                    val current = prompt ?: return@IdeaListPane
                    scope.launch {
                        session.prompts().dismiss(current.id)
                        reload()
                    }
                },
                onOpenProjects = onOpenProjects,
                onOpenSettings = onOpenSettings,
                onOpenConflicts = onOpenConflicts,
                onOpenRestore = onOpenRestore,
                modifier = ComposeModifier.fillMaxSize(),
            )
        }
    }
}

@Composable
private fun IdeaListPane(
    query: String,
    onQueryChange: (String) -> Unit,
    ideas: List<Idea>,
    selectedId: IdeaId?,
    loading: Boolean,
    error: String?,
    onRetry: () -> Unit,
    onSelect: (IdeaId) -> Unit,
    onCapture: (String) -> Unit,
    projects: List<Project>,
    projectFilter: String?,
    onProjectFilter: (String?) -> Unit,
    prompt: Prompt?,
    promptAnswer: String,
    onPromptAnswerChange: (String) -> Unit,
    onEnrichPrompt: () -> Unit,
    onSkipPrompt: () -> Unit,
    onSnoozePrompt: () -> Unit,
    onDismissPrompt: () -> Unit,
    onOpenProjects: () -> Unit,
    onOpenSettings: () -> Unit = {},
    onOpenConflicts: () -> Unit = {},
    onOpenRestore: () -> Unit = {},
    modifier: ComposeModifier,
) {
    Column(
        modifier = modifier
            .background(MaterialTheme.colorScheme.surface)
            .padding(16.dp),
    ) {
        Row(
            modifier = ComposeModifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("Ideas", style = MaterialTheme.typography.headlineSmall)
            Row {
                TextButton(onClick = onOpenProjects, modifier = ComposeModifier.sizeIn(minHeight = 48.dp)) {
                    Text("Projects")
                }
                TextButton(onClick = onOpenConflicts, modifier = ComposeModifier.sizeIn(minHeight = 48.dp)) {
                    Text("Conflicts")
                }
                TextButton(onClick = onOpenSettings, modifier = ComposeModifier.sizeIn(minHeight = 48.dp)) {
                    Text("Settings")
                }
                TextButton(onClick = onOpenRestore, modifier = ComposeModifier.sizeIn(minHeight = 48.dp)) {
                    Text("Restore")
                }
            }
        }
        Spacer(ComposeModifier.height(12.dp))
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            modifier = ComposeModifier
                .fillMaxWidth()
                .semantics { contentDescription = "Search ideas" },
            placeholder = { Text("Search ideas") },
            singleLine = true,
        )
        Spacer(ComposeModifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CaptureChip("Voice") { onCapture("voice") }
            CaptureChip("Stylus") { onCapture("stylus") }
            CaptureChip("Text") { onCapture("text") }
        }
        Spacer(ComposeModifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChipLabel("All", selected = projectFilter == null) { onProjectFilter(null) }
            projects.forEach { project ->
                FilterChipLabel(project.name, selected = projectFilter == project.id.value) {
                    onProjectFilter(project.id.value)
                }
            }
        }
        Spacer(ComposeModifier.height(12.dp))
        if (prompt != null) {
            PromptFollowUpCard(
                prompt = prompt,
                answer = promptAnswer,
                onAnswerChange = onPromptAnswerChange,
                onEnrich = onEnrichPrompt,
                onSkip = onSkipPrompt,
                onSnooze = onSnoozePrompt,
                onDismiss = onDismissPrompt,
            )
            Spacer(ComposeModifier.height(12.dp))
        }
        when {
            error != null -> {
                Text(error, color = MaterialTheme.colorScheme.error)
                TextButton(onClick = onRetry, modifier = ComposeModifier.sizeIn(minHeight = 48.dp)) { Text("Retry") }
            }
            loading -> Text("Loading ideas", color = MaterialTheme.colorScheme.onSurfaceVariant)
            ideas.isEmpty() && query.isNotBlank() -> Text("No ideas match '$query'.")
            ideas.isEmpty() -> EmptyLibrary(onCapture)
            else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(ideas, key = { it.id.value }) { idea ->
                    IdeaRow(
                        idea = idea,
                        selected = idea.id == selectedId,
                        onClick = { onSelect(idea.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun FilterChipLabel(label: String, selected: Boolean, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        modifier = ComposeModifier.sizeIn(minHeight = 48.dp),
    ) {
        Text(if (selected) "• $label" else label)
    }
}

@Composable
private fun PromptFollowUpCard(
    prompt: Prompt,
    answer: String,
    onAnswerChange: (String) -> Unit,
    onEnrich: () -> Unit,
    onSkip: () -> Unit,
    onSnooze: () -> Unit,
    onDismiss: () -> Unit,
) {
    Surface(
        modifier = ComposeModifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(modifier = ComposeModifier.padding(16.dp)) {
            Text("Follow-up", style = MaterialTheme.typography.labelMedium)
            Spacer(ComposeModifier.height(4.dp))
            Text(prompt.question, style = MaterialTheme.typography.titleMedium)
            Spacer(ComposeModifier.height(8.dp))
            OutlinedTextField(
                value = answer,
                onValueChange = onAnswerChange,
                modifier = ComposeModifier.fillMaxWidth(),
                placeholder = { Text("Optional short answer") },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onEnrich, modifier = ComposeModifier.sizeIn(minHeight = 48.dp)) { Text("Enrich") }
                TextButton(onClick = onSkip, modifier = ComposeModifier.sizeIn(minHeight = 48.dp)) { Text("Skip") }
                TextButton(onClick = onSnooze, modifier = ComposeModifier.sizeIn(minHeight = 48.dp)) { Text("Snooze") }
                TextButton(onClick = onDismiss, modifier = ComposeModifier.sizeIn(minHeight = 48.dp)) { Text("Dismiss") }
            }
        }
    }
}

@Composable
private fun CaptureChip(label: String, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = ComposeModifier.sizeIn(minWidth = 56.dp, minHeight = 56.dp),
    ) { Text(label) }
}

@Composable
private fun EmptyLibrary(onCapture: (String) -> Unit) {
    Column {
        Text("No ideas yet. Tap Capture or use the home-screen widget.")
        Spacer(ComposeModifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CaptureChip("Voice") { onCapture("voice") }
            CaptureChip("Stylus") { onCapture("stylus") }
            CaptureChip("Text") { onCapture("text") }
        }
    }
}

@Composable
private fun EmptyDetail() {
    Box(modifier = ComposeModifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text("Select an idea to see it here.", color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun IdeaRow(idea: Idea, selected: Boolean, onClick: () -> Unit) {
    Surface(
        modifier = ComposeModifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .semantics { contentDescription = "${modeLabel(idea.mode)} idea, ${idea.snippet()}" },
        shape = RoundedCornerShape(16.dp),
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(modifier = ComposeModifier.padding(16.dp)) {
            ModeBadge(idea.mode)
            Spacer(ComposeModifier.height(4.dp))
            Text(idea.snippet(), style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
fun ModeBadge(mode: CaptureMode) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
    ) {
        Text(
            text = modeLabel(mode),
            modifier = ComposeModifier.padding(horizontal = 8.dp, vertical = 4.dp),
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            style = MaterialTheme.typography.labelMedium,
        )
    }
}

fun modeLabel(mode: CaptureMode): String = when (mode) {
    CaptureMode.TEXT -> "Text"
    CaptureMode.STYLUS -> "Stylus"
    CaptureMode.VOICE -> "Voice"
}

@Composable
private fun IdeaDetailPane(
    idea: Idea,
    session: VaultSession,
    projects: List<Project>,
    onChanged: () -> Unit,
    showBack: Boolean,
    onBack: () -> Unit,
) {
    var editing by remember(idea.id) { mutableStateOf(false) }
    var draftText by remember(idea.id, idea.typedText) { mutableStateOf(idea.typedText.ifBlank { idea.transcript }) }
    var confirmDelete by remember(idea.id) { mutableStateOf(false) }
    var suggestion by remember(idea.id) { mutableStateOf<ProjectSuggestion?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(idea.id, idea.projectId, idea.updatedAtEpochMs) {
        suggestion = session.suggestProject().suggest(idea.id)
    }
    Column(
        modifier = ComposeModifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
    ) {
        if (showBack) {
            TextButton(onClick = onBack, modifier = ComposeModifier.sizeIn(minHeight = 48.dp)) { Text("Back") }
        }
        ModeBadge(idea.mode)
        Spacer(ComposeModifier.height(8.dp))
        Text(modeLabel(idea.mode) + " idea", style = MaterialTheme.typography.headlineSmall)
        Spacer(ComposeModifier.height(12.dp))
        val assigned = projects.firstOrNull { it.id == idea.projectId }
        Text(
            text = "Project: ${assigned?.name ?: "None"}",
            style = MaterialTheme.typography.labelLarge,
        )
        Spacer(ComposeModifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            projects.filter { !it.archived }.forEach { project ->
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            session.assignProject().assign(idea.id, project.id)
                            onChanged()
                        }
                    },
                    modifier = ComposeModifier.sizeIn(minHeight = 48.dp),
                ) { Text(project.name) }
            }
            if (idea.projectId != null) {
                TextButton(
                    onClick = {
                        scope.launch {
                            session.assignProject().unassign(idea.id)
                            onChanged()
                        }
                    },
                    modifier = ComposeModifier.sizeIn(minHeight = 48.dp),
                ) { Text("Clear project") }
            }
        }
        val currentSuggestion = suggestion
        if (currentSuggestion != null && idea.projectId == null) {
            Spacer(ComposeModifier.height(8.dp))
            Text("Looks like this belongs to ${currentSuggestion.label}")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        scope.launch {
                            session.suggestProject().accept(
                                idea.id,
                                ProjectId(currentSuggestion.projectId),
                                session.assignProject(),
                            )
                            onChanged()
                        }
                    },
                    modifier = ComposeModifier.sizeIn(minHeight = 48.dp),
                ) { Text("Accept") }
                TextButton(
                    onClick = {
                        scope.launch {
                            session.suggestProject().dismiss(idea.id, ProjectId(currentSuggestion.projectId))
                            suggestion = null
                        }
                    },
                    modifier = ComposeModifier.sizeIn(minHeight = 48.dp),
                ) { Text("Dismiss") }
            }
        }
        Spacer(ComposeModifier.height(12.dp))
        if (idea.mode == CaptureMode.VOICE) {
            AudioPlayerBar(session = session, idea = idea)
            Spacer(ComposeModifier.height(8.dp))
            Text(transcriptLabel(idea.transcriptStatus), style = MaterialTheme.typography.labelMedium)
            if (idea.transcript.isNotBlank()) {
                Spacer(ComposeModifier.height(8.dp))
                Text(idea.transcript, fontSize = 16.sp)
            }
        }
        if (idea.mode == CaptureMode.STYLUS) {
            InkDetail(session = session, idea = idea)
        }
        if (idea.mode == CaptureMode.TEXT || idea.typedText.isNotBlank()) {
            if (editing) {
                OutlinedTextField(
                    value = draftText,
                    onValueChange = { draftText = it },
                    modifier = ComposeModifier
                        .fillMaxWidth()
                        .height(180.dp),
                )
                Row {
                    Button(
                        onClick = {
                            scope.launch {
                                val updated = session.editIdea().editText(idea.id, draftText)
                                if (updated != null) session.recordIdeaChange(updated)
                                editing = false
                                onChanged()
                            }
                        },
                        modifier = ComposeModifier.sizeIn(minHeight = 48.dp),
                    ) { Text("Save") }
                    TextButton(onClick = { editing = false }) { Text("Cancel") }
                }
            } else {
                Text(idea.typedText.ifBlank { idea.snippet() }, fontSize = 18.sp)
            }
        }
        Spacer(ComposeModifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (idea.mode == CaptureMode.TEXT) {
                OutlinedButton(onClick = { editing = true }, modifier = ComposeModifier.sizeIn(minHeight = 48.dp)) {
                    Text("Edit")
                }
            }
            OutlinedButton(onClick = { confirmDelete = true }, modifier = ComposeModifier.sizeIn(minHeight = 48.dp)) {
                Text("Delete")
            }
        }
        if (confirmDelete) {
            Spacer(ComposeModifier.height(8.dp))
            Text("Delete this idea?")
            Row {
                Button(
                    onClick = {
                        scope.launch {
                            val deleted = session.deleteIdea().delete(idea.id)
                            if (deleted != null) session.recordIdeaChange(deleted)
                            confirmDelete = false
                            onChanged()
                        }
                    },
                    modifier = ComposeModifier.sizeIn(minHeight = 48.dp),
                ) { Text("Delete") }
                TextButton(onClick = { confirmDelete = false }) { Text("Keep") }
            }
        }
    }
}

@Composable
private fun InkDetail(session: VaultSession, idea: Idea) {
    var document by remember(idea.id) { mutableStateOf(com.morogoyo.ideavault.core.InkDocument()) }
    var preview by remember(idea.id) { mutableStateOf<android.graphics.Bitmap?>(null) }
    LaunchedEffect(idea.id, idea.inkBlob, idea.inkPreviewBlob) {
        withContext(Dispatchers.IO) {
            val db = session.ensureOpen()
            val inkBytes = idea.inkBlob?.let { db.blobs.get(it) }
            document = inkBytes?.toString(Charsets.UTF_8)?.let { InkCodec.decode(it) }
                ?: com.morogoyo.ideavault.core.InkDocument()
            preview = idea.inkPreviewBlob?.let { db.blobs.get(it) }?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
        }
    }
    val bitmap = preview
    if (bitmap != null) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = "Handwritten idea preview",
            modifier = ComposeModifier
                .fillMaxWidth()
                .height(240.dp),
        )
    } else {
        InkPreview(
            document = document,
            modifier = ComposeModifier
                .fillMaxWidth()
                .height(240.dp),
        )
    }
    if (idea.ocrText.isNotBlank()) {
        Spacer(ComposeModifier.height(8.dp))
        Text(idea.ocrText)
    }
}

@Composable
private fun AudioPlayerBar(session: VaultSession, idea: Idea) {
    var playing by remember(idea.id) { mutableStateOf(false) }
    var player by remember(idea.id) { mutableStateOf<MediaPlayer?>(null) }
    var source by remember(idea.id) { mutableStateOf<ByteArrayMediaDataSource?>(null) }
    fun releasePlayback() {
        runCatching { player?.release() }
        runCatching { source?.close() }
        player = null
        source = null
        playing = false
    }
    DisposableEffect(idea.id) {
        onDispose { releasePlayback() }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(
            onClick = {
                val current = player
                if (current != null && playing) {
                    current.pause()
                    playing = false
                } else if (current != null) {
                    current.start()
                    playing = true
                } else {
                    val hash = idea.audioBlob ?: return@Button
                    kotlinx.coroutines.MainScope().launch {
                        val bytes = withContext(Dispatchers.IO) { session.ensureOpen().blobs.get(hash) } ?: return@launch
                        try {
                            releasePlayback()
                            val dataSource = ByteArrayMediaDataSource(bytes)
                            val mediaPlayer = MediaPlayer().apply {
                                setDataSource(dataSource)
                                setOnCompletionListener { playing = false }
                                setOnErrorListener { _, _, _ ->
                                    releasePlayback()
                                    true
                                }
                                prepare()
                                start()
                            }
                            source = dataSource
                            player = mediaPlayer
                            playing = true
                        } catch (_: Exception) {
                            releasePlayback()
                        }
                    }
                }
            },
            modifier = ComposeModifier.sizeIn(minHeight = 48.dp),
        ) {
            Text(if (playing) "Pause" else "Play audio")
        }
    }
}

private fun transcriptLabel(status: TranscriptStatus): String = when (status) {
    TranscriptStatus.QUEUED, TranscriptStatus.UNAVAILABLE -> "Transcript queued — will run when available"
    TranscriptStatus.RUNNING -> "Transcribing…"
    TranscriptStatus.FAILED -> "Couldn't transcribe — Retry"
    TranscriptStatus.NO_SPEECH -> "No speech detected — audio saved"
    TranscriptStatus.READY -> "Transcript"
    TranscriptStatus.NONE -> ""
}
