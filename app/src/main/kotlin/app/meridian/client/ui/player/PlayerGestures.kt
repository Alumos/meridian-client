package app.meridian.client.ui.player

import android.app.Activity
import android.content.SharedPreferences
import android.media.AudioManager
import android.provider.Settings
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import app.meridian.client.api.formatClock
import kotlin.math.abs
import kotlin.math.roundToInt

/** Which touch gestures the player answers to; [holdSpeed] 0 turns the long press off. */
data class GestureSettings(
    val seek: Boolean = true,
    val brightness: Boolean = true,
    val volume: Boolean = true,
    val holdSpeed: Float = 2f,
    /** A double tap near either side seeks; without it the whole screen pauses and plays. */
    val doubleTapSeek: Boolean = true,
    val haptics: Boolean = true,
) {
    fun save(prefs: SharedPreferences) = prefs.edit {
        putBoolean(SEEK, seek)
        putBoolean(BRIGHTNESS, brightness)
        putBoolean(VOLUME, volume)
        putFloat(HOLD_SPEED, holdSpeed)
        putBoolean(DOUBLE_TAP_SEEK, doubleTapSeek)
        putBoolean(HAPTICS, haptics)
    }

    companion object {
        private const val SEEK = "gesture_seek"
        private const val BRIGHTNESS = "gesture_brightness"
        private const val VOLUME = "gesture_volume"
        private const val HOLD_SPEED = "gesture_hold_speed"
        private const val DOUBLE_TAP_SEEK = "gesture_double_tap_seek"
        private const val HAPTICS = "gesture_haptics"
        val HOLD_SPEEDS = listOf(1.5f, 2f, 3f, 0f)

        fun read(prefs: SharedPreferences) = GestureSettings(
            seek = prefs.getBoolean(SEEK, true),
            brightness = prefs.getBoolean(BRIGHTNESS, true),
            volume = prefs.getBoolean(VOLUME, true),
            holdSpeed = prefs.getFloat(HOLD_SPEED, 2f).takeIf { it in HOLD_SPEEDS } ?: 2f,
            doubleTapSeek = prefs.getBoolean(DOUBLE_TAP_SEEK, true),
            haptics = prefs.getBoolean(HAPTICS, true),
        )
    }
}

internal enum class DragKind { Seek, Brightness, Volume, Pan }

/** A full-width swipe covers this much of the film. */
private const val SWIPE_SPAN_MS = 120_000L

/** What a one-finger drag from [startX] does, once it has moved by [dx] and [dy]; null for nothing. */
internal fun dragKind(startX: Float, width: Float, dx: Float, dy: Float, enlarged: Boolean, settings: GestureSettings): DragKind? = when {
    enlarged -> DragKind.Pan
    abs(dx) > abs(dy) -> DragKind.Seek.takeIf { settings.seek }
    startX < width / 2 -> DragKind.Brightness.takeIf { settings.brightness }
    else -> DragKind.Volume.takeIf { settings.volume }
}

/** Where a sideways swipe of [dx] lands, from [positionMs] in a film of [durationMs]. */
internal fun swipeTarget(positionMs: Long, durationMs: Long, dx: Float, width: Float): Long =
    (positionMs + (dx / width * SWIPE_SPAN_MS).toLong()).coerceIn(0L, durationMs.coerceAtLeast(0L))

internal interface GestureHandler {
    fun tap()
    fun doubleTap(x: Float)

    /** False when there is nothing to speed up. */
    fun holdStart(): Boolean
    fun holdEnd()

    /** Decides what the drag does; null ignores it. */
    fun dragStart(start: Offset, moved: Offset): DragKind?
    fun drag(kind: DragKind, change: Offset, total: Offset)
    fun dragEnd(kind: DragKind, completed: Boolean)
    fun transform(pan: Offset, zoom: Float)
}

private sealed interface Start {
    data object Tap : Start
    data object Cancelled : Start
    data object Transform : Start
    data class Drag(val moved: Offset) : Start
}

/**
 * One detector for every player gesture, so that a swipe never also counts as a tap and a second
 * finger always wins. Swipes that begin at the very edge are left to the system.
 */
internal suspend fun PointerInputScope.detectPlayerGestures(handler: GestureHandler) {
    val edge = 24.dp.toPx()
    awaitEachGesture {
        val down = awaitFirstDown()
        down.consume()
        when (val start = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) { awaitStart(down) }) {
            null -> if (handler.holdStart()) {
                try {
                    awaitRelease()
                } finally {
                    handler.holdEnd()
                }
            } else {
                awaitRelease()
            }
            Start.Tap -> {
                val again = withTimeoutOrNull(viewConfiguration.doubleTapTimeoutMillis) { awaitFirstDown() }
                if (again == null) {
                    handler.tap()
                } else {
                    again.consume()
                    awaitRelease()
                    handler.doubleTap(again.position.x)
                }
            }
            Start.Transform -> transform(handler)
            is Start.Drag -> {
                val at = down.position
                val inside = at.x in edge..(size.width - edge) && at.y in edge..(size.height - edge)
                val kind = if (inside) handler.dragStart(at, start.moved) else null
                if (kind == null) awaitRelease() else drag(handler, kind)
            }
            Start.Cancelled -> Unit
        }
    }
}

