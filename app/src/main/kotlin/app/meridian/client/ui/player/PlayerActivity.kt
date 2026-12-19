package app.meridian.client.ui.player

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.meridian.client.container
import app.meridian.client.data.Session
import app.meridian.client.ui.theme.MeridianTheme

/** Full-screen, landscape playback of one file. */
class PlayerActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        WindowCompat.getInsetsController(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }

        val fileId = intent.getStringExtra(EXTRA_FILE).orEmpty()
        val title = intent.getStringExtra(EXTRA_TITLE).orEmpty()
        val subtitle = intent.getStringExtra(EXTRA_SUBTITLE)
        if (fileId.isEmpty()) {
            finish()
            return
        }

        setContent {
            MeridianTheme {
                val session by container.sessions.session.collectAsStateWithLifecycle(initialValue = Pending)
                when (val current = session) {
                    Pending -> Box(Modifier.fillMaxSize().background(Color.Black))
                    null -> finish()
                    else -> {
                        val signedIn = container.signedIn(current)
                        val vm = viewModel(key = "$fileId@${current.token.hashCode()}") {
                            PlayerViewModel(application, signedIn, container.appScope, fileId)
                        }
                        PlayerScreen(vm, title, subtitle, onBack = ::finish)
                    }
                }
            }
        }
    }

    companion object {
        private const val EXTRA_FILE = "media_file_id"
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_SUBTITLE = "subtitle"

        /** Sentinel for "the stored session has not been read yet". */
        private val Pending = Session("", "", "")

        fun start(context: Context, mediaFileId: String, title: String, subtitle: String?) {
            context.startActivity(
                Intent(context, PlayerActivity::class.java)
                    .putExtra(EXTRA_FILE, mediaFileId)
                    .putExtra(EXTRA_TITLE, title)
                    .putExtra(EXTRA_SUBTITLE, subtitle),
            )
        }
    }
}
