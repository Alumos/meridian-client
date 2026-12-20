package app.meridian.client.ui.player

import android.content.Intent

/**
 * Tracks chosen before playback, on the detail page. [audio] counts the file's audio tracks from 0;
 * [text] is left to the player's own choice unless set.
 */
data class TrackPick(val audio: Int? = null, val text: Text = Text.Auto) {
    sealed interface Text {
        /** The player decides, by the subtitle language in settings. */
        data object Auto : Text
        data object Off : Text

        /** The [ordinal]th subtitle inside the file, from 1, as the player numbers them. */
        data class Embedded(val ordinal: Int, val label: String) : Text
    }

    internal fun writeTo(intent: Intent): Intent = intent.apply {
        audio?.let { putExtra(EXTRA_AUDIO, it) }
        when (text) {
            Text.Auto -> Unit
            Text.Off -> putExtra(EXTRA_TEXT, OFF)
            is Text.Embedded -> putExtra(EXTRA_TEXT, text.ordinal).putExtra(EXTRA_TEXT_LABEL, text.label)
        }
    }

    internal companion object {
        private const val EXTRA_AUDIO = "audio_ordinal"
        private const val EXTRA_TEXT = "text_ordinal"
        private const val EXTRA_TEXT_LABEL = "text_label"
        private const val OFF = 0

        fun from(intent: Intent): TrackPick? {
            val audio = intent.getIntExtra(EXTRA_AUDIO, -1).takeIf { it >= 0 }
            val text = when (val ordinal = intent.getIntExtra(EXTRA_TEXT, -1)) {
                -1 -> Text.Auto
                OFF -> Text.Off
                else -> Text.Embedded(ordinal, intent.getStringExtra(EXTRA_TEXT_LABEL).orEmpty())
            }
            return TrackPick(audio, text).takeIf { audio != null || text != Text.Auto }
        }
    }
}
