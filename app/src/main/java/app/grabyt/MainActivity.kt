package app.grabyt

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import app.grabyt.ui.main.GrabYtRoot
import app.grabyt.ui.main.MainViewModel
import app.grabyt.ui.theme.GrabYtTheme

/** Single-Activity host for the three-tab Compose UI. */
class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            GrabYtTheme {
                GrabYtRoot(viewModel = viewModel)
            }
        }
    }
}
