package app.meridian.client

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import app.meridian.client.ui.MeridianRoot
import app.meridian.client.ui.UpdateDialog
import app.meridian.client.ui.theme.MeridianTheme

class MainActivity : ComponentActivity() {
    // Without it, connections to a LAN server just time out on Android 17+.
    private val askLocalNetwork =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        askForHighestRefreshRate()
        if (savedInstanceState == null &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN &&
            checkSelfPermission(Manifest.permission.ACCESS_LOCAL_NETWORK) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            askLocalNetwork.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
        }
        container.updater.checkQuietly()
        setContent {
            MeridianTheme {
                MeridianRoot(container)
                UpdateDialog(container.updater)
            }
        }
    }

    /** Many phones keep an app at 60 Hz until it asks; the player leaves the rate to the film. */
    private fun askForHighestRefreshRate() {
        val display = ContextCompat.getDisplayOrDefault(this)
        val now = display.mode
        val best = display.supportedModes
            .filter { it.physicalWidth == now.physicalWidth && it.physicalHeight == now.physicalHeight }
            .maxByOrNull { it.refreshRate } ?: return
        window.attributes = window.attributes.apply { preferredDisplayModeId = best.modeId }
    }
}
