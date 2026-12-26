package app.meridian.client.ui.player

import android.content.Context
import android.content.SharedPreferences
import android.os.Looper
import androidx.core.content.edit
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ForwardingRenderer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioCapabilities
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import androidx.media3.exoplayer.text.TextOutput
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector

/** ExoPlayer's settings, of which mpv follows [decoder] and the buffers; a player reads them when it is built. */
data class ExoSettings(
    val decoder: Decoder = Decoder.Hardware,
    val tunneling: Boolean = false,
    val startBufferMs: Int = 500,
    val maxBufferMs: Int = 50_000,
    val passthrough: Boolean = true,
    val floatOutput: Boolean = false,
) {
    enum class Decoder(val label: String) {
        Hardware("硬解优先"),

        /** The system's software decoders first: slower, but they cope with streams some chips get wrong. */
        Software("软解优先"),
    }

    fun save(prefs: SharedPreferences) = prefs.edit {
        putString("exo_decoder", decoder.name)
        putBoolean("exo_tunneling", tunneling)
        putInt(START_BUFFER, startBufferMs)
        putInt("exo_max_buffer_ms", maxBufferMs)
        putBoolean("exo_passthrough", passthrough)
        putBoolean("exo_float_output", floatOutput)
    }

    companion object {
        private const val START_BUFFER = "start_buffer_ms"

        /** Where it was kept while 2.5 s was the default, which was saved along with any other setting. */
        private const val OLD_START_BUFFER = "exo_start_buffer_ms"
        private const val OLD_DEFAULT = 2_500
        val START_BUFFERS = listOf(500, 1_000, 2_500, 5_000)
        val MAX_BUFFERS = listOf(50_000, 120_000, 300_000)

        fun read(prefs: SharedPreferences): ExoSettings {
            val d = ExoSettings()
            val old = prefs.getInt(OLD_START_BUFFER, OLD_DEFAULT).takeIf { it != OLD_DEFAULT } ?: d.startBufferMs
            return ExoSettings(
                decoder = Decoder.entries.firstOrNull { it.name == prefs.getString("exo_decoder", null) } ?: d.decoder,
                tunneling = prefs.getBoolean("exo_tunneling", d.tunneling),
                startBufferMs = prefs.getInt(START_BUFFER, old).takeIf { it in START_BUFFERS } ?: d.startBufferMs,
                maxBufferMs = prefs.getInt("exo_max_buffer_ms", d.maxBufferMs).takeIf { it in MAX_BUFFERS } ?: d.maxBufferMs,
                passthrough = prefs.getBoolean("exo_passthrough", d.passthrough),
                floatOutput = prefs.getBoolean("exo_float_output", d.floatOutput),
            )
        }
    }
}

/**
 * Orders a format's decoders. With [softwareFirst] the software-only ones come first; the player
 * still ranks decoders that can handle the stream above those that cannot. The player flips it
 * once when a decoder fails partway, which happens after the start-up fallback is over.
 */
internal class DecoderOrder(@Volatile var softwareFirst: Boolean) : MediaCodecSelector {
    override fun getDecoderInfos(mimeType: String, requiresSecureDecoder: Boolean, requiresTunnelingDecoder: Boolean): List<MediaCodecInfo> {
        val infos = MediaCodecUtil.getDecoderInfos(mimeType, requiresSecureDecoder, requiresTunnelingDecoder)
        return if (softwareFirst) infos.sortedBy { !it.softwareOnly } else infos
    }
}

/** How much later than the picture sound and subtitles come; negative for earlier. Read as they play. */
internal class Sync {
    @Volatile var audioUs = 0L
    @Volatile var textUs = 0L
}

/** A decoder that fails to start (common on TVs) gives way to the next one the system offers. */
internal fun ExoSettings.renderers(context: Context, order: DecoderOrder, sync: Sync): DefaultRenderersFactory {
    val passthrough = passthrough
    val factory = object : DefaultRenderersFactory(context) {
        override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink? {
            val sink = if (passthrough) {
                super.buildAudioSink(context, enableFloatOutput, enableAudioTrackPlaybackParams) ?: return null
            } else {
                // Reporting plain PCM only makes the player decode every track itself instead of sending the bitstream on.
                DefaultAudioSink.Builder(context)
                    .setAudioCapabilities(AudioCapabilities.DEFAULT_AUDIO_CAPABILITIES)
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .build()
            }
            // The picture follows the clock of the sound: a clock that runs ahead leaves the sound behind.
            return object : ForwardingAudioSink(sink) {
                override fun getCurrentPositionUs(sourceEnded: Boolean): Long {
                    val position = super.getCurrentPositionUs(sourceEnded)
                    return if (position == AudioSink.CURRENT_POSITION_NOT_SET) position else position + sync.audioUs
                }
            }
        }

        override fun buildTextRenderers(
            context: Context,
            output: TextOutput,
            outputLooper: Looper,
            extensionRendererMode: Int,
            out: ArrayList<Renderer>,
        ) {
            val first = out.size
            super.buildTextRenderers(context, output, outputLooper, extensionRendererMode, out)
            for (i in first until out.size) {
                out[i] = object : ForwardingRenderer(out[i]) {
                    override fun render(positionUs: Long, elapsedRealtimeUs: Long) =
                        super.render(positionUs - sync.textUs, elapsedRealtimeUs)

                    override fun getDurationToProgressUs(positionUs: Long, elapsedRealtimeUs: Long) =
                        super.getDurationToProgressUs(positionUs - sync.textUs, elapsedRealtimeUs)
                }
            }
        }
    }
    factory.setEnableDecoderFallback(true)
    factory.setEnableAudioFloatOutput(floatOutput)
    factory.setMediaCodecSelector(order)
    return factory
}

/** Starts after [ExoSettings.startBufferMs] and reads ahead up to [ExoSettings.maxBufferMs], within the default memory cap. */
internal fun ExoSettings.loadControl(): DefaultLoadControl {
    val min = minOf(DefaultLoadControl.DEFAULT_MIN_BUFFER_MS, maxBufferMs)
    return DefaultLoadControl.Builder()
        .setBufferDurationsMs(
            min,
            maxBufferMs,
            startBufferMs,
            maxOf(startBufferMs, DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS).coerceAtMost(min),
        )
        .build()
}

/** Tunneled playback hands frames straight to the display path; only some TVs support it, others ignore it. */
internal fun ExoSettings.trackSelector(context: Context) = DefaultTrackSelector(context).apply {
    if (tunneling) setParameters(buildUponParameters().setTunnelingEnabled(true))
}
