package app.meridian.client.ui.player

import androidx.media3.common.text.Cue

/**
 * Media3 reads an ASS file's alignment but not its vertical margins, so two lines the file keeps
 * apart with `MarginV` (the translation under the original, say) land on the same spot and are
 * drawn over each other. Cues that share a spot are laid out one after another instead: the one
 * with the largest text stays at the spot, nearest the edge, and the others move towards the
 * middle of the picture.
 */
internal fun spreadCues(cues: List<Cue>): List<Cue> {
    if (cues.size < 2) return cues
    val bySpot = cues.groupBy { it.spot() }
    if (bySpot.none { (spot, group) -> spot != null && group.size > 1 }) return cues
    val out = ArrayList<Cue>(cues.size)
    for ((spot, group) in bySpot) {
        if (spot == null || group.size < 2) {
            out += group
            continue
        }
        // Cues anchored by their top edge sit at the top of the picture and stack downwards.
        val downwards = spot.lineAnchor == Cue.ANCHOR_TYPE_START
        var line = spot.line
        for (cue in group.sortedByDescending { it.size() }) {
            out += if (line == cue.line) cue else cue.buildUpon().setLine(line, Cue.LINE_TYPE_FRACTION).build()
            line += if (downwards) cue.height() else -cue.height()
        }
    }
    return out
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
private fun Cue.size(): Float =
    textSize.takeIf { it != Cue.DIMEN_UNSET && textSizeType != Cue.TEXT_SIZE_TYPE_ABSOLUTE } ?: DEFAULT_TEXT_SIZE

private fun Cue.height(): Float {
    val lines = (text?.count { it == '\n' } ?: 0) + 1
    return size() * lines * LINE_SPACING
}

/** What Media3's renderer uses when a cue gives no size. */
private const val DEFAULT_TEXT_SIZE = 0.0533f

/** A line of text is a little taller than its font size, and the outline adds to it. */
private const val LINE_SPACING = 1.2f

/**
 * Raises the lines in the lower half of the picture by [lift], a fraction of its height. Lines
 * the file placed in the upper half (signs, song lyrics) stay where they are; cues without a
 * line are raised by the view's bottom padding instead.
 */
internal fun liftCues(cues: List<Cue>, lift: Float): List<Cue> {
    if (lift <= 0f) return cues
    return cues.map { cue ->
        val spot = cue.spot()
        if (spot == null || spot.line < 0.5f) cue
        else cue.buildUpon().setLine((spot.line - lift).coerceAtLeast(0f), Cue.LINE_TYPE_FRACTION).build()
    }
}
