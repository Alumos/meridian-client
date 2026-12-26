package app.meridian.client.ui.player

/** A rectangle on screen, in pixels. */
internal data class Frame(val left: Float, val top: Float, val width: Float, val height: Float) {
    val right: Float get() = left + width
    val bottom: Float get() = top + height

    /** How much of this frame's height is past the bottom of a screen of [screenHeight], from 0 to 1. */
    fun hiddenBelow(screenHeight: Float): Float =
        if (height <= 0f) 0f else ((bottom - screenHeight) / height).coerceIn(0f, 1f)

    /** How far, as a fraction of this frame's height, its lowest subtitle line goes up to clear [edge]. */
    fun raisedAbove(edge: Float): Float =
        if (height <= 0f) 0f else ((top + height * BASE_LINE - edge) / height).coerceIn(0f, HALF)

    /** The part of this frame inside a screen of [screenWidth] × [screenHeight]. */
    fun visibleOn(screenWidth: Float, screenHeight: Float): Frame {
        val l = left.coerceAtLeast(0f)
        val t = top.coerceAtLeast(0f)
        return Frame(l, t, (right.coerceAtMost(screenWidth) - l).coerceAtLeast(0f), (bottom.coerceAtMost(screenHeight) - t).coerceAtLeast(0f))
    }
}

/**
 * Where the picture goes: sized by [mode], scaled by [zoom] around the centre and moved by
 * [panX], [panY], which are held back so that an enlarged picture never uncovers the screen's
 * edge; a picture smaller than the screen stays in the middle. `null` before the screen is measured; the whole screen until the picture's
 * [aspect] is known.
 */
internal fun pictureFrame(
    screenWidth: Float,
    screenHeight: Float,
    aspect: Float?,
    mode: FitMode,
    zoom: Float = 1f,
    panX: Float = 0f,
    panY: Float = 0f,
): Frame? {
    if (screenWidth <= 0f || screenHeight <= 0f) return null
    if (aspect == null || aspect <= 0f) return Frame(0f, 0f, screenWidth, screenHeight)
    val wider = screenWidth / screenHeight > aspect
    val (baseWidth, baseHeight) = when (mode) {
        FitMode.Fit -> if (wider) screenHeight * aspect to screenHeight else screenWidth to screenWidth / aspect
        FitMode.Crop -> if (wider) screenWidth to screenWidth / aspect else screenHeight * aspect to screenHeight
        FitMode.Stretch -> screenWidth to screenHeight
    }
    val width = baseWidth * zoom
    val height = baseHeight * zoom
    val x = panX.coerceIn(-slack(width, screenWidth), slack(width, screenWidth))
    val y = panY.coerceIn(-slack(height, screenHeight), slack(height, screenHeight))
    return Frame((screenWidth - width) / 2 + x, (screenHeight - height) / 2 + y, width, height)
}

/** How far a picture of [size] may move each way before its edge comes into view. */
private fun slack(size: Float, screen: Float) = ((size - screen) / 2).coerceAtLeast(0f)

internal const val MIN_ZOOM = 0.5f
internal const val MAX_ZOOM = 4f
