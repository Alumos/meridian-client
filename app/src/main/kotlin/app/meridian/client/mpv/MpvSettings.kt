package app.meridian.client.mpv

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

/** How mpv draws; everything here costs or saves work for the graphics chip. */
data class MpvPicture(
    val quality: Quality = Quality.Balanced,
    val toneMapping: ToneMapping = ToneMapping.Auto,
    val deband: Boolean = false,
    val deinterlace: Boolean = false,
) {
    /** mpv's own sets of options for scaling and the like. */
    enum class Quality(val label: String, internal val profile: String?) {
        Fast("省电", "fast"), Balanced("均衡", null), High("高质量", "high-quality")
    }

    /** How HDR is fitted to a screen that shows less of it. */
    enum class ToneMapping(val label: String, internal val wire: String) {
        Auto("自动", "auto"), Bt2390("BT.2390", "bt.2390"), Spline("Spline", "spline"),
        Hable("Hable", "hable"), Mobius("Mobius", "mobius"),
    }

    fun save(prefs: SharedPreferences) = prefs.edit {
        putString("mpv_quality", quality.name)
        putString("mpv_tone_mapping", toneMapping.name)
        putBoolean("mpv_deband", deband)
        putBoolean("mpv_deinterlace", deinterlace)
    }

    companion object {
        fun read(prefs: SharedPreferences) = MpvPicture(
            quality = Quality.entries.firstOrNull { it.name == prefs.getString("mpv_quality", null) } ?: Quality.Balanced,
            toneMapping = ToneMapping.entries.firstOrNull { it.name == prefs.getString("mpv_tone_mapping", null) } ?: ToneMapping.Auto,
            deband = prefs.getBoolean("mpv_deband", false),
            deinterlace = prefs.getBoolean("mpv_deinterlace", false),
        )
    }
}

/** How mpv is set up; read when it is built. */
data class MpvSettings(
    val hardware: Boolean = true,
    val startBufferMs: Int = 500,
    val maxBufferMs: Int = 50_000,
    val picture: MpvPicture = MpvPicture(),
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
        // Filters, such as the one against interlacing, cannot reach frames that stay in the decoder.
        exactColors || picture.deinterlace -> "mediacodec-copy"
        else -> "mediacodec,mediacodec-copy"
    }

    internal fun options(context: Context): List<Pair<String, String>> = listOfNotNull(
        // First, as it sets several of the options below it.
        picture.quality.profile?.let { "profile" to it },
        "tone-mapping" to picture.toneMapping.wire,
        "deband" to if (picture.deband) "yes" else "no",
        "deinterlace" to if (picture.deinterlace) "auto" else "no",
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
        "cache-pause-wait" to (startBufferMs / 1000f).toString(),
        "cache-secs" to (maxBufferMs / 1000).toString(),
        "demuxer-readahead-secs" to (maxBufferMs / 1000).toString(),
        "demuxer-max-bytes" to "128MiB",
        "demuxer-max-back-bytes" to "32MiB",
    )
}
