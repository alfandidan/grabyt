package app.grabyt

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.grabyt.ui.share.ShareEvent
import app.grabyt.ui.share.SharePhase
import app.grabyt.ui.share.ShareSheetContent
import app.grabyt.ui.share.ShareTransientMessage
import app.grabyt.ui.share.ShareViewModel
import app.grabyt.ui.theme.GrabYtPalette
import app.grabyt.ui.theme.GrabYtTheme
import kotlinx.coroutines.delay

/**
 * Exported share target. It reads only the standard ACTION_SEND + text/plain
 * extras, hands them to [app.grabyt.core.ShareIntentParser] through the
 * ViewModel, and renders a compact modal sheet over the caller (or just closes
 * when auto-download is on, or the payload is rejected).
 */
class ShareActivity : ComponentActivity() {
    private val viewModel: ShareViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            val action = intent?.action
            val type = intent?.type
            val text = intent?.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
            val stream = intent?.getCharSequenceExtra(Intent.EXTRA_STREAM)?.toString()
            viewModel.start(action, type, text, stream)
            // Drop the original intent so a recreated Activity cannot replay stale extras.
            intent = Intent()
        }

        setContent {
            GrabYtTheme {
                val state by viewModel.state.collectAsStateWithLifecycle()

                LaunchedEffect(Unit) {
                    viewModel.events.collect { event ->
                        when (event) {
                            is ShareEvent.Toast -> Toast.makeText(applicationContext, event.message, Toast.LENGTH_SHORT).show()
                            is ShareEvent.Finish -> finish()
                        }
                    }
                }

                LaunchedEffect(state.phase) {
                    if (state.phase == SharePhase.REJECTED) {
                        val wait = when {
                            state.rejectMessage == "Download started" -> 700L
                            state.rejectMessage != null -> 2000L
                            else -> 300L
                        }
                        delay(wait)
                        finish()
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            if (state.phase == SharePhase.SHEET || state.phase == SharePhase.CHECKING) {
                                GrabYtPalette.Scrim
                            } else {
                                GrabYtPalette.Clear
                            }
                        ),
                ) {
                    when (state.phase) {
                        SharePhase.CHECKING -> Unit

                        SharePhase.SHEET -> ShareSheetContent(
                            state = state,
                            onDismiss = { if (!state.submitting) finish() },
                            onSelectFormat = viewModel::selectFormat,
                            onRememberChange = viewModel::setRemember,
                            onDownload = viewModel::download,
                            onRetryMetadata = viewModel::loadMetadata,
                        )

                        SharePhase.REJECTED -> {
                            val message = state.rejectMessage
                            if (!message.isNullOrBlank()) ShareTransientMessage(message)
                        }

                        SharePhase.AUTO -> ShareTransientMessage("Download started")
                    }
                }
            }
        }
    }
}
