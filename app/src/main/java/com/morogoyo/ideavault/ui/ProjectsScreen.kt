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
import androidx.compose.material3.OutlinedTextField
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
import com.morogoyo.ideavault.core.Project
import com.morogoyo.ideavault.data.VaultSession
import kotlinx.coroutines.launch

@Composable
fun ProjectsScreen(
    session: VaultSession,
    onBack: () -> Unit,
) {
    var projects by remember { mutableStateOf<List<Project>>(emptyList()) }
    var newName by remember { mutableStateOf("") }
    var renameId by remember { mutableStateOf<String?>(null) }
    var renameValue by remember { mutableStateOf("") }
    var promptsEnabled by remember { mutableStateOf(true) }
    val scope = rememberCoroutineScope()

    fun reload() {
        scope.launch {
            projects = session.listProjects().all()
            promptsEnabled = session.prompts().promptsEnabled()
        }
    }

    LaunchedEffect(Unit) { reload() }

    Column(
        modifier = ComposeModifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
    ) {
        TextButton(onClick = onBack, modifier = ComposeModifier.sizeIn(minHeight = 48.dp)) { Text("Back") }
        Text("Projects", style = MaterialTheme.typography.headlineSmall)
        Spacer(ComposeModifier.height(12.dp))
        OutlinedTextField(
            value = newName,
            onValueChange = { newName = it },
            modifier = ComposeModifier.fillMaxWidth(),
            placeholder = { Text("New project name") },
            singleLine = true,
        )
        Spacer(ComposeModifier.height(8.dp))
        Button(
            onClick = {
                scope.launch {
                    if (newName.isNotBlank()) {
                        session.createProject().create(newName)
                        newName = ""
                        reload()
                    }
                }
            },
            modifier = ComposeModifier.sizeIn(minHeight = 48.dp),
        ) { Text("Add project") }
        Spacer(ComposeModifier.height(16.dp))
        projects.forEach { project ->
            Column(modifier = ComposeModifier.fillMaxWidth().padding(vertical = 8.dp)) {
                Text(
                    text = if (project.archived) "${project.name} (archived)" else project.name,
                    style = MaterialTheme.typography.titleMedium,
                )
                if (renameId == project.id.value) {
                    OutlinedTextField(
                        value = renameValue,
                        onValueChange = { renameValue = it },
                        modifier = ComposeModifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                scope.launch {
                                    session.renameProject().rename(project.id, renameValue)
                                    renameId = null
                                    reload()
                                }
                            },
                            modifier = ComposeModifier.sizeIn(minHeight = 48.dp),
                        ) { Text("Save name") }
                        TextButton(onClick = { renameId = null }) { Text("Cancel") }
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(
                            onClick = {
                                renameId = project.id.value
                                renameValue = project.name
                            },
                            modifier = ComposeModifier.sizeIn(minHeight = 48.dp),
                        ) { Text("Rename") }
                        if (!project.archived) {
                            TextButton(
                                onClick = {
                                    scope.launch {
                                        session.archiveProject().archive(project.id)
                                        reload()
                                    }
                                },
                                modifier = ComposeModifier.sizeIn(minHeight = 48.dp),
                            ) { Text("Archive") }
                        }
                    }
                }
            }
        }
        Spacer(ComposeModifier.height(24.dp))
        Text("Follow-up prompts", style = MaterialTheme.typography.titleMedium)
        Spacer(ComposeModifier.height(8.dp))
        Button(
            onClick = {
                scope.launch {
                    session.prompts().setPromptsEnabled(!promptsEnabled)
                    reload()
                }
            },
            modifier = ComposeModifier.sizeIn(minHeight = 48.dp),
        ) {
            Text(if (promptsEnabled) "Turn prompts off" else "Turn prompts on")
        }
    }
}
