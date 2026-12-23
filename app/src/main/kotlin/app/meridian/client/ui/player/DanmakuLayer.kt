package app.meridian.client.ui.player

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.meridian.client.api.DanmakuComment
import kotlinx.coroutines.delay

/**
 * Bullet comments over the picture, following the player's film time: they stop when it pauses,
 * and the screen fills again after a seek.
 */
@Composable
internal fun DanmakuLayer(vm: PlayerViewModel, modifier: Modifier) {
    val settings = vm.danmakuSettings
    if (!settings.visible) return
    val measurer = rememberTextMeasurer(cacheSize = 0)
    val density = LocalDensity.current
    val minFont = with(density) { 12.dp.toPx() }
    val maxFont = with(density) { 40.dp.toPx() }
    // Changed while drawing, where writing to Compose state would ask for yet another frame.
    val drawn = remember { Drawn() }
    val field = remember {
        DanmakuField<TextLayoutResult> { comment ->
            val text = measurer.measure(comment.text, drawn.style, softWrap = false, maxLines = 1)
            text.size.width.toFloat() to text
        }
    }
    var frame by remember { mutableLongStateOf(0L) }

    // Comments move only while the film does; otherwise a look now and then catches seeks and new settings.
    val moving = vm.playing && vm.danmakuArrived >= 0
    LaunchedEffect(field, moving) {
        while (true) {
            withFrameMillis { frame = it }
            if (!moving) delay(IDLE_FRAME_MS)
        }
    }

    // Faded as one layer: text and its outline drawn faded one by one show the outline through.
    Canvas(modifier.graphicsLayer { alpha = settings.opacity }) {
        @Suppress("UNUSED_EXPRESSION")
        frame // Draw again on every frame.
        val now = vm.player.currentPosition
        val font = (size.height * settings.size).coerceIn(minFont, maxFont)
        val scrollMs = (settings.seconds * 1000 * vm.speed).toLong()
        val wanted = DanmakuGeometry(size.width, size.height, font, settings, scrollMs)
        if (wanted != drawn.geometry) {
            drawn.style = TextStyle(fontSize = with(density) { font.toSp() }, fontWeight = FontWeight.SemiBold)
            field.layout(wanted)
            drawn.geometry = wanted
        }
        // A window that came in covering time already played: put back what should show by now.
        if (vm.danmakuArrived != drawn.arrived) {
            if (vm.danmakuArrived in 0..now) field.refill()
            drawn.arrived = vm.danmakuArrived
        }
        val outline = Stroke(width = (font / 12).coerceAtLeast(1.5f), join = StrokeJoin.Round)
        for (placed in field.advance(now, vm::danmakuBetween)) {
            val comment = placed.shown.comment
            val at = Offset(placed.x, placed.y)
            drawText(placed.shown.text, color = edgeOf(comment), topLeft = at, drawStyle = outline)
            // The layout keeps the last draw style: without Fill the text would be outlined twice, hollow.
            drawText(placed.shown.text, color = Color(0xFF000000 or comment.color.toLong()), topLeft = at, drawStyle = Fill)
        }
    }
}

private const val IDLE_FRAME_MS = 250L

/** A light outline around dark text, a dark one around the rest. */
private fun edgeOf(comment: DanmakuComment): Color {
    val c = comment.color
    val luma = ((c shr 16) and 0xFF) * 0.299f + ((c shr 8) and 0xFF) * 0.587f + (c and 0xFF) * 0.114f
    return if (luma < 60) Color.White else Color.Black
}

private class Drawn {
    var geometry: DanmakuGeometry? = null
    var style = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    var arrived = -1L
}
