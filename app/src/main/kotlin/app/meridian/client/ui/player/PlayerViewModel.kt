package app.meridian.client.ui.player

import android.app.Application
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.net.toUri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.text.Cue
import androidx.media3.common.text.CueGroup
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.source.ConcatenatingMediaSource2
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.util.EventLogger
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.session.MediaSession
import app.meridian.client.AppContainer
import app.meridian.client.BuildConfig
import app.meridian.client.SignedInScope
import app.meridian.client.api.DanmakuComment
import app.meridian.client.api.DanmakuWindow
import app.meridian.client.api.Episode
import app.meridian.client.api.MediaStream
import app.meridian.client.api.MeridianException
import app.meridian.client.api.PlaybackSession
import app.meridian.client.api.SessionSubtitle
import app.meridian.client.api.SubtitleTranslator
import app.meridian.client.api.Tier
import app.meridian.client.api.TranscodeOffer
import app.meridian.client.api.TranscodeSession
import app.meridian.client.api.languageName
import app.meridian.client.disc.Disc
import app.meridian.client.disc.DiscException
import app.meridian.client.mpv.MpvPicture
import app.meridian.client.mpv.MpvPlayer
import app.meridian.client.mpv.MpvSettings
import app.meridian.client.mpv.MpvSources
import app.meridian.client.ui.home.episodeLabel
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.CancellationException
import java.io.IOException
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Request

/** What is playing: the file itself, or a server conversion at a tier. */
sealed interface Quality {
    data object Original : Quality
    data class Converted(val tier: Tier) : Quality
}

/** How the picture fills the screen before any pinch. */
enum class FitMode(val label: String) {
    /** All of the picture, with bars where the shapes differ. */
    Fit("适应"),

    /** The whole screen, stretched. */
    Stretch("填充"),

    /** The whole screen, cutting off what does not fit. */
    Crop("裁切"),
}

/** An audio track by its place among the file's audio tracks, which a conversion maps to a stream. */
data class AudioChoice(val ordinal: Int, val label: String)

/** A subtitle track: `s:<id>` for the server's sidecars, `e:<n>` for the n-th one inside the file. */
data class TextChoice(val key: String, val label: String)

/**
 * Plays a file, and the episodes after it: the original through the signed `/play` address, or a
 * conversion when a tier is picked. Keeps the chosen audio, subtitles and speed across sources,
 * reports progress, and fetches a fresh address (or a new conversion) when the source fails.
 */
