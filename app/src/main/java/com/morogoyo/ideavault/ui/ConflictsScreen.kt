package com.morogoyo.ideavault.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier as ComposeModifier
import androidx.compose.ui.unit.dp
import com.morogoyo.ideavault.core.storage.StoredConflictCopy
import com.morogoyo.ideavault.core.sync.ConflictResolution
import com.morogoyo.ideavault.core.sync.ConflictResolutionUseCase
import com.morogoyo.ideavault.data.VaultSession
import kotlinx.coroutines.launch

@Composable
fun ConflictsScreen(
    session: VaultSession,
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var conflicts by remember { mutableStateOf<List<StoredConflictCopy>>(emptyList()) }
    var selected by remember { mutableStateOf<StoredConflictCopy?>(null) }

    fun reload() {
        scope.launch {
            conflicts = session.ensureOpen().syncStore.openConflicts()
            if (selected != null && conflicts.none { it.id == selected!!.id }) selected = conflicts.firstOrNull()
        }
    }

    LaunchedEffect(Unit) { reload() }

    Column(
        modifier = ComposeModifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
    ) {
        Row(modifier = ComposeModifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Conflicts", style = MaterialTheme.typography.headlineSmall)
            TextButton(onClick = onBack, modifier = ComposeModifier.sizeIn(minHeight = 48.dp)) { Text("Back") }
        }
        if (conflicts.isEmpty()) {
            Text("No conflict copies.")
        }
        conflicts.forEach { conflict ->
            TextButton(onClick = { selected = conflict }, modifier = ComposeModifier.sizeIn(minHeight = 48.dp)) {
                Text("Idea ${conflict.ideaId.value} · revision ${conflict.losingRevision}")
            }
        }
        selected?.let { conflict ->
            Spacer(ComposeModifier.height(16.dp))
            Row(modifier = ComposeModifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Column(modifier = ComposeModifier.weight(1f)) {
                    Text("This version", style = MaterialTheme.typography.titleMedium)
                    val current = session.let { conflict }
                    Text("Winning revision ${conflict.winningRevision}")
                    Text(conflict.losingIdea.typedText.ifBlank { conflict.losingIdea.snippet() })
                }
                Column(modifier = ComposeModifier.weight(1f)) {
                    Text("Other version", style = MaterialTheme.typography.titleMedium)
                    Text(conflict.losingIdea.typedText.ifBlank { conflict.losingIdea.snippet() })
                    Text(conflict.losingIdea.transcript)
                }
            }
            Spacer(ComposeModifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { resolve(session, conflict, ConflictResolution.KEEP_LOCAL, scope, ::reload) }) {
                    Text("Keep Local")
                }
                OutlinedButton(onClick = { resolve(session, conflict, ConflictResolution.KEEP_REMOTE, scope, ::reload) }) {
                    Text("Keep Remote")
                }
                OutlinedButton(onClick = { resolve(session, conflict, ConflictResolution.KEEP_BOTH, scope, ::reload) }) {
                    Text("Keep Both")
                }
                OutlinedButton(onClick = { resolve(session, conflict, ConflictResolution.MERGE, scope, ::reload) }) {
                    Text("Merge")
                }
            }
        }
    }
}

private fun resolve(
    session: VaultSession,
    conflict: StoredConflictCopy,
    resolution: ConflictResolution,
    scope: kotlinx.coroutines.CoroutineScope,
    reload: () -> Unit,
) {
    scope.launch {
        val db = session.ensureOpen()
        val resolved = ConflictResolutionUseCase(db.store, db.syncStore, { System.currentTimeMillis() }, db.deviceId)
            .resolve(conflict.id, resolution)
        if (resolved != null) session.recordIdeaChange(resolved)
        reload()
    }
}
