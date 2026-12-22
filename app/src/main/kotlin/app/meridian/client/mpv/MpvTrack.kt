package app.meridian.client.mpv

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackGroup
import androidx.media3.common.Tracks
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** An entry of mpv's `track-list`. */
@Serializable
internal data class MpvTrack(
    /** Counts tracks of the same type from 1; what `aid` and `sid` are set to. */
    val id: Int,
    val type: Type = Type.Other,
    /** The number the file itself gives the track; in a transport stream, its packets' number. */
    @SerialName("src-id") val sourceId: Long? = null,
    val title: String? = null,
    @SerialName("lang") val language: String? = null,
    val codec: String? = null,
    val selected: Boolean = false,
    val default: Boolean = false,
    val forced: Boolean = false,
    /** A picture that comes with the file, such as a cover. */
    val image: Boolean = false,
    val albumart: Boolean = false,
    @SerialName("demux-w") val width: Int? = null,
    @SerialName("demux-h") val height: Int? = null,
    @SerialName("demux-fps") val frameRate: Float? = null,
    @SerialName("demux-channel-count") val channels: Int? = null,
    @SerialName("demux-samplerate") val sampleRate: Int? = null,
) {
    @Serializable
    enum class Type {
        @SerialName("video") Video,
        @SerialName("audio") Audio,
        @SerialName("sub") Subtitle,
        Other,
    }

    /** Subtitles that are pictures of text, which only mpv can draw. */
    val picture: Boolean get() = type == Type.Subtitle && codec in PICTURES

    /** Subtitles that bring their own fonts, places and effects. */
    val styled: Boolean get() = type == Type.Subtitle && codec in STYLED

    val formatId: String get() = "mpv:${type.name}:$id"

    private val mimeType: String
        get() = when (type) {
            Type.Video -> VIDEO[codec] ?: "video/x-$codec"
            Type.Audio -> AUDIO[codec] ?: "audio/x-$codec"
            else -> TEXT[codec] ?: MimeTypes.TEXT_VTT
        }

    private fun format(): Format = Format.Builder()
        .setId(formatId)
        .setSampleMimeType(mimeType)
        .setLabel(title)
        .setLanguage(language)
        .setSelectionFlags((if (default) C.SELECTION_FLAG_DEFAULT else 0) or (if (forced) C.SELECTION_FLAG_FORCED else 0))
        .setWidth(width ?: Format.NO_VALUE)
        .setHeight(height ?: Format.NO_VALUE)
        .setFrameRate(frameRate ?: Format.NO_VALUE.toFloat())
        .setChannelCount(channels ?: Format.NO_VALUE)
        .setSampleRate(sampleRate ?: Format.NO_VALUE)
        .build()

    companion object {
        private val json = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
        }
        private val PICTURES = setOf("hdmv_pgs_subtitle", "dvd_subtitle", "dvb_subtitle", "xsub")
        private val STYLED = setOf("ass", "ssa")
        private val VIDEO = mapOf(
            "hevc" to MimeTypes.VIDEO_H265, "h264" to MimeTypes.VIDEO_H264, "av1" to MimeTypes.VIDEO_AV1,
            "vp9" to MimeTypes.VIDEO_VP9, "mpeg2video" to MimeTypes.VIDEO_MPEG2, "vc1" to MimeTypes.VIDEO_VC1,
        )
        private val AUDIO = mapOf(
            "aac" to MimeTypes.AUDIO_AAC, "ac3" to MimeTypes.AUDIO_AC3, "eac3" to MimeTypes.AUDIO_E_AC3,
            "truehd" to MimeTypes.AUDIO_TRUEHD, "dts" to MimeTypes.AUDIO_DTS, "flac" to MimeTypes.AUDIO_FLAC,
            "opus" to MimeTypes.AUDIO_OPUS, "mp3" to MimeTypes.AUDIO_MPEG, "vorbis" to MimeTypes.AUDIO_VORBIS,
        )
        private val TEXT = mapOf(
            "subrip" to MimeTypes.APPLICATION_SUBRIP, "ass" to MimeTypes.TEXT_SSA, "ssa" to MimeTypes.TEXT_SSA,
            "webvtt" to MimeTypes.TEXT_VTT, "mov_text" to MimeTypes.APPLICATION_TX3G,
            "hdmv_pgs_subtitle" to MimeTypes.APPLICATION_PGS, "dvd_subtitle" to MimeTypes.APPLICATION_VOBSUB,
            "dvb_subtitle" to MimeTypes.APPLICATION_DVBSUBS,
        )

        fun parse(text: String): List<MpvTrack> = try {
            json.decodeFromString<List<MpvTrack>>(text).filter { it.type != Type.Other && !it.albumart }
        } catch (_: IllegalArgumentException) {
            emptyList()
        }

        /** The tracks as Media3 has them, with the subtitle files next to the film after those inside it. */
        fun group(tracks: List<MpvTrack>, sidecars: List<MediaItem.SubtitleConfiguration>, chosen: String?): Tracks {
            val own = tracks.map { it.format() to it.selected }
            val files = sidecars.map { file ->
                Format.Builder().setId(file.id).setSampleMimeType(file.mimeType).setLanguage(file.language)
                    .setLabel(file.label).setSelectionFlags(file.selectionFlags).build() to (file.id == chosen)
            }
            // Until the film's own tracks are known, what is chosen is not either.
            if (own.isEmpty()) return Tracks.EMPTY
            return Tracks((own + files).map { (format, selected) ->
                Tracks.Group(TrackGroup(format.id!!, format), false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(selected))
            })
        }
    }
}
