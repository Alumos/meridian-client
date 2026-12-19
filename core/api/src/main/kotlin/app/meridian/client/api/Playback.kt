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
    val resumePositionMs: Long = 0,
    val isPlayed: Boolean = false,
    /** `null` when the server cannot convert this file. */
    val transcode: TranscodeOffer? = null,
) {
    val video: MediaStream? get() = streams.firstOrNull { it.streamType == "video" }
}

@Serializable
data class TranscodeOffer(
    val hardware: Boolean = false,
    /** The viewer seems to be away from home and has to agree first. */
    val confirm: Boolean = false,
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
)
