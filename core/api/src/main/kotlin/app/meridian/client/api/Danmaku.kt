package app.meridian.client.api

import kotlinx.serialization.Serializable

/** `GET /api/v1/playback/{media_file_id}/danmaku?start_ms=`: the comments of one window of the track. */
@Serializable
data class DanmakuWindow(
    /** `ready`, `unmatched`, `busy`, `unavailable` or `disabled`. */
    val status: String,
    val startMs: Long = 0,
    val endMs: Long = 0,
    /** Platforms that answered, e.g. `bilibili`. */
    val sources: List<String> = emptyList(),
    /** Sorted by time. */
    val comments: List<DanmakuComment> = emptyList(),
) {
    val ready: Boolean get() = status == "ready"

    /** Asking again will not help: no plugin is on, or no source knows this title. */
    val final: Boolean get() = status == "disabled" || status == "unmatched"

    companion object {
        /** Length of one window. */
        const val LENGTH_MS = 120_000L
    }
}

@Serializable
data class DanmakuComment(
    val timeMs: Long,
    /** Numbered like Bilibili: 4 bottom, 5 top, the others scroll. */
    val mode: Int = 1,
    /** `0xRRGGBB`. */
    val color: Int = 0xFFFFFF,
    val text: String,
) {
    val placement: DanmakuPlacement
        get() = when (mode) {
            4 -> DanmakuPlacement.Bottom
            5 -> DanmakuPlacement.Top
            else -> DanmakuPlacement.Scroll
        }
}

enum class DanmakuPlacement { Scroll, Top, Bottom }
