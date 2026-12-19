package app.meridian.client.ui.player

import android.content.SharedPreferences
import androidx.core.content.edit
import app.meridian.client.api.DanmakuComment
import app.meridian.client.api.DanmakuPlacement

/** How bullet comments are shown; kept across files. */
data class DanmakuSettings(
    val visible: Boolean = true,
    val opacity: Float = 0.9f,
    /** Text height as a fraction of the picture's height. */
    val size: Float = 0.04f,
    /** Seconds a scrolling comment takes to cross the picture. */
    val seconds: Float = 7.5f,
    /** Room left above the comments, as a fraction of the picture's height. */
    val top: Float = 0f,
    /** How far down scrolling and top comments may go, as a fraction of the picture's height. */
    val area: Float = 0.75f,
    val scroll: Boolean = true,
    val atTop: Boolean = true,
    val atBottom: Boolean = true,
    /** Drop comments that find no free row instead of drawing them over another. */
    val antiOverlap: Boolean = true,
) {
    fun shows(placement: DanmakuPlacement) = when (placement) {
        DanmakuPlacement.Scroll -> scroll
        DanmakuPlacement.Top -> atTop
        DanmakuPlacement.Bottom -> atBottom
    }

    fun normalized() = copy(
        opacity = opacity.coerceIn(OPACITIES),
        size = size.coerceIn(SIZES),
        seconds = seconds.coerceIn(SECONDS),
        top = top.coerceIn(TOPS),
        area = area.coerceIn(AREAS),
    )

    fun save(prefs: SharedPreferences) = prefs.edit {
        putBoolean("danmaku_visible", visible)
        putFloat("danmaku_opacity", opacity)
        putFloat("danmaku_size", size)
        putFloat("danmaku_seconds", seconds)
        putFloat("danmaku_top", top)
        putFloat("danmaku_area", area)
        putBoolean("danmaku_scroll", scroll)
        putBoolean("danmaku_at_top", atTop)
        putBoolean("danmaku_at_bottom", atBottom)
        putBoolean("danmaku_anti_overlap", antiOverlap)
    }

    companion object {
        val OPACITIES = 0.2f..1f
        val SIZES = 0.025f..0.07f
        val SECONDS = 4f..14f
        val TOPS = 0f..0.4f
        val AREAS = 0.15f..1f

        fun read(prefs: SharedPreferences): DanmakuSettings {
            val d = DanmakuSettings()
            return DanmakuSettings(
                visible = prefs.getBoolean("danmaku_visible", d.visible),
                opacity = prefs.getFloat("danmaku_opacity", d.opacity),
                size = prefs.getFloat("danmaku_size", d.size),
                seconds = prefs.getFloat("danmaku_seconds", d.seconds),
                top = prefs.getFloat("danmaku_top", d.top),
                area = prefs.getFloat("danmaku_area", d.area),
                scroll = prefs.getBoolean("danmaku_scroll", d.scroll),
                atTop = prefs.getBoolean("danmaku_at_top", d.atTop),
                atBottom = prefs.getBoolean("danmaku_at_bottom", d.atBottom),
                antiOverlap = prefs.getBoolean("danmaku_anti_overlap", d.antiOverlap),
            ).normalized()
        }
    }
}

/** Index of the first comment after [timeMs] in a list sorted by time. */
internal fun List<DanmakuComment>.firstAfter(timeMs: Long): Int {
    var lo = 0
    var hi = size
    while (lo < hi) {
        val mid = (lo + hi) ushr 1
        if (this[mid].timeMs < timeMs) lo = mid + 1 else hi = mid
    }
    return lo
}

/** Where comments may go on a picture of [width] × [height] pixels. */
internal data class DanmakuGeometry(
    val width: Float,
    val height: Float,
    /** Text height in pixels; rows are a little taller. */
    val font: Float,
    val settings: DanmakuSettings,
    /** Film time a scrolling comment takes to cross: longer when the film plays faster. */
    val scrollMs: Long,
) {
    val rowHeight = font * ROW
    val top = settings.top * height

    /** Above the subtitles and the player's controls. */
    private val floor = height * (1 - BOTTOM_MARGIN)
    private val areaBottom = minOf(top + settings.area * height, floor - BOTTOM_ROWS * rowHeight)
    val rows = maxOf(1, ((areaBottom - top) / rowHeight).toInt())
    val bottomRows = maxOf(0, ((floor - top - rows * rowHeight) / rowHeight).toInt())

    fun yOfRow(row: Int) = top + row * rowHeight
    fun yOfBottomRow(row: Int) = floor - (row + 1) * rowHeight

    companion object {
        private const val ROW = 1.35f
        private const val BOTTOM_ROWS = 2
        /** Kept clear for subtitles and the controls. */
        private const val BOTTOM_MARGIN = 0.12f
    }
}