class PlayerViewModel(
    app: Application,
    private val signedIn: SignedInScope,
    private val container: AppContainer,
    private var mediaFileId: String,
    title: String,
    subtitle: String?,
) : AndroidViewModel(app) {

    private val client = signedIn.client
    private val appScope: CoroutineScope = container.appScope
    private val prefs = PlayerPrefs.of(app)
    val options = PlayerOptions.read(prefs)

    /** Every subtitle track inside the file, as the player reads it. */
    private val textTap = TextTap()

    private val exo = ExoSettings.read(prefs)
    private val sync = Sync()
    private val decoders = DecoderOrder(softwareFirst = exo.decoder == ExoSettings.Decoder.Software)

    /** Set once the other kind of decoder has been tried for this file. */
    private var decoderSwitched = false

    /** Bytes the player has read, for [bytesPerSecond]. Before [player], whose sources count into it. */
    private val received = AtomicLong()
    private val meter = object : TransferListener {
        override fun onTransferInitializing(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
        override fun onTransferStart(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
        override fun onTransferEnd(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
        override fun onBytesTransferred(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean, bytesTransferred: Int) {
            received.addAndGet(bytesTransferred.toLong())
        }
    }

    private val screen = Screen.of(app)
    private val preferred = Kernel.preferred(prefs)

    /** The film inside the disc image being played, and where the image is. */
    @Volatile private var disc: Disc? = null
    @Volatile private var image: Uri = Uri.EMPTY

    var kernel by mutableStateOf(preferred ?: Kernel.Exo)
        private set

    /** Picked by the viewer, or stepped in for the other, for this file. */
    private var forced: Kernel? = null
    private var steppedIn = false

    /** The engine in use; [use] replaces it. */
    var player: Player by mutableStateOf(build(kernel))
        private set

    /** Lets the picture-in-picture window, headsets and the system show play and pause. */
    private val mediaSession = MediaSession.Builder(app, player)
        // Two sessions may not share an id, and a player closed a moment ago can still have its own.
        .setId(UUID.randomUUID().toString())
        .build()

    var title by mutableStateOf(title)
        private set
    var subtitle by mutableStateOf(subtitle)
        private set

    var quality by mutableStateOf<Quality>(Quality.Original)
        private set
    var tiers by mutableStateOf<List<Tier>>(emptyList())
        private set
    var playing by mutableStateOf(false)
        private set
    var switching by mutableStateOf(false)
        private set
    var buffering by mutableStateOf(false)
        private set

    var audioChoices by mutableStateOf<List<AudioChoice>>(emptyList())
        private set
    var audioSelected by mutableStateOf<Int?>(null)
        private set
    var textChoices by mutableStateOf<List<TextChoice>>(emptyList())
        private set

    /** `null` while subtitles are off. */
    var textSelected by mutableStateOf<String?>(null)
        private set

    /** The [textSelected] that the server draws into the converted picture, where nothing here can change it. */
    var burned by mutableStateOf<TextChoice?>(null)
        private set
    var speed by mutableFloatStateOf(1f)
        private set

    var fitMode by mutableStateOf(PlayerPrefs.fit(prefs))
        private set

    var subtitleStyle by mutableStateOf(PlayerPrefs.subtitleStyle(prefs))
        private set

    /** Subtitle lines on screen now, with their translation in place of the text when it stands alone. */
    var cues by mutableStateOf<List<Cue>>(emptyList())
        private set

    /** The second subtitle track, `null` while off; a [TextChoice.key]. */
    var secondarySelected by mutableStateOf<String?>(null)
        private set

    /** Lines above the main ones now: the translation next to its original, then the second track. */
    var secondaryText by mutableStateOf<List<String>>(emptyList())
        private set

    /** A model translates the main subtitles while they play. */
    var translating by mutableStateOf(false)
        private set

    var danmakuSettings by mutableStateOf(DanmakuSettings.read(prefs))
        private set

    /** What the server last said about this file's comments: `ready`, `unmatched`, `disabled`… */
    var danmakuStatus by mutableStateOf<String?>(null)
        private set

    /** Start of the window that came in last: comments the screen should already show. */
    var danmakuArrived by mutableLongStateOf(-1L)
        private set

    /** Width over height of the picture, once known. */
    var aspect by mutableStateOf<Float?>(null)
        private set

    /** The episodes on both sides, once the series has been looked up. */
    var next by mutableStateOf<Episode?>(null)
        private set
    var previous by mutableStateOf<Episode?>(null)
        private set

    /** The season being watched, and which of it is playing. */
    var episodes by mutableStateOf<List<Episode>>(emptyList())
        private set
    var episodeId by mutableStateOf<String?>(null)
        private set

    /** What the server knows about the tracks of the file. */
    var streams by mutableStateOf<List<MediaStream>>(emptyList())
        private set

    var bytesPerSecond by mutableLongStateOf(0L)
        private set

    /** How much later than the picture sound and subtitles come, in seconds; kept from one episode to the next. */
    var audioDelay by mutableFloatStateOf(0f)
        private set
    var textDelay by mutableFloatStateOf(0f)
        private set

    /** Where the intro ends, while it is playing. */
    var introEnd by mutableStateOf<Long?>(null)
        private set

    /** The credits are rolling and an episode follows. */
    var inCredits by mutableStateOf(false)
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

    /** The request for a new source under way, and its number: a newer one takes its place. */
    private var source: Job? = null
    private var sourceTurn = 0
    private var nextLookup: Job? = null

    /** The current file has been given to the player, so the player's position is about it. */
    private var placed = false
    private var tracksChecked = false

    /** What the viewer picked; re-applied whenever a new source brings its own tracks. */
    private var wantedAudio: Int? = null
    private var wantedText: TextChoice? = null
    private var wantsTextOff = false
    private var tracksPending = false

    private var wantedSecondary: TextChoice? = null
    private var secondaryPending = false

    /** Keys of the subtitle tracks the player reads out of the file to their [Format.id], which [textTap] goes by. */
    private var embeddedIds = emptyMap<String, String>()

    /** Lines of the tracks the server sends, by [TextChoice.key], and the requests still filling them. */
    private val served = HashMap<String, TimedLines>()
    private val serving = HashMap<String, Job>()

    /** The server reads one track of a file at a time, and starts over when asked for another. */
    private val serverReads = Mutex()

    private val ai = AiSettings.read(prefs)

    /** The switch in the player, `null` until touched: then the settings decide. */
    private var wantsTranslation: Boolean? = null
    private var translation: SubtitleTranslation? = null
    private var translator: SubtitleTranslator? = null

    /** The track being translated: a [TextChoice.key] of one source. */
    private var translatedKey: String? = null
    private var starting: Job? = null

    /** What the player shows, before any translation. */
    private var playerCues = emptyList<Cue>()

    /** Shown in place of [playerCues] for a track the player cannot follow, see [readsServed]. */
    private var servedCues: List<Cue>? = null
    private var servedText = emptyList<String>()

    /** Skipped or passed once in this file; a viewer who goes back wants to see it. */
    private var introSkipped = false

    /** The film itself has played: opening on the credits must not run through the whole series. */
    private var pastOpening = false

    private val danmakuWindows = HashMap<Long, List<DanmakuComment>>()
    private val danmakuPending = HashSet<Long>()
    private var danmakuStopped = false

    private val listener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            playing = isPlaying
            if (!isPlaying && player.playbackState == Player.STATE_READY) report()
        }

        override fun onPlaybackStateChanged(state: Int) {
            buffering = state == Player.STATE_BUFFERING
            if (state != Player.STATE_ENDED) return
            if (next != null && options.autoNext) playNext(finished = true) else report()
        }

        override fun onTracksChanged(tracks: Tracks) = readTracks(tracks)

        override fun onCues(cueGroup: CueGroup) {
            playerCues = cueGroup.cues
            showCues()
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            if (videoSize.width > 0 && videoSize.height > 0) {
                aspect = videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height
            }
        }

        override fun onPlayerError(error: PlaybackException) = recover(error)
    }

    init {
        player.addListener(listener)
        player.play()
        changeSource { open() }
        viewModelScope.launch {
            var sinceReport = 0L
            var measured = SystemClock.elapsedRealtime()
            while (isActive) {
                delay(TICK_MS)
                val now = SystemClock.elapsedRealtime()
                if (now - measured >= METER_MS) {
                    bytesPerSecond = received.getAndSet(0) * 1000 / (now - measured)
                    measured = now
                }
                updateSkip()
                loadDanmaku(player.currentPosition)
                sinceReport += TICK_MS
                if (sinceReport >= PROGRESS_EVERY_MS) {
                    sinceReport = 0
                    if (player.isPlaying) report()
                }
            }
        }
        viewModelScope.launch {
            while (isActive) {
                delay(SUBTITLE_TICK_MS)
                // Subtitles that come later are those of a moment ago.
                val position = player.currentPosition - (textDelay * 1000).toLong()
                val translated = if (ai.bilingual) translation?.at(position).orEmpty() else emptyList()
                showServed(position)
                val now = translated + secondarySelected?.let(::linesOf)?.at(position).orEmpty()
                if (now != secondaryText) secondaryText = now
            }
        }
    }

    /**
     * Runs [block], which gets a new source for the player, in place of any request still under
     * way: an answer that comes late must not bring back what the viewer has left.
     */
    private fun changeSource(delayMs: Long = 0, block: suspend () -> Unit) {
        source?.cancel()
        val turn = ++sourceTurn
        switching = true
        source = viewModelScope.launch {
            try {
                delay(delayMs)
                block()
            } finally {
                if (turn == sourceTurn) switching = false
            }
        }
    }

    /** Loads the current file, keeping a converted tier when the new file offers it too. */
    private suspend fun open() {
        try {
            val fresh = signedIn.playbackSession(mediaFileId)
            session = fresh
            streams = fresh.streams
            episodeId = fresh.episodeId
            // Another show, or a film: the list is looked up again.
            if (episodes.none { it.id == episodeId }) episodes = emptyList()
            offer = fresh.transcode
            tiers = fresh.transcode?.tiersFor(fresh.video).orEmpty()
            val start = if (fresh.isPlayed || !options.resume) 0 else fresh.resumePositionMs
            val keep = (quality as? Quality.Converted)?.tier?.takeIf { tier -> tiers.any { it.height == tier.height } }
            if (keep != null && (offer?.confirm != true || confirmed)) {
                startConversion(keep, start)
            } else {
                closeConversion()
                quality = Quality.Original
                playOriginal(fresh, start)
            }
            nextLookup?.cancel()
            nextLookup = viewModelScope.launch { lookUpNext(fresh) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failure = describe(e)
        }
    }

    private suspend fun lookUpNext(source: PlaybackSession) {
        val episode = source.episodeId ?: return
        val series = try {
            client.item(source.mediaItemId)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return
        }
        next = series.episodeAfter(episode)
        previous = series.episodeBefore(episode)
        episodes = series.episodesAround(episode)
    }

    // region Engines

    private fun build(kernel: Kernel): Player = when (kernel) {
        Kernel.Exo -> buildExo()
        Kernel.Mpv -> MpvPlayer(
            context = getApplication(),
            settings = MpvSettings(
                hardware = exo.decoder == ExoSettings.Decoder.Hardware,
                startBufferMs = exo.startBufferMs,
                maxBufferMs = exo.maxBufferMs,
                picture = MpvPicture.read(prefs),
                audioLanguages = audioLanguages,
            ),
            sources = MpvSources(signedIn.playerHttp, ::sources),
            rewindMs = options.rewindSeconds * 1000L,
            forwardMs = options.forwardSeconds * 1000L,
            exactSeek = options.exactSeek,
        )
    }.apply {
        trackSelectionParameters = trackSelectionParameters.buildUpon()
            .setPreferredAudioLanguages(*audioLanguages.toTypedArray())
            .setPreferredTextLanguages(*listOfNotNull(PlayerPrefs.subtitleLanguage(prefs).ifEmpty { null }).toTypedArray())
            .build()
    }

    private val audioLanguages: List<String>
        get() = listOfNotNull(PlayerPrefs.audioLanguage(prefs).ifEmpty { null })

    private fun buildExo(): ExoPlayer = ExoPlayer.Builder(getApplication(), exo.renderers(getApplication(), decoders, sync))
        .setTrackSelector(exo.trackSelector(getApplication()))
        .setLoadControl(exo.loadControl())
        .setMediaSourceFactory(exoSources)
        .setAudioAttributes(
            AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
            true,
        )
        .setHandleAudioBecomingNoisy(true)
        .setSeekBackIncrementMs(options.rewindSeconds * 1000L)
        .setSeekForwardIncrementMs(options.forwardSeconds * 1000L)
        .setSeekParameters(if (options.exactSeek) SeekParameters.EXACT else SeekParameters.CLOSEST_SYNC)
        .build()
        .apply { if (BuildConfig.DEBUG) addAnalyticsListener(EventLogger()) }

    private val exoSources: MediaSource.Factory
        get() = DefaultMediaSourceFactory(sources(signedIn.playerHttp), textTap.wrap(DefaultExtractorsFactory()))

    /** What either engine reads media with: the server's addresses, and the film inside a disc image. */
    private fun sources(calls: Call.Factory): DataSource.Factory {
        val http = OkHttpDataSource.Factory(calls).setUserAgent(USER_AGENT).setTransferListener(meter)
        return DataSource.Factory { (disc?.source(image, http) ?: http).createDataSource() }
    }

    /** Goes over to [wanted] with everything the viewer has set; the caller then gives it a source. */
    private fun use(wanted: Kernel) {
        if (wanted == kernel) return
        val old = player
        val next = build(wanted)
        next.trackSelectionParameters = old.trackSelectionParameters.buildUpon().clearOverrides().build()
        next.setPlaybackSpeed(old.playbackParameters.speed)
        next.playWhenReady = old.playWhenReady
        old.removeListener(listener)
        next.addListener(listener)
        kernel = wanted
        player = next
        playing = false
        playerCues = emptyList()
        showCues()
        mediaSession.player = next
        old.release()
        applyDelays()
    }

    private fun kernelFor(source: PlaybackSession): Kernel {
        val wanted = forced ?: preferred ?: suitedKernel(disc != null, source.video, screen)
        return if (Kernel.has(wanted)) wanted else Kernel.Exo
    }

    /** Plays the original on with [wanted], from where it is. */
    fun chooseKernel(wanted: Kernel) {
        if (wanted == kernel || quality != Quality.Original || !placed || switching) return
        forced = wanted
        steppedIn = false
        reopen(player.currentPosition)
    }

    /** Lets the other engine have a go where this one cannot go on; once for a file. */
    private fun stepIn(reason: String): Boolean {
        val other = kernel.other
        if (steppedIn || quality != Quality.Original || !Kernel.has(other)) return false
        steppedIn = true
        forced = other
        notice = "$reason，已换用 ${other.label}"
        reopen(player.currentPosition)
        return true
    }

    // endregion

    /** The file brings its own subtitles, so the server need not read them out of it as well. */
    private suspend fun playOriginal(source: PlaybackSession, startMs: Long) {
        burned = null
        val address = client.absolute(source.playUrl)
        if (source.isDiscImage) {
            image = address.toUri()
            if (disc == null) {
                disc = withContext(Dispatchers.IO) {
                    Disc.open(image, OkHttpDataSource.Factory(signedIn.playerHttp).setUserAgent(USER_AGENT))
                }
            }
        }
        use(kernelFor(source))
        (player as? MpvPlayer)?.exactColors = source.video?.dvProfile != null
        placeSubtitles()
        play(disc?.clips?.first()?.toString() ?: address, mimeType = null, source.subtitles.filter { source.embeddedOrdinal(it) == null }, startMs)
    }

    private fun playConverted(source: TranscodeSession, startMs: Long) {
        // mpv reads single files only, and any device plays what the server converts to.
        use(Kernel.Exo)
        play(client.absolute(source.playlistUrl), MimeTypes.APPLICATION_M3U8, session?.subtitles.orEmpty(), startMs)
    }

    private fun play(uri: String, mimeType: String?, subtitles: List<SessionSubtitle>, startMs: Long) {
        val sidecars = subtitles.map { sub ->
            MediaItem.SubtitleConfiguration.Builder(servedAt(sub, startMs).toUri())
                .setId(SIDECAR + sub.id)
                .setMimeType(MimeTypes.TEXT_VTT)
                .setLanguage(sub.language)
                .setLabel(sub.label)
                .setSelectionFlags(if (sub.isDefault) C.SELECTION_FLAG_DEFAULT else 0)
                .build()
        }
        val item = MediaItem.Builder()
            .setUri(uri)
            .setMimeType(mimeType)
            .setSubtitleConfigurations(sidecars)
            .setTag(disc.takeIf { mimeType == null })
            .build()
        val clips = disc?.clips.orEmpty().takeIf { mimeType == null && it.size > 1 }
        // Overrides point at the old source's track groups.
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .clearOverrides()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, wantsTextOff || burned != null)
            .build()
        tracksPending = true
        tracksChecked = false
        placed = true
        // Lets go of the decoder. One kept for a source of another size may go on drawing at the
        // old size, with frames of both flickering on screen.
        player.stop()
        val exo = player as? ExoPlayer
        if (exo != null && clips != null) {
            val film = ConcatenatingMediaSource2.Builder().setMediaItem(item)
            clips.forEachIndexed { i, clip ->
                film.add(exoSources.createMediaSource(MediaItem.fromUri(clip)), disc!!.title.clips[i].durationMs)
            }
            exo.setMediaSource(film.build(), startMs)
        } else {
            player.setMediaItem(item, startMs)
        }
        // Plays or stays paused as before: a source may be replaced while the viewer is away.
        player.prepare()
    }

    // region Tracks

    private fun readTracks(tracks: Tracks) {
        if (tracks.groups.isEmpty()) return
        val audio = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
        val text = tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT && it.isSupported }
        val choices = textChoices(text)

        if (tracksPending) {
            tracksPending = false
            if (applyWanted(audio, text, choices) || pickForeign(choices)) return
        }

        checkTracks(tracks)
        val known = session?.audio.orEmpty()
        audioChoices = when (quality) {
            Quality.Original -> audio.mapIndexed { i, group ->
                val label = known.takeIf { it.size == audio.size }?.get(i)?.label
                    ?: group.format().describe("音轨 ${i + 1}")
                AudioChoice(i, label)
            }
            is Quality.Converted -> known.mapIndexed { i, stream -> AudioChoice(i, stream.label) }
        }
        audioSelected = when (quality) {
            Quality.Original -> audio.indexOfFirst { it.isSelected }.takeIf { it >= 0 }
            is Quality.Converted ->
                wantedAudio ?: known.indexOfFirst { it.isDefault }.coerceAtLeast(0).takeIf { known.isNotEmpty() }
        }
        textChoices = choices.map { it.first } + if (quality is Quality.Converted) burnable() else emptyList()
        textSelected = burned?.key ?: choices.firstOrNull { it.second.isSelected }?.first?.key
        embeddedIds = choices
            .filter { quality == Quality.Original && kernel == Kernel.Exo && it.first.key.startsWith(EMBEDDED) }
            // With sidecars merged in, the file is source 0 and its ids get that in front.
            .mapNotNull { (choice, group) -> group.getTrackFormat(0).id?.let { choice.key to it.removePrefix(MERGED_FILE) } }
            .toMap()

        if (secondaryPending) {
            secondaryPending = false
            val wanted = wantedSecondary
            showSecondary(wanted?.let { w -> textChoices.firstOrNull { it.key == w.key } ?: textChoices.firstOrNull { it.label == w.label } })
        }
        updateTranslation(choices.firstOrNull { it.second.isSelected })
        releaseServed()
    }

    /** Says why a file plays without picture or sound when this device has no decoder for it. */
    private fun checkTracks(tracks: Tracks) {
        if (tracksChecked) return
        tracksChecked = true
        val missing = listOf(C.TRACK_TYPE_VIDEO to "画面", C.TRACK_TYPE_AUDIO to "声音").mapNotNull { (type, name) ->
            val groups = tracks.groups.filter { it.type == type }
            name.takeIf { groups.isNotEmpty() && groups.none { it.isSupported(true) } }
        }
        if (missing.isEmpty()) return
        if (stepIn("ExoPlayer 解不了这个文件的" + missing.joinToString("和"))) return
        notice = "这台设备解不了这个文件的" + missing.joinToString("和") + convertHint()
    }

    private fun convertHint() = if (quality == Quality.Original && tiers.isNotEmpty()) "，可以换成转码画质" else ""

    /**
     * Choices keyed by where the track comes from. One inside the file has the same key whether
     * the player reads it or, for a conversion, the server does.
     */
    private fun textChoices(groups: List<Tracks.Group>): List<Pair<TextChoice, Tracks.Group>> {
        val sidecars = session?.subtitles.orEmpty()
        var embedded = 0
        return groups.mapNotNull { group ->
            val format = group.getTrackFormat(0)
            val ids = "${group.mediaTrackGroup.id} ${format.id}"
            val sidecar = sidecars.firstOrNull { (SIDECAR + it.id) in ids }
            val choice = if (sidecar != null) {
                TextChoice(keyOf(sidecar), sidecar.label.ifBlank { languageName(sidecar.language) ?: "外挂字幕" })
            } else if (quality is Quality.Converted) {
                // Not a track: the player assumes closed captions in every HLS stream.
                return@mapNotNull null
            } else {
                embedded += 1
                TextChoice("$EMBEDDED$embedded", group.format().describe("字幕 $embedded"))
            }
            choice to group
        }
    }

    /** Tracks made of pictures: no text to show beside another, and in a conversion only part of its picture. */
    fun pictureChoices(): List<TextChoice> =
        session?.pictureSubtitles.orEmpty().map { (place, stream) -> TextChoice("$EMBEDDED$place", stream.label) }

    private fun burnable(): List<TextChoice> = if (offer?.burnsSubtitles == true) pictureChoices() else emptyList()

    /** The picture subtitle a conversion has to bring along: the viewer's pick, else the one on screen. */
    private fun pictureToKeep(): TextChoice? {
        if (wantsTextOff) return null
        val pictures = pictureChoices()
        val key = wantedText?.key ?: textSelected
        return pictures.firstOrNull { it.key == key } ?: pictures.firstOrNull { it.label == wantedText?.label }
    }

    /** Puts back what the viewer picked on the previous source; `true` when it changed anything. */
    private fun applyWanted(
        audio: List<Tracks.Group>,
        text: List<Tracks.Group>,
        choices: List<Pair<TextChoice, Tracks.Group>>,
    ): Boolean {
        val params = player.trackSelectionParameters.buildUpon()
        var changed = false
        val ordinal = wantedAudio
        val picked = ordinal?.let(audio::getOrNull)
        if (quality == Quality.Original && picked != null && picked.isSupported(true) && !picked.isSelected) {
            params.setOverrideForType(TrackSelectionOverride(picked.mediaTrackGroup, 0))
            changed = true
        }
        val wanted = wantedText
        if (!wantsTextOff && burned == null && wanted != null && text.isNotEmpty()) {
            val match = choices.firstOrNull { it.first.key == wanted.key }
                ?: choices.firstOrNull { it.first.label == wanted.label }
            if (match != null && !match.second.isSelected) {
                params.setOverrideForType(TrackSelectionOverride(match.second.mediaTrackGroup, 0))
                changed = true
            }
        }
        if (changed) player.trackSelectionParameters = params.build()
        return changed
    }

    fun chooseAudio(ordinal: Int) {
        if (ordinal == audioSelected) return
        if (switching) {
            notice = SWITCHING
            return
        }
        when (val current = quality) {
            Quality.Original -> {
                val group = player.currentTracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }.getOrNull(ordinal) ?: return
                if (!group.isSupported(true)) {
                    wantedAudio = ordinal
                    if (stepIn("ExoPlayer 解不了这条音轨")) return
                    wantedAudio = null
                    notice = "这台设备解不了这条音轨" + convertHint()
                    return
                }
                wantedAudio = ordinal
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                    .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, 0))
                    .build()
            }
            is Quality.Converted -> {
                wantedAudio = ordinal
                convert(current.tier, player.currentPosition)
            }
        }
    }

    /** [key] `null` turns subtitles off. */
    fun chooseText(key: String?) {
        val converted = quality as? Quality.Converted
        val picture = if (converted != null) burnable().firstOrNull { it.key == key } else null
        if (converted != null && (picture != null || burned != null)) {
            if (key == burned?.key) return
            if (switching) {
                notice = SWITCHING
                return
            }
            // The subtitle is part of the picture: the server has to make another one.
            wantsTextOff = key == null
            if (key != null) wantedText = picture ?: textChoices.firstOrNull { it.key == key } ?: return
            convert(converted.tier, player.currentPosition)
            return
        }
        val builder = player.trackSelectionParameters.buildUpon()
        if (key == null) {
            wantsTextOff = true
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
        } else {
            val groups = player.currentTracks.groups.filter { it.type == C.TRACK_TYPE_TEXT && it.isSupported }
            val (choice, group) = textChoices(groups).firstOrNull { it.first.key == key } ?: return
            wantsTextOff = false
            wantedText = choice
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, 0))
        }
        player.trackSelectionParameters = builder.build()
    }

    fun chooseSpeed(value: Float) {
        speed = value
        player.setPlaybackSpeed(value)
    }

    fun chooseFit(mode: FitMode) {
        fitMode = mode
        PlayerPrefs.setFit(prefs, mode)
    }

    fun styleSubtitles(style: SubtitleStyle) {
        subtitleStyle = PlayerPrefs.setSubtitleStyle(prefs, style)
        placeSubtitles()
    }

    fun delayAudio(seconds: Float) {
        audioDelay = seconds
        applyDelays()
    }

    fun delayText(seconds: Float) {
        textDelay = seconds
        applyDelays()
    }

    private fun applyDelays() {
        sync.audioUs = (audioDelay * 1_000_000).toLong()
        sync.textUs = (textDelay * 1_000_000).toLong()
        (player as? MpvPlayer)?.delay(audioDelay, textDelay)
    }

    private var hiddenBelow = 0f
    private var raised = 0f

    /**
     * mpv draws its subtitles on the picture, whose lowest [hidden] part is off the screen, and
     * whose dialogue moves [raised] up while the controls are there.
     */
    fun placePictureSubtitles(hidden: Float, raised: Float) {
        if (hidden == hiddenBelow && raised == this.raised) return
        hiddenBelow = hidden
        this.raised = raised
        placeSubtitles()
    }

    private fun placeSubtitles() {
        (player as? MpvPlayer)?.placeSubtitles(subtitleStyle.scale, maxOf(subtitleStyle.lift, raised) + hiddenBelow)
    }

    /** [key] `null` turns the second track off. */
    fun chooseSecondary(key: String?) {
        wantedSecondary = key?.let { textChoices.firstOrNull { choice -> choice.key == it } ?: return }
        showSecondary(wantedSecondary)
    }

    private fun showSecondary(choice: TextChoice?) {
        secondarySelected = choice?.key
        secondaryText = emptyList()
        releaseServed()
    }

    /**
     * The lines of a track to work with next to the player: read by [textTap] a little ahead of
     * playback when the player has the file, otherwise fetched from the server.
     */
    private fun linesOf(key: String): TimedLines? = embeddedIds[key]?.let(textTap::lines) ?: servedLines(key)

    private fun keyOf(sidecar: SessionSubtitle): String =
        session?.embeddedOrdinal(sidecar)?.let { "$EMBEDDED$it" } ?: "$SIDECAR_KEY${sidecar.id}"

    private fun servedLines(key: String): TimedLines? {
        served[key]?.let { return it }
        val sidecar = session?.subtitles?.firstOrNull { keyOf(it) == key } ?: return null
        val lines = TimedLines()
        served[key] = lines
        serving[key] = viewModelScope.launch {
            if (key.startsWith(EMBEDDED)) serverReads.withLock { serve(sidecar, lines) } else serve(sidecar, lines)
        }
        return lines
    }

    private suspend fun serve(sidecar: SessionSubtitle, lines: TimedLines) {
        var failures = 0
        while (true) {
            try {
                if (!fetchWebVtt(servedAt(sidecar, player.currentPosition), lines)) return
                failures = 0
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (BuildConfig.DEBUG) Log.d(TAG, "subtitle", e)
                if (++failures == SERVED_ATTEMPTS) {
                    notice = "${sidecar.label.ifBlank { "字幕" }} 加载失败"
                    return
                }
            }
            delay(SERVED_POLL_MS shl failures)
        }
    }

    /** A track the server reads out of the file is read from [positionMs] on first. */
    private fun servedAt(sidecar: SessionSubtitle, positionMs: Long): String =
        client.absolute(sidecar.url).toUri().buildUpon().appendQueryParameter("at", (positionMs / 1000).toString()).build().toString()

    /** Stops asking for tracks no longer shown, so that the server gets to the next one. */
    private fun releaseServed() {
        val used = setOf(textSelected, secondarySelected, translatedKey)
        val unused = serving.filter { (key, job) -> key !in used && job.isActive }
        unused.forEach { (key, job) ->
            job.cancel()
            serving -= key
            served -= key
        }
    }

    private fun resetServed() {
        serving.values.forEach { it.cancel() }
        serving.clear()
        served.clear()
    }

    /**
     * The player loads a subtitle file once, while the server may still be reading the track out
     * of the video and send only its first lines; such a track is drawn from [served] instead. So
     * are subtitle files next to a film mpv plays, which it does not read.
     */
    private fun readsServed(key: String): Boolean =
        if (kernel == Kernel.Mpv) key.startsWith(SIDECAR_KEY) else quality is Quality.Converted && key.startsWith(EMBEDDED)

    private fun showServed(positionMs: Long) {
        val lines = textSelected?.takeIf(::readsServed)?.let(::servedLines)
        if (lines == null) {
            if (servedCues == null) return
            servedCues = null
            servedText = emptyList()
        } else {
            val now = lines.at(positionMs)
            if (servedCues != null && now == servedText) return
            servedText = now
            servedCues = now.map { Cue.Builder().setText(it).build() }
        }
        showCues()
    }

    /** Adds what the server has of a WebVTT file to [lines]; `true` while more is to come. */
    private suspend fun fetchWebVtt(url: String, lines: TimedLines): Boolean = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
        signedIn.playerHttp.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code} ${response.body.string().take(300)}")
            parseWebVtt(response.body.bytes(), lines)
            response.header("X-Subtitle-Pending") != null
        }
    }

    // endregion

    // region Translation

    fun translate(on: Boolean) {
        if (on && !ai.ready) {
            notice = "先在「我的 → AI 字幕翻译」里填好接口和模型"
            return
        }
        wantsTranslation = on
        val groups = player.currentTracks.groups.filter { it.type == C.TRACK_TYPE_TEXT && it.isSupported }
        val shown = textChoices(groups).firstOrNull { it.second.isSelected }
        if (on && (burned != null || shown?.second?.isImage() == true)) notice = "图形字幕没有文字，翻译不了"
        updateTranslation(shown)
    }

    /**
     * With automatic translation, a film without subtitles in the viewer's language opens with
     * another track to translate; `true` when one was turned on.
     */
    private fun pickForeign(choices: List<Pair<TextChoice, Tracks.Group>>): Boolean {
        val undecided = !wantsTextOff && burned == null && wantedText == null && choices.none { it.second.isSelected }
        if (!undecided || !ai.auto || !ai.ready || PlayerPrefs.subtitleLanguage(prefs).isEmpty()) return false
        if (choices.any { ai.speaks(it.second.language()) }) return false
        val readable = choices.map { it.second }.filter { !it.isImage() && it.language() != null }
        val pick = readable.firstOrNull { it.language()?.startsWith("en") == true } ?: readable.firstOrNull() ?: return false
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setOverrideForType(TrackSelectionOverride(pick.mediaTrackGroup, 0))
            .build()
        return true
    }

    /** Starts, stops or moves the translation to the track [shown] now. */
    private fun updateTranslation(shown: Pair<TextChoice, Tracks.Group>?) {
        val group = shown?.second
        val language = group?.language()
        val wanted = wantsTranslation ?: (ai.auto && language != null && !ai.speaks(language))
        val key = shown?.first?.key?.takeIf { wanted && ai.ready && group?.isImage() == false }
        if (key == translatedKey) return
        stopTranslation()
        if (key == null) return
        translatedKey = key
        translating = true
        (player as? MpvPlayer)?.styledSubtitles = false
        starting = viewModelScope.launch {
            try {
                val service = translator ?: withContext(Dispatchers.IO) {
                    SubtitleTranslator(OkHttp.create(), ai.baseUrl, ApiKey.read(prefs), ai.model)
                }.also { translator = it }
                translation = SubtitleTranslation(
                    translator = service,
                    settings = ai,
                    title = listOfNotNull(title, subtitle).joinToString(" "),
                    // Looked up each time: it moves when a conversion replaces the original.
                    source = { linesOf(key) },
                    position = { player.currentPosition },
                    cache = container.translations,
                    onArrived = ::showCues,
                    onTrouble = { notice = it },
                ).also { it.start(viewModelScope) }
                showCues()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (BuildConfig.DEBUG) Log.d(TAG, "translation", e)
                notice = "字幕翻译启动失败"
                stopTranslation()
            }
        }
    }

    private fun stopTranslation() {
        starting?.cancel()
        translation?.stop()
        translation = null
        translatedKey = null
        translating = false
        (player as? MpvPlayer)?.styledSubtitles = true
        showCues()
    }

    /** Alone, a translation takes the place of its line once it is there; until then the original shows. */
    private fun showCues() {
        val current = translation?.takeUnless { ai.bilingual }
        val shown = servedCues ?: playerCues
        cues = if (current == null) {
            shown
        } else {
            shown.map { cue ->
                val text = cue.text?.toString()?.trim()?.let(current::of)
                if (text == null) cue else cue.buildUpon().setText(text).build()
            }
        }
    }

    /** On a disc, languages stand in the playlist, by the number that ends the id of a track. */
    private fun Tracks.Group.format(): Format {
        val format = getTrackFormat(0)
        if (format.language != null) return format
        val language = format.id?.substringAfterLast('/')?.toIntOrNull()?.let { disc?.title?.languages?.get(it) } ?: return format
        return format.buildUpon().setLanguage(language).build()
    }

    private fun Tracks.Group.language(): String? = format().language?.takeIf { it != C.LANGUAGE_UNDETERMINED }

    /** Pictures of text, as on discs; once parsed into cues the original type is kept in `codecs`. */
    private fun Tracks.Group.isImage(): Boolean = getTrackFormat(0).let { it.codecs in IMAGE_TEXT || it.sampleMimeType in IMAGE_TEXT }

    // endregion

    // region Danmaku

    fun setDanmaku(settings: DanmakuSettings) {
        val turnedOn = settings.visible && !danmakuSettings.visible
        danmakuSettings = settings.normalized()
        danmakuSettings.save(prefs)
        if (turnedOn) loadDanmaku(player.currentPosition)
    }

    /** Comments with times in `[fromMs, toMs]`, from the windows loaded so far. */
    fun danmakuBetween(fromMs: Long, toMs: Long): Sequence<DanmakuComment> = sequence {
        var start = fromMs.coerceAtLeast(0) / DanmakuWindow.LENGTH_MS * DanmakuWindow.LENGTH_MS
        while (start <= toMs) {
            val list = danmakuWindows[start]
            if (list != null) {
                var i = list.firstAfter(fromMs)
                while (i < list.size && list[i].timeMs <= toMs) yield(list[i++])
            }
            start += DanmakuWindow.LENGTH_MS
        }
    }

    /** Loads the window playing now, and the next one as this one nears its end. */
    private fun loadDanmaku(positionMs: Long) {
        if (!danmakuSettings.visible || danmakuStopped || session == null) return
        val start = positionMs / DanmakuWindow.LENGTH_MS * DanmakuWindow.LENGTH_MS
        loadDanmakuWindow(start)
        if (positionMs - start > DanmakuWindow.LENGTH_MS - DANMAKU_PREFETCH_MS) loadDanmakuWindow(start + DanmakuWindow.LENGTH_MS)
    }

    private fun loadDanmakuWindow(start: Long) {
        if (start in danmakuWindows || start in danmakuPending) return
        val duration = player.duration
        if (duration != C.TIME_UNSET && duration > 0 && start >= duration) return
        danmakuPending += start
        val file = mediaFileId
        viewModelScope.launch {
            val window = try {
                client.danmaku(file, start)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (file != mediaFileId) return@launch
            window?.let { danmakuStatus = it.status }
            when {
                window?.ready == true -> {
                    danmakuWindows[window.startMs] = window.comments
                    danmakuPending -= start
                    danmakuArrived = window.startMs
                }
                window?.final == true -> danmakuStopped = true
                else -> {
                    // Busy, or the server could not be reached: ask again later.
                    delay(DANMAKU_RETRY_MS)
                    if (file == mediaFileId) danmakuPending -= start
                }
            }
        }
    }

    private fun resetDanmaku() {
        danmakuWindows.clear()
        danmakuPending.clear()
        danmakuStopped = false
        danmakuStatus = null
        danmakuArrived = -1L
    }

    // endregion

    // region Skip and next

    private fun updateSkip() {
        val skip = session?.skip
        val position = player.currentPosition
        val duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0 }
        introEnd = skip?.introEnd(position)
        inCredits = next != null && skip?.inCredits(position, duration) == true
        if (!player.isPlaying) return
        if (introEnd != null && options.skipIntro && !introSkipped) {
            introSkipped = true
            skipIntro()
        }
        if (!inCredits) {
            pastOpening = true
        } else if (options.skipCredits && pastOpening) {
            playNext(finished = true)
        }
    }

    fun skipIntro() {
        introEnd?.let { player.seekTo(it) }
    }

    /**
     * Moves on to the following episode in the same player. [finished] marks the one left as
     * watched, as when it ended or its credits were skipped.
     */
    fun playNext(finished: Boolean = false) {
        next?.let { playEpisode(it, finished) }
    }

    fun playEpisode(episode: Episode, finished: Boolean = false) {
        val file = episode.primaryFileId?.takeIf { it != mediaFileId } ?: return
        moveTo(file, title, episodeLabel(episode.seasonNumber, episode.episodeNumber, episode.title), played = finished)
    }

    /**
     * Plays [file], for instance picked while this player is in its picture-in-picture window;
     * [tracks] from the detail page replace what was picked before.
     */
    fun play(file: String, title: String, subtitle: String?, tracks: TrackPick? = null) {
        if (file != mediaFileId) {
            tracks?.let(::want)
            moveTo(file, title, subtitle, played = false)
            return
        }
        if (tracks == null) return
        if (player.currentTracks.isEmpty) {
            want(tracks)
            return
        }
        tracks.audio?.let(::chooseAudio)
        when (val text = tracks.text) {
            TrackPick.Text.Off -> chooseText(null)
            is TrackPick.Text.Embedded -> chooseText("$EMBEDDED${text.ordinal}")
            TrackPick.Text.Auto -> Unit
        }
    }

    /** Sets what [applyWanted] puts in place once the next source's tracks are known. */
    private fun want(tracks: TrackPick) {
        tracks.audio?.let { wantedAudio = it }
        when (val text = tracks.text) {
            TrackPick.Text.Auto -> Unit
            TrackPick.Text.Off -> {
                wantsTextOff = true
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                    .build()
            }
            is TrackPick.Text.Embedded -> {
                wantsTextOff = false
                wantedText = TextChoice("$EMBEDDED${text.ordinal}", text.label)
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                    .build()
            }
        }
    }

    private fun moveTo(file: String, title: String, subtitle: String?, played: Boolean) {
        report(stopped = true, played = if (played) true else null)
        nextLookup?.cancel()
        player.stop()
        placed = false
        session = null
        disc = null
        forced = null
        steppedIn = false
        mediaFileId = file
        this.title = title
        this.subtitle = subtitle
        decoderSwitched = false
        decoders.softwareFirst = exo.decoder == ExoSettings.Decoder.Software
        next = null
        previous = null
        introEnd = null
        inCredits = false
        failure = null
        introSkipped = false
        pastOpening = false
        recentRetries.clear()
        stopTranslation()
        resetDanmaku()
        textTap.clear()
        resetServed()
        secondaryText = emptyList()
        secondaryPending = wantedSecondary != null
        player.play()
        changeSource { open() }
    }

    // endregion

    // region Quality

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
        player.play()
        reopen(player.currentPosition.takeIf { placed } ?: -1)
    }

    private fun backToOriginal(positionMs: Long) = changeSource {
        try {
            val fresh = client.playbackSession(mediaFileId)
            session = fresh
            quality = Quality.Original
            playOriginal(fresh, positionMs)
            closeConversion()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            notice = describe(e)
            carryOn()
        }
    }

    private fun convert(tier: Tier, positionMs: Long) = changeSource {
        try {
            startConversion(tier, positionMs)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if ((e as? MeridianException)?.code == "TRANSCODE_CONFIRM") {
                confirmed = false
                confirming = tier
            } else {
                notice = describe(e)
            }
            carryOn()
        }
    }

    /** The old source stays when a new one is refused, unless it broke down in the meantime. */
    private fun carryOn() {
        val error = player.playerError ?: return
        switching = false
        recover(error)
    }

    private suspend fun startConversion(tier: Tier, positionMs: Long) {
        // What was playing goes on, also when a language in the settings picked it.
        if (wantedAudio == null && quality == Quality.Original) wantedAudio = audioSelected
        val audio = wantedAudio?.let { session?.audio?.getOrNull(it)?.streamIndex }
        val picture = pictureToKeep()
        val burn = picture?.takeIf { it in burnable() }
        val text = burn?.let { session?.pictureSubtitles?.get(it.key.removePrefix(EMBEDDED).toInt())?.streamIndex }
        val file = mediaFileId
        val agreed = confirmed
        // Asked for apart from this job: once the server has started, it has to be told to stop.
        val asked = appScope.async { runCatching { client.transcode(file, positionMs, tier.height, tier.defaultKbps, agreed, audio, text) } }
        val started = try {
            asked.await()
        } catch (e: CancellationException) {
            appScope.launch { asked.await().onSuccess { client.closeTranscode(it.sessionId) } }
            throw e
        }.getOrThrow()
        if (BuildConfig.DEBUG) {
            Log.d(TAG, "transcode ${started.mode} ${started.width}x${started.height} ${started.videoKbps} kbps audio=$audio subtitle=$text")
        }
        val previous = conversion
        conversion = started
        quality = Quality.Converted(tier)
        burned = burn
        if (picture != null && burn == null) notice = "服务器版本较旧，转码时显示不了图形字幕"
        playConverted(started, positionMs)
        previous?.let { old -> appScope.launch { client.closeTranscode(old.sessionId) } }
    }

    private fun closeConversion() {
        val old = conversion ?: return
        conversion = null
        appScope.launch { client.closeTranscode(old.sessionId) }
    }

    // endregion

    /**
     * A drive link expires or a CDN refuses a reconnect; a conversion ends when the server
     * restarts. Get a new source and carry on, a few times a minute at most.
     */
    private fun recover(error: PlaybackException) {
        // Another source is on its way and takes the place of this one.
        if (switching) return
        if (kernel == Kernel.Exo && !decoderSwitched && error.errorCode in DECODER_ERRORS) {
            // A decoder that fails partway is past the start-up fallback. Try the other kind once;
            // starting again rebuilds the decoders, and the address is still good.
            decoderSwitched = true
            decoders.softwareFirst = !decoders.softwareFirst
            notice = if (decoders.softwareFirst) "硬解失败，已改用软解" else "软解失败，已改用硬解"
            player.prepare()
            return
        }
        // Reading again helps against a lost connection, not against a file this engine cannot play.
        if (error.errorCode !in IO_ERRORS && stepIn("${kernel.label} 放不了")) return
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
    private fun reopen(positionMs: Long, delayMs: Long = 0) = changeSource(delayMs) {
        if (positionMs < 0) {
            open()
            return@changeSource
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

    private fun report(stopped: Boolean = false, played: Boolean? = null) {
        val current = session?.takeIf { placed } ?: return
        val file = mediaFileId
        val position = player.currentPosition
        val duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: current.durationMs ?: 0
        val scope = if (stopped) appScope else viewModelScope
        scope.launch {
            try {
                client.reportProgress(file, position, duration, stopped, played)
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
        translator?.close()
        player.removeListener(listener)
        mediaSession.release()
        player.release()
    }

    private fun describe(e: Exception): String = when (e) {
        is DiscException -> e.message.orEmpty()
        is MeridianException -> e.message
        else -> "连不上服务器：${e.message ?: e::class.simpleName}"
    }

    /** The language and what the file calls the track, which is often only a region. */
    private fun Format.describe(fallback: String): String {
        val name = label?.takeIf { it.isNotBlank() }
        val spoken = languageName(language)
        return if (name == null || spoken == null || spoken in name) name ?: spoken ?: fallback else "$spoken · $name"
    }

    companion object {
        private const val TAG = "MeridianPlayer"
        val USER_AGENT = "Meridian-Android/${BuildConfig.VERSION_NAME}"
        val SPEEDS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
        private const val SIDECAR = "sidecar:"
        private const val SIDECAR_KEY = "s:"
        private const val EMBEDDED = "e:"
        private const val MERGED_FILE = "0:"
        private val IMAGE_TEXT = setOf(MimeTypes.APPLICATION_PGS, MimeTypes.APPLICATION_VOBSUB, MimeTypes.APPLICATION_DVBSUBS)
        private const val SUBTITLE_TICK_MS = 100L
        private const val SERVED_POLL_MS = 1_500L
        private const val SERVED_ATTEMPTS = 5
        private const val DANMAKU_PREFETCH_MS = 20_000L
        private const val DANMAKU_RETRY_MS = 30_000L
        private const val TICK_MS = 500L
        private const val METER_MS = 1_000L
        private const val SWITCHING = "正在切换片源，稍后再选"
        private val IO_ERRORS = 2000..2999
        private val DECODER_ERRORS = setOf(
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
        )
        private const val PROGRESS_EVERY_MS = 10_000L
        private const val RETRY_WINDOW_MS = 60_000L
        private const val RETRY_DELAY_MS = 1_000L
        private const val MAX_RETRIES = 3
    }
}
