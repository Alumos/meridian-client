package app.meridian.client.ui.player

import android.content.SharedPreferences
import androidx.core.content.edit

/** How the player behaves whatever it plays with; read when the player opens. */
data class PlayerOptions(
    val resume: Boolean = true,
    val autoNext: Boolean = true,
    val skipIntro: Boolean = false,
    val skipCredits: Boolean = false,
    /** Plays on when the viewer comes back to a player that leaving had paused. */
    val playOnReturn: Boolean = false,
    /** Shrinks into a small window when the viewer leaves while it plays. */
    val autoPip: Boolean = true,
    /** Lands on the exact frame, instead of the nearest one that loads faster. */
    val exactSeek: Boolean = true,
    val rewindSeconds: Int = 10,
    val forwardSeconds: Int = 10,
    /** 0 leaves the controls until they are tapped away. */
    val hideSeconds: Int = 3,
    /** The end of the progress bar counts down instead of giving the length. */
    val showRemaining: Boolean = false,
    /** Turns with the phone, instead of staying landscape. */
    val rotate: Boolean = false,
) {
    fun save(prefs: SharedPreferences) = prefs.edit {
        putBoolean("resume", resume)
        putBoolean("auto_next", autoNext)
        putBoolean("skip_intro", skipIntro)
        putBoolean("skip_credits", skipCredits)
        putBoolean("play_on_return", playOnReturn)
        putBoolean("auto_pip", autoPip)
        putBoolean("exact_seek", exactSeek)
        putInt("rewind_seconds", rewindSeconds)
        putInt("forward_seconds", forwardSeconds)
        putInt("hide_controls_seconds", hideSeconds)
        putBoolean("show_remaining", showRemaining)
        putBoolean("rotate", rotate)
    }

    companion object {
        val STEPS = listOf(5, 10, 15, 30, 60)
        val HIDE_AFTER = listOf(3, 5, 10, 0)

        /** One step for both ways, from before they could differ. */
        private const val OLD_STEP = "seek_step_seconds"

        fun read(prefs: SharedPreferences): PlayerOptions {
            val d = PlayerOptions()
            val step = prefs.getInt(OLD_STEP, d.forwardSeconds)
            return PlayerOptions(
                resume = prefs.getBoolean("resume", d.resume),
                autoNext = prefs.getBoolean("auto_next", d.autoNext),
                skipIntro = prefs.getBoolean("skip_intro", d.skipIntro),
                skipCredits = prefs.getBoolean("skip_credits", d.skipCredits),
                playOnReturn = prefs.getBoolean("play_on_return", d.playOnReturn),
                autoPip = prefs.getBoolean("auto_pip", d.autoPip),
                exactSeek = prefs.getBoolean("exact_seek", d.exactSeek),
                rewindSeconds = prefs.getInt("rewind_seconds", step).takeIf { it in STEPS } ?: d.rewindSeconds,
                forwardSeconds = prefs.getInt("forward_seconds", step).takeIf { it in STEPS } ?: d.forwardSeconds,
                hideSeconds = prefs.getInt("hide_controls_seconds", d.hideSeconds).takeIf { it in HIDE_AFTER } ?: d.hideSeconds,
                showRemaining = prefs.getBoolean("show_remaining", d.showRemaining),
                rotate = prefs.getBoolean("rotate", d.rotate),
            )
        }
    }
}
