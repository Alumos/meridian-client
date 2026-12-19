package app.meridian.client.ui.player

import android.app.Application
import android.content.Context
import android.util.Log
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.util.EventLogger
import app.meridian.client.BuildConfig
import app.meridian.client.SignedInScope
import app.meridian.client.api.MeridianException
import app.meridian.client.api.PlaybackSession
import app.meridian.client.api.Tier
import app.meridian.client.api.TranscodeOffer
import app.meridian.client.api.TranscodeSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** A decoder that fails to start (common on TVs) gives way to the next one the system offers. */
private fun renderers(context: Context) = DefaultRenderersFactory(context).setEnableDecoderFallback(true)

/** What is playing: the file itself, or a server conversion at a tier. */
sealed interface Quality {
    data object Original : Quality
    data class Converted(val tier: Tier) : Quality
}

/**
 * Plays one file: the original through the signed `/play` address, or a conversion when a tier is
 * picked. Reports progress, and fetches a fresh address (or a new conversion) when the source
 * fails, resuming where it stopped.
 */
class PlayerViewModel(
    app: Application,
    private val signedIn: SignedInScope,
    private val appScope: CoroutineScope,
    private val mediaFileId: String,
) : AndroidViewModel(app) {

    private val client = signedIn.client

    val player: ExoPlayer = ExoPlayer.Builder(app, renderers(app))
        .setMediaSourceFactory(
            DefaultMediaSourceFactory(
                OkHttpDataSource.Factory(signedIn.playerHttp).setUserAgent(USER_AGENT),
            ),
        )
        .setAudioAttributes(
            AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
            true,
        )
        .setHandleAudioBecomingNoisy(true)
        .setSeekBackIncrementMs(SEEK_STEP_MS)
        .setSeekForwardIncrementMs(SEEK_STEP_MS)
        .build()

    var quality by mutableStateOf<Quality>(Quality.Original)
        private set
    var tiers by mutableStateOf<List<Tier>>(emptyList())
        private set
    var playing by mutableStateOf(false)
        private set
    var switching by mutableStateOf(false)
        private set

    /** A tier waiting for the viewer to agree to use the home's upload. */
    var confirming by mutableStateOf<Tier?>(null)
        private set

    /** A passing notice. */
    var notice by mutableStateOf<String?>(null)

    /** Playback stopped and retrying on its own did not help. */
    var failure by mutableStateOf<String?>(null)
        private set

    private var session: PlaybackSession? = null
    private var offer: TranscodeOffer? = null
    private var conversion: TranscodeSession? = null
    private var confirmed = false
    private val recentRetries = ArrayDeque<Long>()
    private var reopening: Job? = null

    private val listener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            playing = isPlaying
            if (!isPlaying && player.playbackState == Player.STATE_READY) report()
        }

        override fun onPlaybackStateChanged(state: Int) {
            if (state == Player.STATE_ENDED) report()
        }

        override fun onPlayerError(error: PlaybackException) = recover(error)
    }

    init {
        player.addListener(listener)
        if (BuildConfig.DEBUG) player.addAnalyticsListener(EventLogger())
        viewModelScope.launch { open() }
        viewModelScope.launch {
            while (isActive) {
                delay(PROGRESS_EVERY_MS)
                if (player.isPlaying) report()
            }
        }
    }

    private suspend fun open() {
        try {
            val fresh = client.playbackSession(mediaFileId)
            session = fresh
            offer = fresh.transcode
            tiers = fresh.transcode?.tiersFor(fresh.video).orEmpty()
            val start = if (fresh.isPlayed) 0 else fresh.resumePositionMs
            playOriginal(fresh, start)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failure = describe(e)
        }
    }

    private fun playOriginal(source: PlaybackSession, startMs: Long) {
        player.setMediaItem(MediaItem.fromUri(client.absolute(source.playUrl)), startMs)
        player.prepare()
        player.play()
    }

    private fun playConverted(source: TranscodeSession, startMs: Long) {
        val item = MediaItem.Builder()
            .setUri(client.absolute(source.playlistUrl))
            .setMimeType(MimeTypes.APPLICATION_M3U8)
            .build()
        player.setMediaItem(item, startMs)
        player.prepare()
        player.play()
    }

    fun choose(target: Quality) {
        if (target == quality || switching) return
        when (target) {
            Quality.Original -> backToOriginal(player.currentPosition)
            is Quality.Converted ->
                if (offer?.confirm == true && !confirmed) confirming = target.tier
                else convert(target.tier, player.currentPosition)
        }
    }

    fun confirm(tier: Tier) {
        confirmed = true
        confirming = null
        convert(tier, player.currentPosition)
    }

    fun dismissConfirm() {
        confirming = null
    }

    /** Starts over after [failure], from where playback stopped. */
    fun retry() {
        failure = null
        recentRetries.clear()
        reopen(player.currentPosition.takeIf { session != null } ?: -1)
    }

    private fun backToOriginal(positionMs: Long) {
        viewModelScope.launch {
            switching = true
            try {
                val fresh = client.playbackSession(mediaFileId)
                session = fresh
                playOriginal(fresh, positionMs)
                quality = Quality.Original
                closeConversion()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                notice = describe(e)
            } finally {
                switching = false
            }
        }
    }

    private fun convert(tier: Tier, positionMs: Long) {
        viewModelScope.launch {
            switching = true
            try {
                startConversion(tier, positionMs)
            } catch (e: CancellationException) {
                throw e
            } catch (e: MeridianException) {
                if (e.code == "TRANSCODE_CONFIRM") {
                    confirmed = false
                    confirming = tier
                } else {
                    notice = e.message
                }
            } catch (e: Exception) {
                notice = describe(e)
            } finally {
                switching = false
            }
        }
    }

    private suspend fun startConversion(tier: Tier, positionMs: Long) {
        val started = client.transcode(mediaFileId, positionMs, tier.height, tier.defaultKbps, confirmed)
        if (BuildConfig.DEBUG) Log.d(TAG, "transcode ${started.mode} ${started.width}x${started.height} ${started.videoKbps} kbps")
        val previous = conversion
        conversion = started
        playConverted(started, positionMs)
        quality = Quality.Converted(tier)
        previous?.let { old -> appScope.launch { client.closeTranscode(old.sessionId) } }
    }

    private fun closeConversion() {
        val old = conversion ?: return
        conversion = null
        appScope.launch { client.closeTranscode(old.sessionId) }
    }

    /**
     * A drive link expires or a CDN refuses a reconnect; a conversion ends when the server
     * restarts. Get a new source and carry on, a few times a minute at most.
     */
    private fun recover(error: PlaybackException) {
        val now = SystemClock.elapsedRealtime()
        while (recentRetries.isNotEmpty() && now - recentRetries.first() > RETRY_WINDOW_MS) recentRetries.removeFirst()
        if (recentRetries.size >= MAX_RETRIES) {
            failure = "播放失败（${error.errorCodeName}）"
            return
        }
        recentRetries.addLast(now)
        reopen(player.currentPosition, delayMs = RETRY_DELAY_MS * recentRetries.size)
    }

    /** [positionMs] below zero means "the resume point", for a first open that failed. */
    private fun reopen(positionMs: Long, delayMs: Long = 0) {
        reopening?.cancel()
        reopening = viewModelScope.launch {
            delay(delayMs)
            if (positionMs < 0) {
                open()
                return@launch
            }
            try {
                when (val current = quality) {
                    Quality.Original -> {
                        val fresh = client.playbackSession(mediaFileId)
                        session = fresh
                        playOriginal(fresh, positionMs)
                    }
                    is Quality.Converted -> startConversion(current.tier, positionMs)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failure = describe(e)
            }
        }
    }

    private fun report(stopped: Boolean = false) {
        if (session == null) return
        val position = player.currentPosition
        val duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: session?.durationMs ?: 0
        val scope = if (stopped) appScope else viewModelScope
        scope.launch {
            try {
                client.reportProgress(mediaFileId, position, duration, stopped)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The next report carries the position again.
            }
        }
    }

    override fun onCleared() {
        report(stopped = true)
        closeConversion()
        player.removeListener(listener)
        player.release()
    }

    private fun describe(e: Exception): String = when (e) {
        is MeridianException -> e.message
        else -> "连不上服务器：${e.message ?: e::class.simpleName}"
    }

    companion object {
        private const val TAG = "MeridianPlayer"
        val USER_AGENT = "Meridian-Android/${BuildConfig.VERSION_NAME}"
        private const val SEEK_STEP_MS = 10_000L
        private const val PROGRESS_EVERY_MS = 10_000L
        private const val RETRY_WINDOW_MS = 60_000L
        private const val RETRY_DELAY_MS = 1_000L
        private const val MAX_RETRIES = 3
    }
}
