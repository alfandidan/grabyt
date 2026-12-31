package app.grabyt

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import app.grabyt.core.ShareIntentParser

/**
 * Wave 1 placeholder share target. It performs the full strict intent validation
 * (SEC-URL-4) so the boundary is already exercised; Wave 2 replaces the placeholder
 * body with the compact modal bottom sheet wired to the repository.
 */
class ShareActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val parsed = parseShareIntent(intent)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                val label = when (parsed) {
                    is ShareIntentParser.Result.Accepted -> "GrabYT: ${parsed.videoId}"
                    is ShareIntentParser.Result.Rejected -> "No YouTube link found"
                }
                PlaceholderScreen(label)
            }
        }
    }

    private fun parseShareIntent(intent: Intent?): ShareIntentParser.Result {
        if (intent == null) return ShareIntentParser.Result.Rejected("no_intent")
        val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
        val stream = intent.getCharSequenceExtra(Intent.EXTRA_STREAM)?.toString()
        return ShareIntentParser.parse(intent.action, intent.type, text, stream)
    }
}
