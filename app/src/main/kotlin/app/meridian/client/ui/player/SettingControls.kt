package app.meridian.client.ui.player

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.MochiSlider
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
        MochiChip("滚动", settings.scroll, onClick = { set(settings.copy(scroll = !settings.scroll)) })
        MochiChip("顶部", settings.atTop, onClick = { set(settings.copy(atTop = !settings.atTop)) })
        MochiChip("底部", settings.atBottom, onClick = { set(settings.copy(atBottom = !settings.atBottom)) })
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
    onChange: (Float) -> Unit,
) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MochiTheme.textStyles.bodyMedium, modifier = Modifier.weight(1f))
            Text(shown, style = MochiTheme.textStyles.bodySmall, color = MochiTheme.colorScheme.onSurfaceVariant)
        }
        val step = (range.endInclusive - range.start) / KEY_STEPS
        MochiSlider(
            value.coerceIn(range),
            onChange,
            valueRange = range,
            modifier = Modifier.keySteps { onChange((value + it * step).coerceIn(range)) },
        )
    }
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
