package app.meridian.client.ui.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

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
        TextButton(onClick = { onChange(SubtitleStyle()) }, modifier = Modifier.padding(horizontal = 12.dp)) {
            Text("恢复默认")
        }
    }
}

@Composable
internal fun DanmakuControls(settings: DanmakuSettings, onChange: (DanmakuSettings) -> Unit, note: String? = null) {
    val set = onChange
    SwitchRow("弹幕", settings.visible) { set(settings.copy(visible = it)) }
    note?.let {
        Text(
            it,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
        )
    }
    if (!settings.visible) return
    Row(Modifier.padding(horizontal = 24.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(settings.scroll, onClick = { set(settings.copy(scroll = !settings.scroll)) }, label = { Text("滚动") })
        FilterChip(settings.atTop, onClick = { set(settings.copy(atTop = !settings.atTop)) }, label = { Text("顶部") })
        FilterChip(settings.atBottom, onClick = { set(settings.copy(atBottom = !settings.atBottom)) }, label = { Text("底部") })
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
    SwitchRow("防重叠", settings.antiOverlap) { set(settings.copy(antiOverlap = it)) }
    if (settings.copy(visible = true) != DanmakuSettings()) {
        TextButton(onClick = { set(DanmakuSettings()) }, modifier = Modifier.padding(horizontal = 12.dp)) {
            Text("恢复默认")
        }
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
    Column(Modifier.padding(horizontal = 24.dp, vertical = 2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Text(shown, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val state = remember(range) { SliderState(value.coerceIn(range), 0, range) }
        // Follows the setting when it changes elsewhere, as when the defaults are put back.
        SideEffect { if (state.value != value.coerceIn(range)) state.value = value.coerceIn(range) }
        Slider(
            state,
            onValueChange = {
                state.value = it
                onChange(it)
            },
        )
    }
}

@Composable
internal fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(
        trailingContent = { Switch(checked = checked, onCheckedChange = null) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.toggleable(value = checked, onValueChange = onChange),
    ) {
        Text(label)
    }
}

private fun times(value: Float) = "%.1f×".format(value)

private fun percent(value: Float, signed: Boolean = false): String {
    val n = (value * 100).roundToInt()
    return if (signed && n > 0) "+$n%" else "$n%"
}