/**
 * Lays bullet comments out in rows as the film plays, the way the web player does: a scrolling
 * comment takes a row once the last one there is fully on screen and will not be caught up; top
 * and bottom comments stay four seconds in the middle. [T] is what the caller measured the text
 * with, kept to draw it.
 */
internal class DanmakuField<T>(private val measure: (DanmakuComment) -> Pair<Float, T>) {

    class Shown<T>(val comment: DanmakuComment, val start: Long, val width: Float, val row: Int, val text: T) {
        val placement get() = comment.placement
    }

    data class Placed<T>(val shown: Shown<T>, val x: Float, val y: Float)

    private var geometry: DanmakuGeometry? = null
    private var last = -1L
    private val shown = ArrayList<Shown<T>>()
    private var scrollRows = arrayOfNulls<Shown<T>>(0)
    private var topUntil = LongArray(0)
    private var bottomUntil = LongArray(0)

    /** Starts over with [geometry]: the comments that should be on screen are put back on the next frame. */
    fun layout(geometry: DanmakuGeometry) {
        this.geometry = geometry
        last = -1
    }

    /** Starts over at the next frame, as after a seek. */
    fun refill() {
        last = -1
    }

    /**
     * Moves to film time [now], taking new comments from [source] (`from`, `to` inclusive), and
     * returns where each comment on screen goes.
     */
    fun advance(now: Long, source: (Long, Long) -> Sequence<DanmakuComment>): List<Placed<T>> {
        val g = geometry ?: return emptyList()
        if (last < 0 || now < last || now - last > JUMP_MS) {
            shown.clear()
            scrollRows = arrayOfNulls(g.rows)
            topUntil = LongArray(g.rows) { Long.MIN_VALUE }
            bottomUntil = LongArray(g.bottomRows) { Long.MIN_VALUE }
            last = now - maxOf(g.scrollMs, FIXED_MS)
            // Comments at the very start time belong to this pass too.
            for (c in source(last, now)) spawn(c, g)
        } else if (now > last) {
            for (c in source(last + 1, now)) spawn(c, g)
        }
        last = now

        shown.removeAll { s ->
            val life = if (s.placement == DanmakuPlacement.Scroll) g.scrollMs else FIXED_MS
            now < s.start || now - s.start > life
        }
        return shown.map { s ->
            when (s.placement) {
                DanmakuPlacement.Top -> Placed(s, (g.width - s.width) / 2, g.yOfRow(s.row))
                DanmakuPlacement.Bottom -> Placed(s, (g.width - s.width) / 2, g.yOfBottomRow(s.row))
                DanmakuPlacement.Scroll -> Placed(s, xOf(s, now, g), g.yOfRow(s.row))
            }
        }
    }

    private fun speed(width: Float, g: DanmakuGeometry) = (g.width + width) / g.scrollMs

    private fun xOf(s: Shown<T>, now: Long, g: DanmakuGeometry) = g.width - (now - s.start) * speed(s.width, g)

    /** A row takes a new comment once the last one is fully in and the new one will not catch it. */
    private fun free(prev: Shown<T>, width: Float, now: Long, g: DanmakuGeometry): Boolean {
        if (xOf(prev, now, g) + prev.width + g.font > g.width) return false
        return now + g.scrollMs * g.width / (g.width + width) >= prev.start + g.scrollMs
    }

    private fun spawn(c: DanmakuComment, g: DanmakuGeometry) {
        if (!g.settings.shows(c.placement)) return
        val t = c.timeMs
        val (width, text) = measure(c)
        when (c.placement) {
            DanmakuPlacement.Bottom -> {
                val row = bottomUntil.indexOfFirst { it <= t }
                if (row < 0) return
                bottomUntil[row] = t + FIXED_MS
                shown += Shown(c, t, width, row, text)
            }
            DanmakuPlacement.Top -> {
                // A row whose scrolling comments have passed the middle.
                for (row in 0 until g.rows) {
                    val prev = scrollRows[row]
                    if (topUntil[row] > t) continue
                    if (prev != null && xOf(prev, t, g) + prev.width > (g.width - width) / 2) continue
                    topUntil[row] = t + FIXED_MS
                    shown += Shown(c, t, width, row, text)
                    return
                }
            }
            DanmakuPlacement.Scroll -> {
                for (row in 0 until g.rows) {
                    val prev = scrollRows[row]
                    if (topUntil[row] > t) continue
                    if (prev != null && !free(prev, width, t, g)) continue
                    place(Shown(c, t, width, row, text))
                    return
                }
                // Every row is taken: drop it, or run it over another one.
                if (!g.settings.antiOverlap) place(Shown(c, t, width, (t % g.rows).toInt(), text))
            }
        }
    }

    private fun place(s: Shown<T>) {
        scrollRows[s.row] = s
        shown += s
    }

    companion object {
        /** How long top and bottom comments stay. */
        const val FIXED_MS = 4_000L

        /** A jump in film time larger than this is a seek. */
        private const val JUMP_MS = 1_500L
    }
}
