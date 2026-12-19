package com.morogoyo.ideavault

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier as ComposeModifier
import androidx.compose.ui.unit.dp
import com.morogoyo.ideavault.capture.CaptureActivity
import com.morogoyo.ideavault.capture.CaptureModeExtra
import com.morogoyo.ideavault.core.DefaultProjects
import com.morogoyo.ideavault.widget.WidgetLockRefresh

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Surface(modifier = ComposeModifier.fillMaxSize()) {
                    HomeScreen(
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
        WidgetLockRefresh.refreshAll(this)
    }
}

@Composable
private fun HomeScreen(onCapture: (String) -> Unit) {
    Column(
        modifier = ComposeModifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text = "Idea Vault", style = MaterialTheme.typography.headlineSmall)
        Spacer(modifier = ComposeModifier.height(8.dp))
        Text(text = "Sprint 0 capture spike. Projects: ${DefaultProjects.seeds.joinToString { it.name }}")
        Spacer(modifier = ComposeModifier.height(24.dp))
        CaptureButton("Voice") { onCapture(CaptureModeExtra.VOICE) }
        Spacer(modifier = ComposeModifier.height(12.dp))
        CaptureButton("Stylus") { onCapture(CaptureModeExtra.STYLUS) }
        Spacer(modifier = ComposeModifier.height(12.dp))
        CaptureButton("Text") { onCapture(CaptureModeExtra.TEXT) }
    }
}

@Composable
private fun CaptureButton(label: String, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = ComposeModifier.sizeIn(minWidth = 56.dp, minHeight = 56.dp),
    ) {
        Text(label)
    }
}
