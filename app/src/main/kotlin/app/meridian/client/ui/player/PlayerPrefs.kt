package app.meridian.client.ui.player

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

/** Player settings, shared by the player and the settings pages. */
internal object PlayerPrefs {
    private const val NAME = "player"
    private const val FIT = "fit_mode"
    private const val SUBTITLE_LANGUAGE = "subtitle_language"
    private const val AUDIO_LANGUAGE = "audio_language"
    private const val SCALE = "subtitle_scale"
    private const val SECONDARY_SCALE = "subtitle_secondary_scale"
    private const val LIFT = "subtitle_lift"
    private const val SHIFT = "subtitle_shift"

    /** Language codes for picking a subtitle track on start; empty turns subtitles on only when forced. */
    val LANGUAGES = listOf("zh" to "中文", "en" to "英语", "ja" to "日语", "" to "不自动开启")

    /** Language codes for the sound to start with; empty leaves it to the file. */
    val AUDIO_LANGUAGES = listOf("" to "片源默认", "zh" to "中文", "yue" to "粤语", "en" to "英语", "ja" to "日语", "ko" to "韩语")

    fun of(context: Context): SharedPreferences = context.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    fun subtitleLanguage(prefs: SharedPreferences): String =
        prefs.getString(SUBTITLE_LANGUAGE, null)?.takeIf { code -> LANGUAGES.any { it.first == code } } ?: "zh"

    fun setSubtitleLanguage(prefs: SharedPreferences, code: String) = prefs.edit { putString(SUBTITLE_LANGUAGE, code) }

    fun audioLanguage(prefs: SharedPreferences): String =
        prefs.getString(AUDIO_LANGUAGE, null)?.takeIf { code -> AUDIO_LANGUAGES.any { it.first == code } }.orEmpty()

    fun setAudioLanguage(prefs: SharedPreferences, code: String) = prefs.edit { putString(AUDIO_LANGUAGE, code) }

    fun fit(prefs: SharedPreferences): FitMode = FitMode.entries.getOrElse(prefs.getInt(FIT, 0)) { FitMode.Fit }

    fun setFit(prefs: SharedPreferences, mode: FitMode) = prefs.edit { putInt(FIT, mode.ordinal) }

    fun subtitleStyle(prefs: SharedPreferences) = SubtitleStyle(
        scale = prefs.getFloat(SCALE, 1f),
        secondaryScale = prefs.getFloat(SECONDARY_SCALE, 1f),
        lift = prefs.getFloat(LIFT, 0f),
        shift = prefs.getFloat(SHIFT, 0f),
    ).normalized()

    /** Saves [style] within its ranges and returns what was saved. */
    fun setSubtitleStyle(prefs: SharedPreferences, style: SubtitleStyle): SubtitleStyle {
        val saved = style.normalized()
        prefs.edit {
            putFloat(SCALE, saved.scale)
            putFloat(SECONDARY_SCALE, saved.secondaryScale)
            putFloat(LIFT, saved.lift)
            putFloat(SHIFT, saved.shift)
        }
        return saved
    }

    private fun SubtitleStyle.normalized() = SubtitleStyle(
        scale = scale.coerceIn(SubtitleStyle.SCALES),
        secondaryScale = secondaryScale.coerceIn(SubtitleStyle.SCALES),
        lift = lift.coerceIn(SubtitleStyle.LIFTS),
        shift = shift.coerceIn(SubtitleStyle.SHIFTS),
    )
}
