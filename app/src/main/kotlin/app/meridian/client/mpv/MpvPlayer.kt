package app.meridian.client.mpv

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.system.ErrnoException
import android.system.Os
import android.util.Log
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.VideoSize
import androidx.media3.common.audio.AudioFocusRequestCompat
import androidx.media3.common.audio.AudioManagerCompat
import androidx.media3.common.text.Cue
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.Size
import androidx.media3.common.util.Util
import app.meridian.client.BuildConfig
import app.meridian.client.disc.Disc
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import java.io.File
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * mpv behind Media3's player interface, so that the screen, the media session and the view model
 * work with it as they do with ExoPlayer. One file at a time.
 *
 * Text subtitles come out as cues for the app to draw, unless [styledSubtitles] leaves the styled
 * kind (ASS) to mpv's own renderer; pictures of text are always drawn by mpv. Subtitle files next
 * to the film are offered as tracks but neither read nor drawn here: the app has their lines.
 */
internal class MpvPlayer(
    private val context: Context,
    private val settings: MpvSettings,
    private val sources: MpvSources,
    private val rewindMs: Long,
    private val forwardMs: Long,
    private val exactSeek: Boolean,
) : SimpleBasePlayer(Looper.getMainLooper()) {

    private val main = Handler(Looper.getMainLooper())
    private val mpv = MpvLib.create().also { if (it == 0L) throw IllegalStateException("mpv did not start") }
    private val sourceReference: Long

    // What the player is told to do.
    private var item: MediaItem? = null
    private var wantsPlay = false
    private var speed = PlaybackParameters.DEFAULT
    private var selection = TrackSelectionParameters.DEFAULT
    private var released = false

    // What mpv says, on the main thread.
    private var state = Player.STATE_IDLE
    private var error: PlaybackException? = null
    private var loaded = false
    private var restarting = false
    private var starved = false
    private var ended = false

    /** The first picture of a file: [pictured] once it is there, [revealed] while the player tells of it. */
    private var pictured = false
    private var revealed = false
    private var durationMs = C.TIME_UNSET
    private var bufferedMs = 0L
    private var width = 0
    private var height = 0
    private var tracks = emptyList<MpvTrack>()
    private var text = ""

    /** Counts the files given to mpv; [entry] is mpv's number for the last one, and [started] for the one it is on. */
    private var file = 0
    private var entry = 0L
    private var started = 0L

    /** Last place mpv reported and when, for the time in between. */
    private class Clock(val positionMs: Long, val at: Long, val rate: Float)

    @Volatile private var clock = Clock(0, 0, 0f)
    @Volatile private var pendingSeekMs = C.TIME_UNSET

    private var surfaceHolder: SurfaceHolder? = null
    private var surfaceReference = 0L
    private var surfaceSize = Size.UNKNOWN

    /** Changes of the surface, in order and off the main thread. */
    private val surfaceWork = Executors.newSingleThreadExecutor { Thread(it, "mpv-surface") }

    /** For the next file: colours that only mpv's renderer gets right, see [MpvSettings.decoder]. */
    var exactColors = false

    /** Lets mpv draw styled subtitles as their makers meant them; off, they come out as plain text. */
    var styledSubtitles = true
        set(value) {
            if (field == value) return
            field = value
            applySubtitles()
        }

    private val holderCallback = object : SurfaceHolder.Callback {
        override fun surfaceCreated(holder: SurfaceHolder) = attach(holder.surface)

        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = resize(width, height)

        override fun surfaceDestroyed(holder: SurfaceHolder) = detach()
    }

    /** Headphones came out: the film stops rather than go on aloud. */
    private val unplugged = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!wantsPlay || released) return
            wantsPlay = false
            applyPause()
            refreshClock()
            invalidateState()
        }
    }

    init {
        for ((name, value) in settings.options(context)) option(name, value)
        if (BuildConfig.DEBUG) MpvLib.log(mpv, "v")
        sourceReference = MpvLib.serve(mpv, sources)
        val result = MpvLib.initialize(mpv)
        check(result >= 0 && sourceReference != 0L) { "mpv did not start ($result)" }
        OBSERVED.forEach { MpvLib.observe(mpv, it) }
        thread(name = "mpv-events") { listen() }
        ContextCompat.registerReceiver(
            context, unplugged, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    private fun option(name: String, value: String) {
        val result = MpvLib.set(mpv, name, value)
        if (result < 0) Log.w(TAG, "mpv does not take $name=$value ($result)")
    }

    private fun tell(name: String, value: String) {
        if (!released) MpvLib.setAsync(mpv, name, value)
    }

    private fun command(vararg args: String) {
        if (!released) MpvLib.command(mpv, 0, *args)
    }

    // region Events

    private fun listen() {
        while (true) {
            val event = MpvLib.nextEvent(mpv, -1.0) ?: continue
            when {
                event.kind == MpvLib.EVENT_SHUTDOWN -> break
                event.kind == MpvLib.EVENT_LOG -> Log.d(TAG, "[${event.name}] ${event.value?.trimEnd()}")
                // Comes with every frame, too often for the main thread.
                event.kind == MpvLib.EVENT_PROPERTY && event.name == "time-pos" -> event.value?.toDoubleOrNull()?.let {
                    if (pendingSeekMs == C.TIME_UNSET) clock = Clock((it * 1000).toLong(), SystemClock.elapsedRealtime(), clock.rate)
                }
                else -> {
                    // mpv tells of changes only, and two files may have the same length or size.
                    val facts = if (event.kind == MpvLib.EVENT_FILE_LOADED || event.kind == MpvLib.EVENT_PLAYBACK_RESTART) {
                        FACTS.associateWith { MpvLib.get(mpv, it) }
                    } else {
                        emptyMap()
                    }
                    main.post { if (!released) handle(event, facts) }
                }
            }
        }
        surfaceWork.shutdown()
        surfaceWork.awaitTermination(Long.MAX_VALUE, TimeUnit.NANOSECONDS)
        MpvLib.terminate(mpv)
        MpvLib.release(sourceReference)
    }

    private fun handle(event: MpvLib.Event, facts: Map<String, String?>) {
        when (event.kind) {
            MpvLib.EVENT_COMMAND_REPLY -> if (event.detail == file.toLong()) {
                if (event.error < 0) fail(event.error, null) else entry = event.entry
            }
            MpvLib.EVENT_START_FILE -> started = event.entry
            MpvLib.EVENT_FILE_LOADED -> if (current) loaded = true
            MpvLib.EVENT_PLAYBACK_RESTART -> if (current) {
                restarting = false
                pendingSeekMs = C.TIME_UNSET
                revealed = !pictured
                pictured = true
            }
            MpvLib.EVENT_END_FILE -> {
                if (current && event.detail == MpvLib.END_ERROR.toLong()) fail(event.error, event.value)
                started = 0
            }
            MpvLib.EVENT_PROPERTY -> property(event.name ?: return, event.value)
            else -> return
        }
        facts.forEach(::property)
        refresh()
        revealed = false
    }

    /** Whether mpv is on the file it was last given: events of an earlier one may still arrive. */
    private val current: Boolean get() = entry != 0L && started == entry

    private fun property(name: String, value: String?) {
        if (!current) return
        when (name) {
            "duration" -> durationMs = value?.toDoubleOrNull()?.let { (it * 1000).toLong() } ?: C.TIME_UNSET
            "demuxer-cache-time" -> bufferedMs = value?.toDoubleOrNull()?.let { (it * 1000).toLong() } ?: 0
            "paused-for-cache" -> starved = value == "yes"
            "eof-reached" -> {
                ended = value == "yes"
                val trouble = sources.trouble
                if (ended && trouble != null) {
                    ended = false
                    fail(0, trouble.message)
                }
            }
            "dwidth" -> width = value?.toIntOrNull() ?: 0
            "dheight" -> height = value?.toIntOrNull() ?: 0
            "track-list" -> {
                val languages = (item?.localConfiguration?.tag as? Disc)?.title?.languages.orEmpty()
                tracks = MpvTrack.parse(value.orEmpty()).map {
                    if (it.language != null) it else it.copy(language = languages[it.sourceId?.toInt()])
                }
                applySelection()
            }
            "sub-text" -> text = value.orEmpty()
        }
    }

    private fun fail(code: Int, message: String?) {
        val trouble = sources.trouble
        val kind = when {
            trouble != null -> PlaybackException.ERROR_CODE_IO_UNSPECIFIED
            code == ERROR_VIDEO_OUTPUT || code == ERROR_NOTHING_TO_PLAY -> PlaybackException.ERROR_CODE_DECODING_FAILED
            code == ERROR_UNKNOWN_FORMAT -> PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED
            else -> PlaybackException.ERROR_CODE_UNSPECIFIED
        }
        error = PlaybackException(message, trouble, kind)
        sources.trouble = null
        state = Player.STATE_IDLE
        command("stop")
    }

    private fun refresh() {
        if (state != Player.STATE_IDLE) {
            state = when {
                ended -> Player.STATE_ENDED
                !loaded || restarting || starved -> Player.STATE_BUFFERING
                else -> Player.STATE_READY
            }
        }
        val rate = if (state == Player.STATE_READY && wantsPlay && !quieted) speed.speed else 0f
        if (rate != clock.rate) clock = Clock(positionMs(), SystemClock.elapsedRealtime(), rate)
        invalidateState()
    }

    private fun positionMs(): Long {
        pendingSeekMs.let { if (it != C.TIME_UNSET) return it }
        val now = clock
        // A clock that has not been told for a while has stopped.
        val passed = (SystemClock.elapsedRealtime() - now.at).coerceIn(0, 500)
        val at = now.positionMs + (passed * now.rate).toLong()
        return if (durationMs == C.TIME_UNSET) at else at.coerceAtMost(durationMs)
    }

    // endregion

    // region Player

    override fun getState(): State {
        val builder = State.Builder()
            .setAvailableCommands(COMMANDS)
            .setPlayWhenReady(
                wantsPlay,
                if (quieted) Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS else Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST,
            )
            .setPlaybackState(state)
            .setPlaybackSuppressionReason(
                if (quieted) Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS else Player.PLAYBACK_SUPPRESSION_REASON_NONE,
            )
            .setPlayerError(error)
            .setIsLoading(state == Player.STATE_BUFFERING)
            .setPlaybackParameters(speed)
            .setTrackSelectionParameters(selection)
            .setSeekBackIncrementMs(rewindMs)
            .setSeekForwardIncrementMs(forwardMs)
            .setVideoSize(if (width > 0 && height > 0) VideoSize(width, height) else VideoSize.UNKNOWN)
            .setSurfaceSize(surfaceSize)
            .setAudioAttributes(AUDIO)
            .setCurrentCues(cues())
            .setNewlyRenderedFirstFrame(revealed)
        val item = item ?: return builder.setPlaybackState(if (state == Player.STATE_IDLE) state else Player.STATE_ENDED).build()
        val data = MediaItemData.Builder(file)
            .setMediaItem(item)
            .setTracks(MpvTrack.group(tracks, sidecars(), chosenSidecar()))
            .setDurationUs(if (durationMs == C.TIME_UNSET) C.TIME_UNSET else durationMs * 1000)
            .setIsSeekable(true)
            .setIsPlaceholder(!loaded)
            .build()
        return builder.setPlaylist(ImmutableList.of(data))
            .setCurrentMediaItemIndex(0)
            .setContentPositionMs { positionMs() }
            .setContentBufferedPositionMs { maxOf(bufferedMs, positionMs()) }
            .build()
    }

    private fun cues(): CueGroup {
        val shown = text.takeIf { it.isNotBlank() && !drawnByMpv() } ?: return CueGroup.EMPTY_TIME_ZERO
        return CueGroup(listOf(Cue.Builder().setText(shown.trim()).build()), positionMs() * 1000)
    }

    override fun handleSetMediaItems(mediaItems: List<MediaItem>, startIndex: Int, startPositionMs: Long): ListenableFuture<*> {
        item = mediaItems.firstOrNull()
        forget()
        pendingSeekMs = if (startPositionMs == C.TIME_UNSET) 0 else startPositionMs
        if (state != Player.STATE_IDLE) load()
        return done()
    }

    override fun handlePrepare(): ListenableFuture<*> {
        if (state == Player.STATE_IDLE && item != null) {
            val from = positionMs()
            error = null
            forget()
            pendingSeekMs = from
            load()
        }
        return done()
    }

    private fun forget() {
        loaded = false
        restarting = false
        starved = false
        ended = false
        pictured = false
        durationMs = C.TIME_UNSET
        bufferedMs = 0
        width = 0
        height = 0
        tracks = emptyList()
        text = ""
    }

    private fun load() {
        val local = item?.localConfiguration ?: return
        sources.clear()
        val parts = ((local.tag as? Disc)?.clips ?: listOf(local.uri)).map(sources::addressOf)
        // Several clips play as one film.
        val address = parts.singleOrNull() ?: parts.joinToString(";", "edl://") { "%${it.length}%$it" }
        state = Player.STATE_BUFFERING
        entry = 0
        file++
        restarting = true
        tell("hwdec", settings.decoder(exactColors))
        // A list may otherwise not name streams of ours; this one was made right here.
        val listed = if (parts.size > 1) ",load-unsafe-playlists=yes" else ""
        MpvLib.command(mpv, file.toLong(), "loadfile", address, "replace", "-1", "start=${seconds(pendingSeekMs)}$listed")
        applyPause()
    }

    override fun handleStop(): ListenableFuture<*> {
        val at = positionMs()
        state = Player.STATE_IDLE
        forget()
        pendingSeekMs = at
        command("stop")
        focus.abandon()
        return done()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        wantsPlay = playWhenReady
        applyPause()
        refreshClock()
        return done()
    }

    private fun applyPause() {
        if (wantsPlay && state != Player.STATE_IDLE) focus.request() else if (!wantsPlay) focus.abandon()
        tell("pause", if (wantsPlay && !quieted) "no" else "yes")
    }

    private fun refreshClock() {
        val rate = if (state == Player.STATE_READY && wantsPlay && !quieted) speed.speed else 0f
        clock = Clock(positionMs(), SystemClock.elapsedRealtime(), rate)
    }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        val target = (if (positionMs == C.TIME_UNSET) 0 else positionMs).coerceAtLeast(0)
        pendingSeekMs = target
        if (state == Player.STATE_IDLE) return done()
        ended = false
        restarting = true
        state = Player.STATE_BUFFERING
        command("seek", seconds(target), if (exactSeek) "absolute+exact" else "absolute+keyframes")
        return done()
    }

    override fun handleSetPlaybackParameters(playbackParameters: PlaybackParameters): ListenableFuture<*> {
        val at = positionMs()
        speed = PlaybackParameters(playbackParameters.speed)
        tell("speed", String.format(Locale.ROOT, "%.3f", speed.speed))
        clock = Clock(at, SystemClock.elapsedRealtime(), if (clock.rate == 0f) 0f else speed.speed)
        return done()
    }

    override fun handleRelease(): ListenableFuture<*> {
        if (released) return done()
        surfaceHolder?.removeCallback(holderCallback)
        surfaceHolder = null
        detach()
        focus.abandon()
        context.unregisterReceiver(unplugged)
        command("quit")
        released = true
        return done()
    }

    // endregion

    // region Tracks

    private fun sidecars() = item?.localConfiguration?.subtitleConfigurations.orEmpty()

    private fun chosenSidecar(): String? {
        if (C.TRACK_TYPE_TEXT in selection.disabledTrackTypes) return null
        val picked = pickedText()
        sidecars().firstOrNull { picked != null && it.id == picked }?.let { return it.id }
        if (tracks.any { it.type == MpvTrack.Type.Subtitle && it.id == wantedSubtitle() }) return null
        val sidecars = sidecars()
        return (sidecars.spoken { it.language }
            ?: sidecars.firstOrNull { it.selectionFlags and C.SELECTION_FLAG_DEFAULT != 0 })?.id
    }

    /** The track asked for by name. It may be of another file or engine, and then says nothing. */
    private fun pickedText(): String? =
        selection.overrides.keys.firstOrNull { it.type == C.TRACK_TYPE_TEXT }?.getFormat(0)?.id

    /** The subtitle track inside the file to show, by mpv's number. */
    private fun wantedSubtitle(): Int? {
        if (C.TRACK_TYPE_TEXT in selection.disabledTrackTypes) return null
        val own = tracks.filter { it.type == MpvTrack.Type.Subtitle }
        val picked = pickedText()
        if (picked != null) {
            own.firstOrNull { it.formatId == picked }?.let { return it.id }
            if (sidecars().any { it.id == picked }) return null
        }
        return (own.spoken { it.language }
            ?: own.firstOrNull { it.default || it.forced })?.id
    }

    /** The first in a preferred language: as spoken there (`zh-hk`), or else anywhere (`zh`). */
    private fun <T> List<T>.spoken(language: (T) -> String?): T? = selection.preferredTextLanguages.firstNotNullOfOrNull { wanted ->
        val known = mapNotNull { track -> language(track)?.let { track to Util.normalizeLanguageCode(it) } }
        (known.firstOrNull { it.second == wanted } ?: known.firstOrNull { it.second.substringBefore('-') == wanted.substringBefore('-') })?.first
    }

    override fun handleSetTrackSelectionParameters(trackSelectionParameters: TrackSelectionParameters): ListenableFuture<*> {
        selection = trackSelectionParameters
        applySelection()
        return done()
    }

    private fun applySelection() {
        if (tracks.isEmpty()) return
        val audio = selection.overrides.keys.firstOrNull { it.type == C.TRACK_TYPE_AUDIO }?.getFormat(0)?.id
        tracks.firstOrNull { it.type == MpvTrack.Type.Audio && it.formatId == audio }?.let { if (!it.selected) tell("aid", "${it.id}") }
        val subtitle = wantedSubtitle()
        if (tracks.firstOrNull { it.type == MpvTrack.Type.Subtitle && it.selected }?.id != subtitle) {
            tell("sid", subtitle?.toString() ?: "no")
        }
        applySubtitles()
    }

    private fun drawnByMpv(): Boolean {
        val shown = tracks.firstOrNull { it.type == MpvTrack.Type.Subtitle && it.selected } ?: return false
        return shown.picture || styledSubtitles && shown.styled
    }

    private fun applySubtitles() {
        tell("sub-visibility", if (drawnByMpv()) "yes" else "no")
        if (!released) invalidateState()
    }

    /** Size and height of the subtitles mpv draws; the app sees to the others itself. */
    fun placeSubtitles(scale: Float, lift: Float) {
        tell("sub-scale", String.format(Locale.ROOT, "%.2f", scale))
        tell("sub-pos", String.format(Locale.ROOT, "%.1f", 100 - lift * 100))
    }

    /** Seconds by which sound and subtitles come later than the picture. */
    fun delay(audio: Float, text: Float) {
        tell("audio-delay", String.format(Locale.ROOT, "%.3f", audio))
        tell("sub-delay", String.format(Locale.ROOT, "%.3f", text))
    }

    // endregion

    // region Surface

    override fun handleSetVideoOutput(videoOutput: Any): ListenableFuture<*> {
        surfaceHolder?.removeCallback(holderCallback)
        surfaceHolder = null
        when (videoOutput) {
            is SurfaceView -> hold(videoOutput.holder)
            is SurfaceHolder -> hold(videoOutput)
            is Surface -> attach(videoOutput)
        }
        return done()
    }

    private fun hold(holder: SurfaceHolder) {
        surfaceHolder = holder
        holder.addCallback(holderCallback)
        if (holder.surface?.isValid == true) {
            attach(holder.surface)
            holder.surfaceFrame.let { resize(it.width(), it.height()) }
        } else {
            detach()
        }
    }

    override fun handleClearVideoOutput(videoOutput: Any?): ListenableFuture<*> {
        val holder = (videoOutput as? SurfaceView)?.holder ?: videoOutput as? SurfaceHolder
        if (videoOutput == null || holder == null || holder == surfaceHolder) {
            surfaceHolder?.removeCallback(holderCallback)
            surfaceHolder = null
            detach()
        }
        return done()
    }

    private fun attach(surface: Surface) {
        if (released) return
        detach()
        val reference = MpvLib.retain(surface)
        surfaceReference = reference
        surfaceWork.execute {
            MpvLib.set(mpv, "wid", "$reference")
            MpvLib.set(mpv, "vo", settings.videoOutput)
        }
    }

    private fun resize(width: Int, height: Int) {
        surfaceSize = Size(width, height)
        tell("android-surface-size", "${width}x$height")
        if (!released) invalidateState()
    }

    /**
     * Waits for mpv to let go: the surface is gone once its owner has been told. Not for ever, as
     * mpv may itself be waiting for a decoder.
     */
    private fun detach() {
        val reference = surfaceReference
        if (reference == 0L || released) return
        surfaceReference = 0
        surfaceSize = Size.ZERO
        val letGo = CountDownLatch(1)
        surfaceWork.execute {
            MpvLib.set(mpv, "vo", "null")
            MpvLib.set(mpv, "wid", "0")
            MpvLib.release(reference)
            letGo.countDown()
        }
        if (!letGo.await(DETACH_WAIT_MS, TimeUnit.MILLISECONDS)) Log.w(TAG, "mpv still holds the surface")
    }

    // endregion

    // region Audio focus

    /** Another app has the sound for a moment, as during a call. */
    private var quieted = false

    private val focus = object {
        private val manager = context.getSystemService(AudioManager::class.java)
        private var held = false
        private val request = AudioFocusRequestCompat.Builder(AudioManagerCompat.AUDIOFOCUS_GAIN)
            .setAudioAttributes(AUDIO)
            .setOnAudioFocusChangeListener(::changed, main)
            .build()

        fun request() {
            if (held) return
            held = AudioManagerCompat.requestAudioFocus(manager, request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        }

        fun abandon() {
            quieted = false
            if (!held) return
            held = false
            AudioManagerCompat.abandonAudioFocusRequest(manager, request)
        }

        private fun changed(change: Int) {
            if (released) return
            when (change) {
                AudioManager.AUDIOFOCUS_GAIN -> quieted = false
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> quieted = true
                AudioManager.AUDIOFOCUS_LOSS -> {
                    held = false
                    quieted = false
                    wantsPlay = false
                }
            }
            applyPause()
            refreshClock()
            invalidateState()
        }
    }

    // endregion

    companion object {
        private const val TAG = "MeridianMpv"
        private const val DETACH_WAIT_MS = 2_000L
        private const val ERROR_VIDEO_OUTPUT = -15
        private const val ERROR_NOTHING_TO_PLAY = -16
        private const val ERROR_UNKNOWN_FORMAT = -17

        private val OBSERVED = listOf(
            "time-pos", "duration", "demuxer-cache-time", "paused-for-cache", "eof-reached",
            "dwidth", "dheight", "track-list", "sub-text",
        )
        private val FACTS = listOf("duration", "dwidth", "dheight", "track-list")
        private val AUDIO = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build()
        private val COMMANDS = Player.Commands.Builder().addAll(
            Player.COMMAND_PLAY_PAUSE, Player.COMMAND_PREPARE, Player.COMMAND_STOP, Player.COMMAND_RELEASE,
            Player.COMMAND_SEEK_TO_DEFAULT_POSITION, Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
            Player.COMMAND_SEEK_BACK, Player.COMMAND_SEEK_FORWARD, Player.COMMAND_SET_SPEED_AND_PITCH,
            Player.COMMAND_GET_CURRENT_MEDIA_ITEM, Player.COMMAND_GET_TIMELINE, Player.COMMAND_SET_MEDIA_ITEM,
            Player.COMMAND_GET_AUDIO_ATTRIBUTES, Player.COMMAND_SET_VIDEO_SURFACE, Player.COMMAND_GET_TEXT,
            Player.COMMAND_SET_TRACK_SELECTION_PARAMETERS, Player.COMMAND_GET_TRACKS,
        ).build()

        private fun done(): ListenableFuture<*> = Futures.immediateVoidFuture()

        private fun seconds(ms: Long) = String.format(Locale.ROOT, "%.3f", ms / 1000.0)

        /**
         * A folder with the system's fonts for Latin and Chinese text. libass loads all it finds
         * into memory, so it is not shown the rest of them.
         */
        internal fun fonts(context: Context): File = File(context.noBackupFilesDir, "mpv-fonts").apply {
            mkdirs()
            for (name in listOf("Roboto-Regular.ttf", "NotoSansCJK-Regular.ttc")) {
                val link = File(this, name)
                val font = File("/system/fonts", name)
                if (link.exists() || !font.exists()) continue
                try {
                    Os.symlink(font.path, link.path)
                } catch (e: ErrnoException) {
                    Log.w(TAG, "font", e)
                }
            }
        }
    }
}
