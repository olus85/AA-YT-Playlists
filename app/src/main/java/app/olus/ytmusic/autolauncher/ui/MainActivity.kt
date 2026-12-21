package app.olus.ytmusic.autolauncher.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import app.olus.ytmusic.autolauncher.ui.navigation.AutoBeatsRoot
import app.olus.ytmusic.autolauncher.ui.theme.AutoBeatsTheme
import app.olus.ytmusic.autolauncher.ui.theme.ObsidianBg
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private var pendingSharedUrl by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        handleIncomingIntent(intent)

        setContent {
            AutoBeatsTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = ObsidianBg
                ) {
                    AutoBeatsRoot(
                        sharedUrl = pendingSharedUrl,
                        onSharedUrlConsumed = { pendingSharedUrl = null }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        intent ?: return
        val extracted = when (intent.action) {
            Intent.ACTION_SEND -> {
                if (intent.type == "text/plain") {
                    extractYouTubeUrl(intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty())
                } else null
            }
            Intent.ACTION_VIEW -> extractYouTubeUrl(intent.dataString.orEmpty())
            else -> null
        }
        if (!extracted.isNullOrBlank()) {
            pendingSharedUrl = extracted
        }
    }

    private fun extractYouTubeUrl(text: String): String? {
        val regex = Regex("https?://(?:music\\.|www\\.)?(?:youtube\\.com|youtu\\.be)/\\S+")
        return regex.find(text)?.value
    }
}
