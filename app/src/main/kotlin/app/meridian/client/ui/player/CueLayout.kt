package app.meridian.client.ui.player

import androidx.media3.common.text.Cue

/**
 * How the viewer wants dialogue drawn. Sizes are multiples of what the file asks for; [lift] and
 * [shift] are fractions of the picture's height and width.
 */
data class SubtitleStyle(
    /** The main line: the larger one of a bilingual pair, or the only one. */
    val scale: Float = 1f,
    /** The smaller line of a bilingual pair, and the second subtitle track. */
    val secondaryScale: Float = 1f,
    /** Upwards. */
    val lift: Float = 0f,
    /** Rightwards; negative moves left. */
    val shift: Float = 0f,
) {
    companion object {
        val SCALES = 0.5f..2f
        val LIFTS = 0f..0.3f
        val SHIFTS = -0.3f..0.3f
    }
}

/**
 * Lays out the subtitle lines on screen now: [primary] from the player, [secondary] lines of a
 * second track. Only dialogue moves and changes size: lines in the lower half of the picture,
 * and lines without a place, which go where the view would have put them. Signs and song lyrics
 * the file placed in the upper half stay as they are.
 *
 * Media3 reads an ASS file's alignment but not its vertical margins, so two lines the file keeps
 * apart with `MarginV` (the translation under the original, say) land on the same spot. Lines
 * that share a spot are stacked instead: the one with the largest text is the main line and stays
 * nearest the edge, the others are secondary and go towards the middle. The second track's lines
 * go above the dialogue at the bottom.
 *
 * [baseSize] is the text size, as a fraction of the picture's height, of lines that give none;
 * [aspect] is the picture's width over its height, to tell how wide a line is and whether it wraps.
 */
internal fun arrangeCues(
    primary: List<Cue>,
    secondary: List<String> = emptyList(),
    style: SubtitleStyle = SubtitleStyle(),
    baseSize: Float = DEFAULT_TEXT_SIZE,
    aspect: Float = 16f / 9f,
): List<Cue> {
    val measure = Measure(baseSize, aspect)
    if (primary.isEmpty() && secondary.isEmpty()) return primary
    val out = ArrayList<Cue>(primary.size + secondary.size)
    // Lines the viewer's lift and shift apply to, by their place in [out].
    val dialogue = ArrayList<Boolean>(primary.size + secondary.size)
    // Where the dialogue at the bottom ends upwards; the second track goes above it.
    var bottomTop: Float? = null
    var bottomLine = -1f

    for ((spot, group) in primary.map { it.placed(baseSize) }.groupBy { it.spot() }) {
        if (spot == null) {
            group.forEach { out += it; dialogue += false }
            continue
        }
        val isDialogue = spot.line >= HALF
        val downwards = spot.lineAnchor == Cue.ANCHOR_TYPE_START
        var line = spot.line
        group.sortedByDescending { it.size(measure.baseSize) }.forEachIndexed { index, cue ->
            val scale = when {
                !isDialogue -> 1f
                index == 0 -> style.scale
                else -> style.secondaryScale
            }
            val sized = cue.scaled(scale, baseSize)
            out += if (line == cue.line) sized else sized.buildUpon().setLine(line, Cue.LINE_TYPE_FRACTION).build()
            dialogue += isDialogue
            line += if (downwards) measure.height(sized) else -measure.height(sized)
        }
        if (isDialogue && !downwards && spot.line > bottomLine) {
            bottomLine = spot.line
            bottomTop = line
        }
    }

    var line = bottomTop ?: BASE_LINE
    for (text in secondary) {
        if (text.isBlank()) continue
        val cue = Cue.Builder()
            .setText(text)
            .setLine(line, Cue.LINE_TYPE_FRACTION)
            .setLineAnchor(Cue.ANCHOR_TYPE_END)
            .setPosition(0.5f)
            .setPositionAnchor(Cue.ANCHOR_TYPE_MIDDLE)
            .setTextSize(baseSize * style.secondaryScale, Cue.TEXT_SIZE_TYPE_FRACTIONAL)
            .build()
        out += cue
        dialogue += true
        line -= measure.height(cue)
    }

    if (style.lift == 0f && style.shift == 0f) return out
    return out.mapIndexed { i, cue -> if (dialogue[i]) cue.moved(style.lift, style.shift, measure) else cue }
}

/**
 * Gives a line without a place the spot the view would draw it at. Media3 numbers those of a WebVTT
 * file from the bottom instead, as rows -1, -2 and so on.
 */
private fun Cue.placed(baseSize: Float): Cue =
    if (bitmap == null && verticalType == Cue.TYPE_UNSET && (line == Cue.DIMEN_UNSET || (lineType == Cue.LINE_TYPE_NUMBER && line < 0))) {
        buildUpon()
            .setLine(BASE_LINE, Cue.LINE_TYPE_FRACTION)
            .setLineAnchor(Cue.ANCHOR_TYPE_END)
            .apply { if (textSize == Cue.DIMEN_UNSET) setTextSize(baseSize, Cue.TEXT_SIZE_TYPE_FRACTIONAL) }
            .build()
    } else {
        this
    }

