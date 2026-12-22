package app.meridian.client.ui

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.unveilIn
import androidx.compose.animation.veilOut
import androidx.compose.ui.graphics.Color

private const val SlideMillis = 320
private const val FadeMillis = 160

/** How far the page underneath moves, as a share of its width. */
private const val Parallax = 4
private val Veil = Color.Black.copy(alpha = 0.32f)

/** Opening a page: it slides in over the current one, which drifts aside and dims. */
internal fun pushPage(): ContentTransform =
    slideInHorizontally(tween(SlideMillis, easing = FastOutSlowInEasing)) { it } togetherWith
        slideOutHorizontally(tween(SlideMillis, easing = FastOutSlowInEasing)) { -it / Parallax } +
        veilOut(tween(SlideMillis), targetColor = Veil)

/**
 * Going back, the reverse of [pushPage]. Under a back gesture ([gesture]) the page moves evenly
 * with the finger, and away from the edge the swipe began at.
 */
internal fun popPage(gesture: Boolean = false, fromRight: Boolean = false): ContentTransform {
    val easing = if (gesture) LinearEasing else FastOutSlowInEasing
    val side = if (fromRight) -1 else 1
    return slideInHorizontally(tween(SlideMillis, easing = easing)) { -side * it / Parallax } +
        unveilIn(tween(SlideMillis, easing = easing), initialColor = Veil) togetherWith
        slideOutHorizontally(tween(SlideMillis, easing = easing)) { side * it }
}

/** Between tabs, which sit side by side rather than on top of each other. */
internal fun switchTab(): ContentTransform = fadeIn(tween(FadeMillis)) togetherWith fadeOut(tween(FadeMillis))
