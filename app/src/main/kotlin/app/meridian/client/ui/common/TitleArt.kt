package app.meridian.client.ui.common

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.scale
import app.meridian.client.ui.LocalSignedIn
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap

/**
 * The title as its own artwork ([logo], an image hash), or [text] when there is none or it does not
 * load. A logo in plain white, grey or black takes [color], so it reads on a light page as on a dark one.
 */
@Composable
internal fun TitleArt(logo: String?, title: String, color: Color, modifier: Modifier, text: @Composable () -> Unit) {
    var failed by remember(logo) { mutableStateOf(false) }
    val signedIn = LocalSignedIn.current
    val url = signedIn.client.imageUrl(logo)
    if (url == null || failed) {
        text()
        return
    }
    var plain by remember(logo) { mutableStateOf(false) }
    val context = LocalContext.current
    AsyncImage(
        model = remember(url) { ImageRequest.Builder(context).data(url).allowHardware(false).build() },
        contentDescription = title,
        imageLoader = signedIn.images,
        contentScale = ContentScale.Fit,
        colorFilter = if (plain) ColorFilter.tint(color) else null,
        onSuccess = { plain = isPlain(it.result.image.toBitmap()) },
        onError = { failed = true },
        modifier = modifier,
    )
}

/** Whether nearly everything visible in [bitmap] is one shade of grey, judged from a small copy. */
private fun isPlain(bitmap: Bitmap): Boolean {
    val small = bitmap.scale(48, 24)
    val pixels = IntArray(small.width * small.height)
    small.getPixels(pixels, 0, small.width, 0, 0, small.width, small.height)
    return isPlain(pixels)
}

/** Over ARGB [pixels]: no colour to lose, and no second shade a flat tint would swallow. */
internal fun isPlain(pixels: IntArray): Boolean {
    val seen = pixels.filter { it ushr 24 > 160 }
    if (seen.isEmpty()) return false
    val channels = seen.map { listOf(it shr 16 and 0xFF, it shr 8 and 0xFF, it and 0xFF) }
    if (channels.count { it.max() - it.min() > 40 } > seen.size * 0.05) return false
    val shades = channels.map { it.max() }.sorted()
    return shades[(shades.size * 0.9).toInt()] - shades[(shades.size * 0.1).toInt()] < 90
}
