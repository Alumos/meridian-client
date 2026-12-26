package app.meridian.client.ui.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.dp
import app.meridian.client.ui.common.Chip
import kotlin.math.abs
import kotlin.math.roundToInt
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiSwitch
import ui.feice.mochi.basic.Text
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.shape.mochiFocusRing
import ui.feice.mochi.theme.MochiTheme

/* Settings shared by the player's side panel and the settings pages. */

@Composable
internal fun SubtitleStyleControls(style: SubtitleStyle, onChange: (SubtitleStyle) -> Unit) {
    SliderRow("大小", style.scale, SubtitleStyle.SCALES, times(style.scale)) { onChange(style.copy(scale = it)) }
    SliderRow("副字幕大小", style.secondaryScale, SubtitleStyle.SCALES, times(style.secondaryScale)) {
        onChange(style.copy(secondaryScale = it))
    }
    SliderRow("上下", style.lift, SubtitleStyle.LIFTS, percent(style.lift)) { onChange(style.copy(lift = it)) }
    SliderRow("左右", style.shift, SubtitleStyle.SHIFTS, percent(style.shift, signed = true)) {
        onChange(style.copy(shift = it))
    }
    if (style != SubtitleStyle()) {
        Defaults { onChange(SubtitleStyle()) }
    }
}

@Composable
internal fun DanmakuControls(settings: DanmakuSettings, onChange: (DanmakuSettings) -> Unit, note: String? = null) {
    val set = onChange
    Toggle("弹幕", settings.visible) { set(settings.copy(visible = it)) }
    note?.let {
        Text(
            it,
            style = MochiTheme.textStyles.bodySmall,
            color = MochiTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )
    }
    if (!settings.visible) return
    Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Chip("滚动", settings.scroll, onClick = { set(settings.copy(scroll = !settings.scroll)) })
        Chip("顶部", settings.atTop, onClick = { set(settings.copy(atTop = !settings.atTop)) })
        Chip("底部", settings.atBottom, onClick = { set(settings.copy(atBottom = !settings.atBottom)) })
    }
    SliderRow("不透明度", settings.opacity, DanmakuSettings.OPACITIES, percent(settings.opacity)) { set(settings.copy(opacity = it)) }
    SliderRow("字号", settings.size, DanmakuSettings.SIZES, percent(settings.size / DanmakuSettings().size)) {
        set(settings.copy(size = it))
    }
    // Shorter crossing time is faster, so the slider runs the other way.
    SliderRow(
        "速度",
        DanmakuSettings.SECONDS.endInclusive + DanmakuSettings.SECONDS.start - settings.seconds,
        DanmakuSettings.SECONDS,
        "%.1f 秒".format(settings.seconds),
    ) { set(settings.copy(seconds = DanmakuSettings.SECONDS.endInclusive + DanmakuSettings.SECONDS.start - it)) }
    SliderRow("顶部留白", settings.top, DanmakuSettings.TOPS, percent(settings.top)) { set(settings.copy(top = it)) }
    SliderRow("显示区域", settings.area, DanmakuSettings.AREAS, percent(settings.area)) { set(settings.copy(area = it)) }
    Toggle("防重叠", settings.antiOverlap) { set(settings.copy(antiOverlap = it)) }
    if (settings.copy(visible = true) != DanmakuSettings()) {
        Defaults { set(DanmakuSettings()) }
    }
}

@Composable
private fun SliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    shown: String,
    keySteps: Int = KEY_STEPS,
    onChange: (Float) -> Unit,
) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MochiTheme.textStyles.bodyMedium, modifier = Modifier.weight(1f))
            Text(shown, style = MochiTheme.textStyles.bodySmall, color = MochiTheme.colorScheme.onSurfaceVariant)
        }
        val step = (range.endInclusive - range.start) / keySteps
        Slider(value.coerceIn(range), range, onChange, Modifier.keySteps { onChange((value + it * step).coerceIn(range)) })
    }
}

/**
 * Goes to where it is tapped and follows sideways drags. An upward or downward one scrolls the list
 * it is in and leaves the value alone, which the library's slider does not.
 */
@Composable
private fun Slider(value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit, modifier: Modifier) {
    val change by rememberUpdatedState(onChange)
    val filled = MochiTheme.colorScheme.primary
    val track = MochiTheme.colorScheme.onSurface.copy(alpha = 0.16f)
    val length = range.endInclusive - range.start
    fun PointerInputScope.follow(x: Float) {
        val inset = ThumbRadius.toPx()
        change(range.start + length * ((x - inset) / (size.width - 2 * inset)).coerceIn(0f, 1f))
    }
    Canvas(
        modifier
            .fillMaxWidth()
            .height(40.dp)
            .semantics {
                progressBarRangeInfo = ProgressBarRangeInfo(value, range)
                setProgress {
                    change(it.coerceIn(range))
                    true
                }
            }
            .pointerInput(range) { detectTapGestures { follow(it.x) } }
            .pointerInput(range) {
                detectHorizontalDragGestures { drag, _ ->
                    drag.consume()
                    follow(drag.position.x)
                }
            },
    ) {
        val inset = ThumbRadius.toPx()
        val thumb = Offset(inset + (size.width - 2 * inset) * (value - range.start) / length, center.y)
        val from = Offset(inset, center.y)
        drawLine(track, from, Offset(size.width - inset, center.y), 6.dp.toPx(), StrokeCap.Round)
        drawLine(filled, from, thumb, 6.dp.toPx(), StrokeCap.Round)
        drawCircle(Color.White, inset, thumb)
    }
}

/** Moves [label] against the picture, to a twentieth of a second. */
@Composable
internal fun DelayControl(label: String, seconds: Float, onChange: (Float) -> Unit) {
    val shown = when {
        seconds > 0 -> "延后 %.2f 秒"
        seconds < 0 -> "提前 %.2f 秒"
        else -> "0 秒"
    }.format(abs(seconds))
    SliderRow(label, seconds, -MAX_DELAY..MAX_DELAY, shown, keySteps = (MAX_DELAY * 20).toInt()) { onChange((it * 20).roundToInt() / 20f) }
    if (seconds != 0f) Defaults { onChange(0f) }
}

/** Lets the arrow keys of a remote move what fingers drag: -1 for left, 1 for right. */
internal fun Modifier.keySteps(onStep: (Int) -> Unit): Modifier = this
    .mochiFocusRing()
    .onKeyEvent { event ->
        val step = when (event.key) {
            Key.DirectionLeft -> -1
            Key.DirectionRight -> 1
            else -> return@onKeyEvent false
        }
        if (event.type == KeyEventType.KeyDown) onStep(step)
        true
    }
    .focusable()

/** Free-form controls, such as sliders, on a card like those holding rows. */
@Composable
internal fun Card(header: String? = null, content: @Composable ColumnScope.() -> Unit) {
    MochiListSection(header = header) { Column(Modifier.padding(vertical = 8.dp), content = content) }
}

@Composable
internal fun Toggle(title: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    MochiListRow(title, onClick = { onChange(!checked) }, trailing = { MochiSwitch(checked, onCheckedChange = onChange) })
}

@Composable
private fun Defaults(onClick: () -> Unit) {
    MochiButton(onClick, style = MochiButtonStyle.Text) { Text("恢复默认") }
}

private fun times(value: Float) = "%.1f×".format(value)

private fun percent(value: Float, signed: Boolean = false): String {
    val n = (value * 100).roundToInt()
    return if (signed && n > 0) "+$n%" else "$n%"
}

private const val KEY_STEPS = 20
private const val MAX_DELAY = 5f
private val ThumbRadius = 10.dp
