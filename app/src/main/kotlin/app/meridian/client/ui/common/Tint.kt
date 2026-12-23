package app.meridian.client.ui.common

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.ColorUtils
import androidx.palette.graphics.Palette
import app.meridian.client.ui.LocalSignedIn
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The rating star's gold. */
internal val Star = Color(0xFFFFC107)

/** The most vivid colour of [url]'s image, worked out from a small copy; null until it is known. */
@Composable
internal fun rememberSeed(url: String?): Color? {
    val signedIn = LocalSignedIn.current
    val context = LocalContext.current
    val known = remember { HashMap<String, Color>() }
    // Keeps the last colour while the next one is worked out, so the page fades instead of flashing.
    val seed by produceState<Color?>(initialValue = null, url) {
        if (url == null) return@produceState
        known[url]?.let {
            value = it
            return@produceState
        }
        val request = ImageRequest.Builder(context).data(url).size(96).allowHardware(false).build()
        val bitmap = (signedIn.images.execute(request) as? SuccessResult)?.image?.toBitmap() ?: return@produceState
        val rgb = withContext(Dispatchers.Default) {
            Palette.from(bitmap).generate().let { it.vibrantSwatch ?: it.darkVibrantSwatch ?: it.dominantSwatch }?.rgb
        } ?: return@produceState
        Color(rgb).also {
            known[url] = it
            value = it
        }
    }
    return seed
}

/** The page colour for [seed]: deep and muted in dark mode, pale in light mode, so text keeps its contrast. */
internal fun tinted(seed: Color?, surface: Color): Color {
    seed ?: return surface
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(seed.toArgb(), hsl)
    val dark = surface.luminance() < 0.5f
    hsl[1] = hsl[1].coerceAtMost(if (dark) 0.55f else 0.45f)
    hsl[2] = if (dark) 0.13f else 0.93f
    return Color(ColorUtils.HSLToColor(hsl))
}


/** Over artwork at the top of a page: a veil of the [page] colour behind the clock, clear until [clear], then into that colour. */
internal fun Modifier.fadeInto(page: State<Color>, clear: Float, nearly: Float): Modifier = drawBehind {
    val color = page.value
    drawRect(
        Brush.verticalGradient(
            0f to color.copy(alpha = 0.6f),
            0.16f to Color.Transparent,
            clear to Color.Transparent,
            nearly to color.copy(alpha = 0.88f),
            1f to color,
        ),
    )
}
