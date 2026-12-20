package app.meridian.client.ui.player

import android.app.Application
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
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.util.EventLogger
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.session.MediaSession
import app.meridian.client.BuildConfig
import app.meridian.client.SignedInScope
import app.meridian.client.api.DanmakuComment
import app.meridian.client.api.DanmakuWindow
import app.meridian.client.api.Episode
import app.meridian.client.api.MeridianException
import app.meridian.client.api.PlaybackSession
import app.meridian.client.api.Tier
import app.meridian.client.api.TranscodeOffer
import app.meridian.client.api.TranscodeSession
import app.meridian.client.api.languageName
import app.meridian.client.ui.home.episodeLabel
import kotlinx.coroutines.CancellationException
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
    private val appScope: CoroutineScope,
    private var mediaFileId: String,
    title: String,
    subtitle: String?,
) : AndroidViewModel(app) {

    private val client = signedIn.client

    /** Every subtitle track inside the file, as the player reads it. */
    private val textTap = TextTap()

    private val exo = ExoSettings.read(PlayerPrefs.of(app))
    private val decoders = DecoderOrder(softwareFirst = exo.decoder == ExoSettings.Decoder.Software)

    /** Set once the other kind of decoder has been tried for this file. */
    private var decoderSwitched = false

    val player: ExoPlayer = ExoPlayer.Builder(app, exo.renderers(app, decoders))
        .setTrackSelector(exo.trackSelector(app))
        .setLoadControl(exo.loadControl())
        .setMediaSourceFactory(
            DefaultMediaSourceFactory(
                OkHttpDataSource.Factory(signedIn.playerHttp).setUserAgent(USER_AGENT),
                textTap.wrap(DefaultExtractorsFactory()),
            ),
        )
        .setAudioAttributes(
            AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
            true,
        )
        .setHandleAudioBecomingNoisy(true)
        .setSeekBackIncrementMs(PlayerPrefs.seekStepSeconds(PlayerPrefs.of(app)) * 1000L)
        .setSeekForwardIncrementMs(PlayerPrefs.seekStepSeconds(PlayerPrefs.of(app)) * 1000L)
        .build()
        .apply {
            trackSelectionParameters = trackSelectionParameters.buildUpon()
                .setPreferredTextLanguages(*listOfNotNull(PlayerPrefs.subtitleLanguage(PlayerPrefs.of(app)).ifEmpty { null }).toTypedArray())
                .build()
        }

    /** Lets the picture-in-picture window, headsets and the system show play and pause. */
    private val mediaSession = MediaSession.Builder(app, player).build()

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

    var audioChoices by mutableStateOf<List<AudioChoice>>(emptyList())
        private set
    var audioSelected by mutableStateOf<Int?>(null)
        private set
    var textChoices by mutableStateOf<List<TextChoice>>(emptyList())
        private set

    /** `null` while subtitles are off. */
    var textSelected by mutableStateOf<String?>(null)
        private set
    var speed by mutableFloatStateOf(1f)
        private set

    private val prefs = PlayerPrefs.of(app)

    var fitMode by mutableStateOf(PlayerPrefs.fit(prefs))
        private set

    var subtitleStyle by mutableStateOf(PlayerPrefs.subtitleStyle(prefs))
        private set

    /** Subtitle lines on screen now, as the player gives them. */
    var cues by mutableStateOf<List<Cue>>(emptyList())
        private set

    /** The second subtitle track, `null` while off; a [TextChoice.key]. */
    var secondarySelected by mutableStateOf<String?>(null)
        private set

    /** Lines of the second track on screen now. */
    var secondaryText by mutableStateOf<List<String>>(emptyList())
        private set

    var danmakuSettings by mutableStateOf(readDanmakuSettings())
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

    /** The episode that follows, once the series has been looked up. */
    var next by mutableStateOf<Episode?>(null)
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
    private var reopening: Job? = null
    private var loading: Job? = null

    /** What the viewer picked; re-applied whenever a new source brings its own tracks. */
    private var wantedAudio: Int? = null
    private var wantedText: TextChoice? = null
    private var wantsTextOff = false
    private var tracksPending = false

    private var wantedSecondary: TextChoice? = null
    private var secondaryPending = false
    private var secondaryLines: TimedLines? = null
    private var secondaryLoad: Job? = null

    /** Keys of the file's own subtitle tracks to their [Format.id], which [textTap] goes by. */
    private var embeddedIds = emptyMap<String, String>()

    private val danmakuWindows = HashMap<Long, List<DanmakuComment>>()
    private val danmakuPending = HashSet<Long>()
    private var danmakuStopped = false

    private val listener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            playing = isPlaying
            if (!isPlaying && player.playbackState == Player.STATE_READY) report()
        }

        override fun onPlaybackStateChanged(state: Int) {
            if (state != Player.STATE_ENDED) return
            if (next != null) playNext(finished = true) else report()
        }

        override fun onTracksChanged(tracks: Tracks) = readTracks(tracks)

        override fun onCues(cueGroup: CueGroup) {
            cues = cueGroup.cues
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
        if (BuildConfig.DEBUG) player.addAnalyticsListener(EventLogger())
        loading = viewModelScope.launch { open() }
        viewModelScope.launch {
            var sinceReport = 0L
            while (isActive) {
                delay(TICK_MS)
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
                val now = secondaryLines?.at(player.currentPosition).orEmpty()
                if (now != secondaryText) secondaryText = now
            }
        }
    }

    /** Loads the current file, keeping a converted tier when the new file offers it too. */
    private suspend fun open() {
        try {
            val fresh = client.playbackSession(mediaFileId)
            session = fresh
            offer = fresh.transcode
            tiers = fresh.transcode?.tiersFor(fresh.video).orEmpty()
            val start = if (fresh.isPlayed) 0 else fresh.resumePositionMs
            val keep = (quality as? Quality.Converted)?.tier?.takeIf { tier -> tiers.any { it.height == tier.height } }
            if (keep != null && (offer?.confirm != true || confirmed)) {
                startConversion(keep, start)
            } else {
                closeConversion()
                quality = Quality.Original
                playOriginal(fresh, start)
            }
            lookUpNext(fresh)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failure = describe(e)
        }
    }

    private suspend fun lookUpNext(source: PlaybackSession) {
        val episode = source.episodeId ?: return
        next = try {
            client.item(source.mediaItemId).episodeAfter(episode)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private fun playOriginal(source: PlaybackSession, startMs: Long) =
        play(client.absolute(source.playUrl), mimeType = null, startMs)

    private fun playConverted(source: TranscodeSession, startMs: Long) =
        play(client.absolute(source.playlistUrl), MimeTypes.APPLICATION_M3U8, startMs)

    private fun play(uri: String, mimeType: String?, startMs: Long) {
        val sidecars = session?.subtitles.orEmpty().map { sub ->
            MediaItem.SubtitleConfiguration.Builder(client.absolute(sub.url).toUri())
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
            .build()
        // Overrides point at the old source's track groups.
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().clearOverrides().build()
        tracksPending = true
        player.setMediaItem(item, startMs)
        player.prepare()
        player.play()
    }

    // region Tracks

    private fun readTracks(tracks: Tracks) {
        if (tracks.groups.isEmpty()) return
        val audio = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
        val text = tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT && it.isSupported }
        val choices = textChoices(text)

        if (tracksPending) {
            tracksPending = false
            if (applyWanted(audio, text, choices)) return
        }

        val known = session?.audio.orEmpty()
        audioChoices = when (quality) {
            Quality.Original -> audio.mapIndexed { i, group ->
                val label = known.takeIf { it.size == audio.size }?.get(i)?.label
                    ?: group.getTrackFormat(0).describe("音轨 ${i + 1}")
                AudioChoice(i, label)
            }
            is Quality.Converted -> known.mapIndexed { i, stream -> AudioChoice(i, stream.label) }
        }
        audioSelected = when (quality) {
            Quality.Original -> audio.indexOfFirst { it.isSelected }.takeIf { it >= 0 }
            is Quality.Converted ->
                wantedAudio ?: known.indexOfFirst { it.isDefault }.coerceAtLeast(0).takeIf { known.isNotEmpty() }
        }
        textChoices = choices.map { it.first }
        textSelected = choices.firstOrNull { it.second.isSelected }?.first?.key
        embeddedIds = choices
            .filter { it.first.key.startsWith(EMBEDDED) }
            .mapNotNull { (choice, group) -> group.getTrackFormat(0).id?.let { choice.key to it } }
            .toMap()

        if (secondaryPending) {
            secondaryPending = false
            val wanted = wantedSecondary
            val match = wanted?.let { w -> textChoices.firstOrNull { it.key == w.key } ?: textChoices.firstOrNull { it.label == w.label } }
            if (match != null) attachSecondary(match) else dropSecondary()
        }
    }

    private fun textChoices(groups: List<Tracks.Group>): List<Pair<TextChoice, Tracks.Group>> {
        val sidecars = session?.subtitles.orEmpty()
        var embedded = 0
        return groups.map { group ->
            val format = group.getTrackFormat(0)
            val ids = "${group.mediaTrackGroup.id} ${format.id}"
            val sidecar = sidecars.firstOrNull { (SIDECAR + it.id) in ids }
            val choice = if (sidecar != null) {
                TextChoice("s:${sidecar.id}", sidecar.label.ifBlank { languageName(sidecar.language) ?: "外挂字幕" })
            } else {
                embedded += 1
                TextChoice("$EMBEDDED$embedded", format.describe("字幕 $embedded"))
            }
            choice to group
        }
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
        if (quality == Quality.Original && ordinal != null && ordinal < audio.size && !audio[ordinal].isSelected) {
            params.setOverrideForType(TrackSelectionOverride(audio[ordinal].mediaTrackGroup, 0))
            changed = true
        }
        val wanted = wantedText
        if (!wantsTextOff && wanted != null && text.isNotEmpty()) {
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
        if (ordinal == audioSelected || switching) return
        wantedAudio = ordinal
        when (val current = quality) {
            Quality.Original -> {
                val group = player.currentTracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }.getOrNull(ordinal) ?: return
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                    .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, 0))
                    .build()
            }
            is Quality.Converted -> convert(current.tier, player.currentPosition)
        }
    }

    /** [key] `null` turns subtitles off. */
    fun chooseText(key: String?) {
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
    }

    /** [key] `null` turns the second track off. */
    fun chooseSecondary(key: String?) {
        if (key == null) {
            wantedSecondary = null
            dropSecondary()
            return
        }
        val choice = textChoices.firstOrNull { it.key == key } ?: return
        wantedSecondary = choice
        attachSecondary(choice)
    }

    /**
     * A track inside the file is read by [textTap] as playback goes, a little ahead; a sidecar,
     * the AI track included, is fetched whole.
     */
    private fun attachSecondary(choice: TextChoice) {
        secondaryLoad?.cancel()
        secondarySelected = choice.key
        secondaryLines = null
        secondaryText = emptyList()
        if (choice.key.startsWith(EMBEDDED)) {
            secondaryLines = embeddedIds[choice.key]?.let(textTap::lines)
            return
        }
        val sidecar = session?.subtitles?.firstOrNull { "$SIDECAR_KEY${it.id}" == choice.key } ?: return
        secondaryLoad = viewModelScope.launch {
            try {
                secondaryLines = fetchWebVtt(client.absolute(sidecar.url))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (BuildConfig.DEBUG) Log.d(TAG, "second track", e)
                notice = "${choice.label} 加载失败"
                dropSecondary()
            }
        }
    }

    private fun dropSecondary() {
        secondaryLoad?.cancel()
        secondarySelected = null
        secondaryLines = null
        secondaryText = emptyList()
    }

    private suspend fun fetchWebVtt(url: String): TimedLines = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
        signedIn.playerHttp.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            parseWebVtt(response.body.bytes())
        }
    }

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

    private fun readDanmakuSettings() = DanmakuSettings.read(prefs)

    // endregion

    // region Skip and next

    private fun updateSkip() {
        val skip = session?.skip
        val position = player.currentPosition
        val duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0 }
        introEnd = skip?.introEnd(position)
        inCredits = next != null && skip?.inCredits(position, duration) == true
    }

    fun skipIntro() {
        introEnd?.let { player.seekTo(it) }
    }

    /**
     * Moves on to the following episode in the same player. [finished] marks the one left as
     * watched, as when it ended or its credits were skipped.
     */
    fun playNext(finished: Boolean = false) {
        val episode = next ?: return
        val file = episode.primaryFileId ?: return
        moveTo(file, title, episodeLabel(episode.seasonNumber, episode.episodeNumber, episode.title), played = finished)
    }

    /** Another file picked while this player is open, for instance from the picture-in-picture window. */
    /** Plays [file]; [tracks] from the detail page replace what was picked before. */
    fun play(file: String, title: String, subtitle: String?, tracks: TrackPick? = null) {
        if (file != mediaFileId) {
            tracks?.let(::want)
            moveTo(file, title, subtitle, played = false)
            return
        }
        tracks?.audio?.let(::chooseAudio)
        when (val text = tracks?.text) {
            TrackPick.Text.Off -> chooseText(null)
            is TrackPick.Text.Embedded -> chooseText("$EMBEDDED${text.ordinal}")
            TrackPick.Text.Auto, null -> Unit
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
        loading?.cancel()
        reopening?.cancel()
        mediaFileId = file
        this.title = title
        this.subtitle = subtitle
        decoderSwitched = false
        decoders.softwareFirst = exo.decoder == ExoSettings.Decoder.Software
        next = null
        introEnd = null
        inCredits = false
        failure = null
        recentRetries.clear()
        resetDanmaku()
        textTap.clear()
        secondaryLoad?.cancel()
        secondaryLines = null
        secondaryText = emptyList()
        secondaryPending = wantedSecondary != null
        loading = viewModelScope.launch {
            switching = true
            try {
                open()
            } finally {
                switching = false
            }
        }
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
        reopen(player.currentPosition.takeIf { session != null } ?: -1)
    }

    private fun backToOriginal(positionMs: Long) {
        viewModelScope.launch {
            switching = true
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
        val audio = wantedAudio?.let { session?.audio?.getOrNull(it)?.streamIndex }
        val started = client.transcode(mediaFileId, positionMs, tier.height, tier.defaultKbps, confirmed, audio)
        if (BuildConfig.DEBUG) {
            Log.d(TAG, "transcode ${started.mode} ${started.width}x${started.height} ${started.videoKbps} kbps audio=$audio")
        }
        val previous = conversion
        conversion = started
        quality = Quality.Converted(tier)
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
        if (!decoderSwitched && error.errorCode in DECODER_ERRORS) {
            // A decoder that fails partway is past the start-up fallback. Try the other kind once;
            // starting again rebuilds the decoders, and the address is still good.
            decoderSwitched = true
            decoders.softwareFirst = !decoders.softwareFirst
            notice = if (decoders.softwareFirst) "硬解失败，已改用软解" else "软解失败，已改用硬解"
            player.prepare()
            return
        }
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

    private fun report(stopped: Boolean = false, played: Boolean? = null) {
        val current = session ?: return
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
        player.removeListener(listener)
        mediaSession.release()
        player.release()
    }

    private fun describe(e: Exception): String = when (e) {
        is MeridianException -> e.message
        else -> "连不上服务器：${e.message ?: e::class.simpleName}"
    }

    private fun Format.describe(fallback: String): String =
        label?.takeIf { it.isNotBlank() } ?: languageName(language) ?: fallback

    companion object {
        private const val TAG = "MeridianPlayer"
        val USER_AGENT = "Meridian-Android/${BuildConfig.VERSION_NAME}"
        val SPEEDS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
        private const val SIDECAR = "sidecar:"
        private const val SIDECAR_KEY = "s:"
        private const val EMBEDDED = "e:"
        private const val SUBTITLE_TICK_MS = 100L
        private const val DANMAKU_PREFETCH_MS = 20_000L
        private const val DANMAKU_RETRY_MS = 30_000L
        private const val TICK_MS = 500L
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
