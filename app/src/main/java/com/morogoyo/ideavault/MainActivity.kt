package com.morogoyo.ideavault

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier as ComposeModifier
import com.morogoyo.ideavault.capture.CaptureActivity
import com.morogoyo.ideavault.capture.CaptureModeExtra
import com.morogoyo.ideavault.ui.IdeaVaultTheme
import com.morogoyo.ideavault.ui.LibraryScreen
import com.morogoyo.ideavault.ui.ProjectsScreen
import com.morogoyo.ideavault.widget.WidgetLockRefresh

class MainActivity : ComponentActivity() {
    private var refreshToken by mutableIntStateOf(0)
    private var showProjects by mutableStateOf(false)
    private var showSettings by mutableStateOf(false)
    private var showRestore by mutableStateOf(false)
    private var showConflicts by mutableStateOf(false)
    private var selectedIdeaId by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        selectedIdeaId = intent.getStringExtra(EXTRA_IDEA_ID)
        val session = (application as IdeaVaultApplication).session
        session.openInBackground()
        setContent {
            IdeaVaultTheme {
                Surface(modifier = ComposeModifier.fillMaxSize()) {
                    when {
                        showRestore -> com.morogoyo.ideavault.ui.RestoreScreen(
                            session = session,
                            onBack = { showRestore = false },
                        )
                        showSettings -> com.morogoyo.ideavault.ui.SettingsScreen(
                            session = session,
                            onBack = { showSettings = false },
                            onRestore = { showRestore = true },
                        )
                        showConflicts -> com.morogoyo.ideavault.ui.ConflictsScreen(
                            session = session,
                            onBack = { showConflicts = false },
                        )
                        showProjects -> ProjectsScreen(
                            session = session,
                            onBack = { showProjects = false },
                        )
                        else -> LibraryScreen(
                            session = session,
                            refreshToken = refreshToken,
                            initialIdeaId = selectedIdeaId,
                            onOpenProjects = { showProjects = true },
                            onOpenSettings = { showSettings = true },
                            onOpenConflicts = { showConflicts = true },
                            onOpenRestore = { showRestore = true },
                            onCapture = { mode ->
                                startActivity(
                                    Intent(this, CaptureActivity::class.java)
                                        .putExtra(CaptureModeExtra.KEY, mode),
                                )
                            },
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        selectedIdeaId = intent.getStringExtra(EXTRA_IDEA_ID)
        refreshToken += 1
    }

    override fun onResume() {
        super.onResume()
        refreshToken += 1
        WidgetLockRefresh.refreshAll(this)
    }

    companion object {
        const val EXTRA_IDEA_ID = "idea_id"
    }
}
