package com.morogoyo.ideavault

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier as ComposeModifier
import com.morogoyo.ideavault.capture.CaptureActivity
import com.morogoyo.ideavault.capture.CaptureModeExtra
import com.morogoyo.ideavault.ui.IdeaVaultTheme
import com.morogoyo.ideavault.ui.LibraryScreen
import com.morogoyo.ideavault.widget.WidgetLockRefresh

class MainActivity : ComponentActivity() {
    private var refreshToken by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val session = (application as IdeaVaultApplication).session
        session.openInBackground()
        setContent {
            IdeaVaultTheme {
                Surface(modifier = ComposeModifier.fillMaxSize()) {
                    LibraryScreen(
                        session = session,
                        refreshToken = refreshToken,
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

    override fun onResume() {
        super.onResume()
        refreshToken += 1
        WidgetLockRefresh.refreshAll(this)
    }
}
