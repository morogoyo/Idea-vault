package com.morogoyo.ideavault.widget

import android.content.Context
import com.morogoyo.ideavault.IdeaVaultApplication
import kotlinx.coroutines.runBlocking

/**
 * Reads widget glance content from the encrypted SQLCipher store only.
 */
class EncryptedWidgetContentLoader : WidgetUnlockedLoader {
    override fun load(context: Context): WidgetUnlockedSnapshot {
        val session = (context.applicationContext as IdeaVaultApplication).session
        return runBlocking {
            val db = session.ensureOpen()
            val ideas = db.store.listRecent(6)
            val prompt = com.morogoyo.ideavault.core.prompt.PromptSurfacePaths.widgetLoader(session.prompts())
            val counts = db.store.countByProject()
            val chips = db.projects.listActive().map { project ->
                WidgetProjectChip(
                    projectId = project.id.value,
                    name = project.name,
                    ideaCount = counts[project.id] ?: 0,
                )
            }
            WidgetUnlockedSnapshot(
                recentIdeas = ideas.map { WidgetIdeaPreview(it.id.value, it.snippet()) },
                prompt = prompt?.let {
                    WidgetPromptPreview(it.id, it.ideaId.value, it.question)
                },
                projectChips = chips,
                storeAvailable = true,
                vaultOpened = true,
            )
        }
    }
}

class EncryptedWidgetPromptHandler : WidgetPromptHandler {
    override fun skip(context: Context, promptId: String) {
        mutate(context) { it.skip(promptId) }
    }

    override fun snooze(context: Context, promptId: String) {
        mutate(context) { it.snooze(promptId) }
    }

    override fun dismiss(context: Context, promptId: String) {
        mutate(context) { it.dismiss(promptId) }
    }

    private fun mutate(context: Context, block: suspend (com.morogoyo.ideavault.core.usecase.PromptUseCases) -> Unit) {
        val keyguard = context.getSystemService(android.app.KeyguardManager::class.java)
        if (keyguard.isDeviceLocked || keyguard.isKeyguardLocked) return
        val session = (context.applicationContext as IdeaVaultApplication).session
        runBlocking {
            block(session.prompts())
        }
    }
}
