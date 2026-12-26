package app.meridian.client.ui.player

import android.app.PictureInPictureParams
import android.app.PictureInPictureUiState
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.meridian.client.container
import app.meridian.client.data.Session
import app.meridian.client.ui.theme.MeridianTheme
import kotlin.math.roundToInt

/**
 * Full-screen, landscape playback. One instance plays whatever is picked next, and it shrinks into
 * a picture-in-picture window when the viewer leaves while it plays.
 */
class PlayerActivity : ComponentActivity() {

    private data class Request(val fileId: String, val title: String, val subtitle: String?, val tracks: TrackPick?)

    private var request by mutableStateOf<Request?>(null)
    private var inPip by mutableStateOf(false)
    private var pipPlaying = false
    private var autoPip = true
    private var pipAspect: Float? = null
    private val pipSupported by lazy { packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE) }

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

        // The manifest keeps it landscape; the viewer may let it turn with the phone.
        val options = PlayerOptions.read(PlayerPrefs.of(this))
        autoPip = options.autoPip
        if (options.rotate) requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_USER

        val first = intent.toRequest() ?: run {
            finish()
            return
        }
        request = first

        setContent {
            // Video is watched in the dark whatever the app's theme.
            MeridianTheme(dark = true) {
                val session by container.sessions.session.collectAsStateWithLifecycle(initialValue = Pending)
                when (val current = session) {
                    Pending -> Box(Modifier.fillMaxSize().background(Color.Black))
                    null -> finish()
                    else -> {
                        val signedIn = container.signedIn(current)
                        val vm = viewModel(key = "player@${current.token.hashCode()}") {
                            PlayerViewModel(application, signedIn, container, first.fileId, first.title, first.subtitle)
                        }
                        LaunchedEffect(request) { request?.let { vm.play(it.fileId, it.title, it.subtitle, it.tracks) } }
                        LaunchedEffect(vm.playing, vm.aspect) { updatePip(vm.playing, vm.aspect) }
                        PlayerScreen(
                            vm,
                            inPip,
                            onBack = ::finish,
                            onPip = if (pipSupported) ({ enterPictureInPictureMode(pipParams()) }) else null,
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.toRequest()?.let { request = it }
    }

    /** Before Android 12 the window has to be asked for; later ones enter it on their own. */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (pipSupported && autoPip && pipPlaying && Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            enterPictureInPictureMode(pipParams())
        }
    }

    override fun onPictureInPictureUiStateChanged(pipState: PictureInPictureUiState) {
        super.onPictureInPictureUiStateChanged(pipState)
        // Hide the controls as the animation starts, not once it has ended.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM && pipState.isTransitioningToPip) {
            inPip = true
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPip = isInPictureInPictureMode
        // Closed from the small window rather than expanded: the viewer is done.
        if (!isInPictureInPictureMode && !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) finish()
    }

    private fun updatePip(playing: Boolean, aspect: Float?) {
        pipPlaying = playing
        pipAspect = aspect
        if (pipSupported) setPictureInPictureParams(pipParams())
    }

    private fun pipParams(): PictureInPictureParams {
        val builder = PictureInPictureParams.Builder()
        pipAspect?.coerceIn(MIN_PIP_RATIO, MAX_PIP_RATIO)?.let { ratio ->
            builder.setAspectRatio(Rational((ratio * 1000).roundToInt(), 1000))
            pictureBounds(ratio)?.let { builder.setSourceRectHint(it) }
        }
        // Only while playing: a paused film stays put when the viewer leaves.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (pipPlaying && autoPip) builder.setAutoEnterEnabled(true) else builder.setAutoEnterEnabled(false)
        }
        return builder.build()
    }

    /** Where the picture sits on screen: the player fits it inside the window, centred. */
    private fun pictureBounds(ratio: Float): Rect? {
        val width = window.decorView.width
        val height = window.decorView.height
        if (width == 0 || height == 0) return null
        return if (width.toFloat() / height > ratio) {
            val inner = (height * ratio).roundToInt()
            val left = (width - inner) / 2
            Rect(left, 0, left + inner, height)
        } else {
            val inner = (width / ratio).roundToInt()
            val top = (height - inner) / 2
            Rect(0, top, width, top + inner)
        }
    }

    private fun Intent.toRequest(): Request? {
        val fileId = getStringExtra(EXTRA_FILE)?.takeIf { it.isNotEmpty() } ?: return null
        return Request(fileId, getStringExtra(EXTRA_TITLE).orEmpty(), getStringExtra(EXTRA_SUBTITLE), TrackPick.from(this))
    }

    companion object {
        private const val EXTRA_FILE = "media_file_id"
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_SUBTITLE = "subtitle"

        /** The system refuses windows wider than 2.39:1 or taller than 1:2.39. */
        private const val MAX_PIP_RATIO = 2.39f
        private const val MIN_PIP_RATIO = 0.42f

        /** Sentinel for "the stored session has not been read yet". */
        private val Pending = Session("", "", "")

        fun start(context: Context, mediaFileId: String, title: String, subtitle: String?, tracks: TrackPick? = null) {
            val intent = Intent(context, PlayerActivity::class.java)
                .putExtra(EXTRA_FILE, mediaFileId)
                .putExtra(EXTRA_TITLE, title)
                .putExtra(EXTRA_SUBTITLE, subtitle)
            context.startActivity(tracks?.writeTo(intent) ?: intent)
        }
    }
}
