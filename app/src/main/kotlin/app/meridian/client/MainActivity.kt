package app.meridian.client

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import app.meridian.client.ui.MeridianRoot
import app.meridian.client.ui.theme.MeridianTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            MeridianTheme {
                MeridianRoot(container)
            }
        }
    }
}
