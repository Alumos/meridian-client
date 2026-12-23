package app.meridian.client.api

import kotlinx.serialization.Serializable

/** `POST /api/v1/playback/{media_file_id}/session`. */
@Serializable
data class PlaybackSession(
    val mediaFileId: String,
    val mediaItemId: String,
    val episodeId: String? = null,
    val title: String = "",
    /** Signed, relative `/play/{token}/{name}`; needs no other credential. */
    val playUrl: String,
    val expiresInSecs: Long = 0,
    val deliveryMode: String = "",
    val durationMs: Long? = null,
    val streams: List<MediaStream> = emptyList(),
    /** Sidecar subtitles, served as WebVTT under the signed address. */
    val subtitles: List<SessionSubtitle> = emptyList(),
    val skip: SkipMarkers? = null,
    val resumePositionMs: Long = 0,
    val isPlayed: Boolean = false,
    /** `null` when the server cannot convert this file. */
    val transcode: TranscodeOffer? = null,
) {
    /** A whole disc in one file, in which the film has to be found first. */
    val isDiscImage: Boolean get() = playUrl.substringBefore('?').endsWith(".iso", ignoreCase = true)

    val video: MediaStream? get() = streams.firstOrNull { it.streamType == "video" }

    /**
     * The place, from 1, among the file's subtitle tracks of the one the server reads [subtitle]
     * out of; `null` for a subtitle that is not part of the file.
     */
    fun embeddedOrdinal(subtitle: SessionSubtitle): Int? =
        subtitleTracks.indexOfFirst { it.id == subtitle.id }.takeIf { it >= 0 }?.plus(1)

    /** The file's subtitle tracks that are pictures (PGS, VobSub), by the same place as [embeddedOrdinal]. */
    val pictureSubtitles: Map<Int, MediaStream>
        get() = subtitleTracks.withIndex().filter { it.value.codecName in PICTURE_SUBTITLES }.associate { it.index + 1 to it.value }

    private val subtitleTracks: List<MediaStream>
        get() = streams.filter { it.streamType == "subtitle" }.sortedBy { it.streamIndex }

    /** Audio tracks in file order; a conversion picks one by [MediaStream.streamIndex]. */
    val audio: List<MediaStream> get() = streams.filter { it.streamType == "audio" }.sortedBy { it.streamIndex }
}

private val PICTURE_SUBTITLES = setOf("hdmv_pgs_subtitle", "dvd_subtitle", "dvb_subtitle", "xsub")

@Serializable
data class SessionSubtitle(
    val id: String,
    val label: String = "",
    val language: String? = null,
    val format: String = "",
    val isDefault: Boolean = false,
    /** Relative and signed; always WebVTT whatever [format] the file has. */
    val url: String,
)

/** Where the intro and the credits are, when the server knows. */
@Serializable
data class SkipMarkers(
    val introStartMs: Long? = null,
    val introEndMs: Long? = null,
    val creditsStartMs: Long? = null,
    /** Credits length counted back from the end, for players that know the duration. */
    val creditsFromEndMs: Long? = null,
) {
    /** End of the intro while [positionMs] is inside it with more than a second to go. */
    fun introEnd(positionMs: Long): Long? {
        val start = introStartMs ?: return null
        val end = introEndMs ?: return null
        return end.takeIf { positionMs >= start && positionMs < end - 1_000 }
    }

    fun inCredits(positionMs: Long, durationMs: Long?): Boolean {
        val start = creditsStartMs
            ?: durationMs?.takeIf { it > 0 }?.let { d -> creditsFromEndMs?.let { d - it } }
            ?: return false
        return positionMs >= start
    }
}

@Serializable
data class TranscodeOffer(
    val hardware: Boolean = false,
    /** The viewer seems to be away from home and has to agree first. */
    val confirm: Boolean = false,
    /** The server can draw a picture subtitle into the video; one that cannot ignores the request. */
    val burnsSubtitles: Boolean = false,
    val tiers: List<Tier> = emptyList(),
) {
    /** Tiers no taller than the source; a 3840×1600 film counts as 4K. */
    fun tiersFor(video: MediaStream?): List<Tier> {
        val byWidth = (video?.width ?: 0) * 9 / 16
        val source = maxOf(video?.height ?: 0, byWidth).takeIf { it > 0 } ?: 2160
        return tiers.filter { it.height <= source * 1.1 }
    }
}

/** A picture size the server offers, with low, middle and high bitrates. */
@Serializable
data class Tier(val height: Int, val kbps: List<Int>) {
    val defaultKbps: Int get() = kbps.getOrElse(1) { kbps.firstOrNull() ?: 0 }

    val label: String
        get() = when {
            height >= 2160 -> "4K"
            else -> "${height}P"
        }
}

@Serializable
internal data class TranscodeRequest(
    val startMs: Long,
    val height: Int?,
    val videoKbps: Int?,
    val maxFps: Int? = null,
    val audioStreamIndex: Int? = null,
    val subtitleStreamIndex: Int? = null,
    val copyCodecs: List<String> = emptyList(),
    val confirmed: Boolean,
)

/** A running conversion; [playlistUrl] is relative and needs the session token. */
@Serializable
data class TranscodeSession(
    val sessionId: String,
    val playlistUrl: String,
    val durationMs: Long = 0,
    val mode: String = "",
    val width: Int = 0,
    val height: Int = 0,
    val videoKbps: Int = 0,
)

@Serializable
internal data class ProgressReport(
    val mediaFileId: String,
    val positionMs: Long,
    val durationMs: Long,
    val stopped: Boolean,
    val lastClient: String,
    /** Left out so the server decides; `true` when the viewer moved on to the next episode. */
    val isPlayed: Boolean? = null,
)
