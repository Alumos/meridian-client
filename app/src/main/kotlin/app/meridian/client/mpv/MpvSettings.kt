package app.meridian.client.mpv

import android.content.Context

/** How mpv is set up; read when it is built. */
data class MpvSettings(
    val hardware: Boolean = true,
    val maxBufferMs: Int = 50_000,
    /** Languages of sound to prefer, as the system lists them. */
    val audioLanguages: List<String> = emptyList(),
) {
    /** libplacebo's renderer: Dolby Vision and HDR10+ come out right on any screen. */
    internal val videoOutput: String get() = "gpu-next"

    /**
     * [exactColors] has the frames copied out of the decoder. Frames taken straight from it have
     * been through the driver's own conversion, which knows nothing of Dolby Vision.
     */
    internal fun decoder(exactColors: Boolean): String = when {
        !hardware -> "no"
        exactColors -> "mediacodec-copy"
        else -> "mediacodec,mediacodec-copy"
    }

    internal fun options(context: Context): List<Pair<String, String>> = listOf(
        "config" to "no",
        "idle" to "yes",
        "force-window" to "no",
        "keep-open" to "yes",
        "keep-open-pause" to "no",
        "osd-level" to "0",
        "input-default-bindings" to "no",
        "input-vo-keyboard" to "no",
        "load-unsafe-playlists" to "no",
        "vo" to "null",
        "gpu-context" to "android",
        "opengl-es" to "yes",
        "hwdec" to decoder(exactColors = false),
        "hwdec-codecs" to "all",
        "ao" to "audiotrack,aaudio",
        "audio-client-name" to "Meridian",
        "alang" to audioLanguages.joinToString(","),
        // Which subtitles show is the app's choice.
        "sid" to "no",
        "sub-auto" to "no",
        "sub-font-provider" to "none",
        "sub-fonts-dir" to MpvPlayer.fonts(context).path,
        "sub-font" to "Noto Sans CJK SC",
        "sub-ass-override" to "scale",
        "cache" to "yes",
        "cache-pause-initial" to "yes",
        "cache-secs" to (maxBufferMs / 1000).toString(),
        "demuxer-readahead-secs" to (maxBufferMs / 1000).toString(),
        "demuxer-max-bytes" to "128MiB",
        "demuxer-max-back-bytes" to "32MiB",
    )
}