private fun Cue.scaled(scale: Float, baseSize: Float): Cue = when {
    scale == 1f -> this
    textSize == Cue.DIMEN_UNSET -> buildUpon().setTextSize(baseSize * scale, Cue.TEXT_SIZE_TYPE_FRACTIONAL).build()
    else -> buildUpon().setTextSize(textSize * scale, textSizeType).build()
}

/**
 * Moves a line up by [lift] and sideways by [shift], but not past the picture's edge: the view
 * narrows a line that would cross it, and the line wraps onto the ones above. A long line stops
 * at the edge while shorter ones move all the way.
 */
private fun Cue.moved(lift: Float, shift: Float, measure: Measure): Cue {
    val builder = buildUpon().setLine((line - lift).coerceAtLeast(0f), Cue.LINE_TYPE_FRACTION)
    if (shift != 0f) {
        val centred = position == Cue.DIMEN_UNSET || positionAnchor == Cue.ANCHOR_TYPE_MIDDLE || positionAnchor == Cue.TYPE_UNSET
        val from = if (position == Cue.DIMEN_UNSET) 0.5f else position
        val to = if (centred) {
            val half = measure.width(this).coerceAtMost(1f) / 2 + EDGE
            if (half < 0.5f) (from + shift).coerceIn(half, 1 - half) else from
        } else {
            (from + shift).coerceIn(0f, 1f)
        }
        builder.setPosition(to)
        if (position == Cue.DIMEN_UNSET) builder.setPositionAnchor(Cue.ANCHOR_TYPE_MIDDLE)
    }
    return builder.build()
}

/**
 * Rough sizes of a line on a picture [aspect] times as wide as it is tall: a Chinese or Japanese
 * character is as wide as the text is tall, other characters a little over half that. Good enough
 * to tell how many rows a line takes once the view wraps it.
 */
private class Measure(val baseSize: Float, private val aspect: Float) {
    /** Width of the widest row as a fraction of the picture's width, with the view's padding. */
    fun width(cue: Cue): Float {
        val size = cue.size(baseSize)
        return cue.text.rows().maxOfOrNull { ems(it) + PADDING_EMS }?.let { it * size / aspect } ?: 0f
    }

    fun height(cue: Cue): Float {
        val size = cue.size(baseSize)
        val rows = cue.text.rows().sumOf { row ->
            val width = (ems(row) + PADDING_EMS) * size / aspect
            maxOf(1, kotlin.math.ceil(width / USABLE_WIDTH).toInt())
        }
        return size * maxOf(1, rows) * LINE_SPACING
    }

    private fun CharSequence?.rows(): List<CharSequence> = this?.split('\n') ?: listOf("")

    private fun ems(row: CharSequence): Float = row.sumOf { c ->
        when {
            c.code >= WIDE_FROM -> 1.0
            c == ' ' -> 0.3
            else -> 0.58
        }
    }.toFloat()

    companion object {
        /** Where the wide scripts start: CJK radicals, kana, ideographs, full-width forms. */
        private const val WIDE_FROM = 0x2E80

        /** The view pads a line's box on both sides. */
        private const val PADDING_EMS = 0.25f

        /** Width the view lays a line out in. */
        private const val USABLE_WIDTH = 0.9f
    }
}

private data class Spot(
    val line: Float,
    val lineAnchor: Int,
    val position: Float,
    val positionAnchor: Int,
)

/** Only text placed at a fraction of the picture's height; bitmaps and vertical text keep theirs. */
private fun Cue.spot(): Spot? =
    if (bitmap != null || verticalType != Cue.TYPE_UNSET || lineType != Cue.LINE_TYPE_FRACTION || line == Cue.DIMEN_UNSET) {
        null
    } else {
        Spot(line, lineAnchor, position, positionAnchor)
    }

/** Text size as a fraction of the picture's height. */
private fun Cue.size(baseSize: Float): Float =
    textSize.takeIf { it != Cue.DIMEN_UNSET && textSizeType != Cue.TEXT_SIZE_TYPE_ABSOLUTE } ?: baseSize

/** What Media3's renderer uses when a cue gives no size. */
internal const val DEFAULT_TEXT_SIZE = 0.0533f

/** Where the view puts the bottom of a line without a place: above its default bottom padding. */
internal const val BASE_LINE = 0.92f

/** Lines placed below this, as a fraction of the picture's height, are dialogue. */
internal const val HALF = 0.5f

/** Kept clear between a moved line and the picture's edge. */
private const val EDGE = 0.02f

/** A line of text is a little taller than its font size, and the outline adds to it. */
private const val LINE_SPACING = 1.2f