private suspend fun AwaitPointerEventScope.awaitStart(down: PointerInputChange): Start {
    while (true) {
        val event = awaitPointerEvent()
        if (event.changes.any { it.isConsumed }) return Start.Cancelled
        if (event.changes.count { it.pressed } > 1) return Start.Transform
        val change = event.changes.firstOrNull { it.id == down.id } ?: return Start.Cancelled
        if (!change.pressed) {
            change.consume()
            return Start.Tap
        }
        val moved = change.position - down.position
        if (moved.getDistance() > viewConfiguration.touchSlop) return Start.Drag(moved)
    }
}

private suspend fun AwaitPointerEventScope.awaitRelease() {
    do {
        val event = awaitPointerEvent()
        event.changes.forEach { it.consume() }
    } while (event.changes.any { it.pressed })
}

/** Counts from here, past the slop, so nothing jumps as the drag is recognised. */
private suspend fun AwaitPointerEventScope.drag(handler: GestureHandler, kind: DragKind) {
    var total = Offset.Zero
    var completed = false
    try {
        while (true) {
            val event = awaitPointerEvent()
            val pressed = event.changes.filter { it.pressed }
            if (pressed.size > 1) break
            val change = pressed.firstOrNull()
            if (change == null) {
                completed = true
                event.changes.forEach { it.consume() }
                break
            }
            val moved = change.positionChange()
            total += moved
            change.consume()
            handler.drag(kind, moved, total)
        }
    } finally {
        handler.dragEnd(kind, completed)
    }
    // A second finger dropped the drag; it now scales the picture.
    if (!completed) transform(handler)
}

private suspend fun AwaitPointerEventScope.transform(handler: GestureHandler) {
    while (true) {
        val event = awaitPointerEvent()
        if (event.changes.none { it.pressed }) return
        if (event.calculateCentroidSize() > 0f) handler.transform(event.calculatePan(), event.calculateZoom())
        event.changes.forEach { it.consume() }
    }
}

/** The window's own brightness, which the system drops again when the player closes. */
internal fun Activity.brightness(): Float =
    window.attributes.screenBrightness.takeIf { it >= 0f }
        ?: (Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128) / 255f).coerceIn(0f, 1f)

internal fun Activity.setBrightness(value: Float) {
    window.attributes = window.attributes.apply { screenBrightness = value.coerceIn(0.01f, 1f) }
}

internal fun AudioManager.mediaVolume(): Float =
    getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / getStreamMaxVolume(AudioManager.STREAM_MUSIC)

internal fun AudioManager.setMediaVolume(value: Float) {
    val steps = (value * getStreamMaxVolume(AudioManager.STREAM_MUSIC)).roundToInt()
    if (steps != getStreamVolume(AudioManager.STREAM_MUSIC)) setStreamVolume(AudioManager.STREAM_MUSIC, steps, 0)
}

/** What the gesture under way is doing, shown at the top of the picture. */
internal sealed interface GestureHint {
    data class Seek(val targetMs: Long, val fromMs: Long, val durationMs: Long) : GestureHint
    data class Level(@param:DrawableRes val icon: Int, val value: Float) : GestureHint
    data class Label(@param:DrawableRes val icon: Int, val text: String) : GestureHint
}

private fun clock(ms: Long): String = formatClock(ms.toInt()).ifEmpty { "0:00" }

@Composable
internal fun GestureHintPill(hint: GestureHint, modifier: Modifier) {
    Row(
        modifier.background(Color.Black.copy(alpha = 0.6f), CircleShape).padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when (hint) {
            is GestureHint.Seek -> {
                val delta = hint.targetMs - hint.fromMs
                Text(
                    "${clock(hint.targetMs)} / ${clock(hint.durationMs)}",
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    (if (delta < 0) "−" else "+") + clock(abs(delta)),
                    color = Color.White.copy(alpha = 0.7f),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            is GestureHint.Level -> {
                Icon(painterResource(hint.icon), contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
                LinearProgressIndicator(progress = { hint.value }, modifier = Modifier.width(140.dp), drawStopIndicator = {})
            }
            is GestureHint.Label -> {
                Icon(painterResource(hint.icon), contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
                Text(hint.text, color = Color.White, style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}
