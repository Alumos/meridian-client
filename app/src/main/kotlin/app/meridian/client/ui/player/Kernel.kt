package app.meridian.client.ui.player

import android.content.Context
import android.content.SharedPreferences
import android.hardware.display.DisplayManager
import android.media.MediaCodecInfo.CodecProfileLevel
import android.media.MediaCodecList
import android.view.Display
import androidx.core.content.edit
import androidx.media3.common.MimeTypes
import app.meridian.client.api.MediaStream
import app.meridian.client.mpv.MpvLib

/** The two engines a file can be played with; one steps in where the other fails. */
enum class Kernel(val label: String) {
    /** The system's decoders straight to the screen: least power, and HDR as the screen has it. */
    Exo("ExoPlayer"),

    /** Decodes nearly anything itself and maps every kind of HDR to any screen. */
    Mpv("mpv"),
    ;

    val other: Kernel get() = if (this == Exo) Mpv else Exo

    companion object {
        private const val KEY = "kernel"

        /** False for mpv in a build made without libmpv. */
        fun has(kernel: Kernel): Boolean = kernel == Exo || MpvLib.available

        /** The engine to start with, `null` to go by the file. */
        fun preferred(prefs: SharedPreferences): Kernel? =
            entries.firstOrNull { it.name == prefs.getString(KEY, null) }?.takeIf(::has)

        fun prefer(prefs: SharedPreferences, kernel: Kernel?) = prefs.edit {
            if (kernel == null) remove(KEY) else putString(KEY, kernel.name)
        }
    }
}

/** What this device shows by itself. */
internal class Screen(val hdr: Boolean, val decodesDolbyVision: Boolean) {
    companion object {
        fun of(context: Context): Screen {
            val display = context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
            @Suppress("DEPRECATION")
            val types = display?.hdrCapabilities?.supportedHdrTypes ?: IntArray(0)
            val dolbyVision = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { codec ->
                !codec.isEncoder && codec.supportedTypes.any { type ->
                    type.equals(MimeTypes.VIDEO_DOLBY_VISION, ignoreCase = true) &&
                        codec.getCapabilitiesForType(type).profileLevels.any { it.profile == CodecProfileLevel.DolbyVisionProfileDvheStn }
                }
            }
            return Screen(hdr = types.isNotEmpty(), decodesDolbyVision = dolbyVision)
        }
    }
}

/**
 * The engine that suits a file. Discs hold sound and picture subtitles ExoPlayer does not read;
 * Dolby Vision profile 5 has no ordinary picture underneath, so without the right decoder it comes
 * out green and purple; other HDR looks washed out on a screen without HDR unless it is mapped.
 */
internal fun suitedKernel(disc: Boolean, video: MediaStream?, screen: Screen): Kernel = when {
    disc -> Kernel.Mpv
    video?.dvProfile == 5 && !screen.decodesDolbyVision -> Kernel.Mpv
    video != null && video.isHdr && !screen.hdr -> Kernel.Mpv
    else -> Kernel.Exo
}
