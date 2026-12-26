package app.meridian.client.ui.player

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.os.BatteryManager
import android.text.format.DateFormat
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.ui.compose.state.rememberPlayPauseButtonState
import androidx.media3.ui.compose.state.rememberProgressStateWithTickInterval
import app.meridian.client.R
import app.meridian.client.ui.common.Icon
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonColors
import ui.feice.mochi.basic.MochiButtonDefaults
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.basic.Text
import ui.feice.mochi.theme.MochiTheme

/**
 * Takes the focus while [whenever] holds and keys are in use. With a remote there is nothing to aim
 * with, and keys reach the player only through whatever is focused, so something always has to be.
 */
@Composable
internal fun Modifier.takesFocus(whenever: Boolean = true): Modifier {
    val focus = remember { FocusRequester() }
    val mode = LocalInputModeManager.current.inputMode
    LaunchedEffect(whenever, mode) { if (whenever && mode == InputMode.Keyboard) focus.requestFocus() }
    return focusRequester(focus)
}

/** Buttons of the player that reach beyond playback itself. */
internal class PlayerActions(
    val close: () -> Unit,
    val open: (Panel) -> Unit,
    val nextFit: () -> Unit,
    val rotate: () -> Unit,
    /** `null` where the system has no small window. */
    val pip: (() -> Unit)?,
    val lock: () -> Unit,
)

/**
 * Everything over the picture while the controls are [shown], edges first so that the middle stays
 * free; [onScrub] tells when the seek bar is held.
 */
@Composable
internal fun PlayerControls(vm: PlayerViewModel, shown: Boolean, actions: PlayerActions, onScrub: (Boolean) -> Unit) {
    val player = vm.player
    Box(
        Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = 0.7f),
                    0.3f to Color.Transparent,
                    0.55f to Color.Transparent,
                    1f to Color.Black.copy(alpha = 0.8f),
                ),
            )
            .safeDrawingPadding(),
    ) {
        Column(Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
            StatusLine(vm)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = ButtonGap, verticalAlignment = Alignment.CenterVertically) {
                PlainButton(R.drawable.ic_close, "关闭", onClick = actions.close)
                PlainButton(R.drawable.ic_aspect_ratio, "画面比例", onClick = actions.nextFit)
                PlainButton(R.drawable.ic_rotate, "旋转", onClick = actions.rotate)
                Spacer(Modifier.weight(1f))
                if (vm.tiers.isNotEmpty()) {
                    PillButton(qualityLabel(vm.quality), enabled = !vm.switching) { actions.open(Panel.Quality) }
                }
                actions.pip?.let { PlainButton(R.drawable.ic_pip, "画中画", onClick = it) }
                PillButton(speedLabel(vm.speed), R.drawable.ic_speed) { actions.open(Panel.Speed) }
            }
        }

        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 16.dp)) {
            Row(horizontalArrangement = ButtonGap, verticalAlignment = Alignment.CenterVertically) {
                PlainButton(R.drawable.ic_info, "播放信息") { actions.open(Panel.Info) }
                Spacer(Modifier.weight(1f))
                PlainButton(R.drawable.ic_audio, "音轨") { actions.open(Panel.Audio) }
                PlainButton(R.drawable.ic_subtitles, "字幕") { actions.open(Panel.Subtitles) }
                if (vm.danmakuStatus != "disabled") {
                    PlainButton(R.drawable.ic_danmaku, "弹幕", faded = !vm.danmakuSettings.visible) { actions.open(Panel.Danmaku) }
                }
                PlainButton(R.drawable.ic_more_horiz, "更多") { actions.open(Panel.More) }
            }
            Timeline(vm, onScrub)
            Box(Modifier.fillMaxWidth().height(BottomRow)) {
                PlainButton(R.drawable.ic_lock_open, "锁定", Modifier.align(Alignment.CenterStart), onClick = actions.lock)
                Row(
                    Modifier.align(Alignment.Center),
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val series = vm.episodes.size > 1
                    val play = rememberPlayPauseButtonState(player)
                    if (series) {
                        PlainButton(R.drawable.ic_skip_previous, "上一集", enabled = vm.previous != null && !vm.switching) {
                            vm.previous?.let(vm::playEpisode)
                        }
                    }
                    PlainButton(
                        if (play.showPlay) R.drawable.ic_play else R.drawable.ic_pause,
                        if (play.showPlay) "播放" else "暂停",
                        Modifier.takesFocus(shown),
                        iconSize = 40.dp,
                        enabled = play.isEnabled,
                        onClick = play::onClick,
                    )
                    if (series) {
                        PlainButton(R.drawable.ic_skip_next, "下一集", enabled = vm.next != null && !vm.switching) { vm.playNext() }
                    }
                }
                if (vm.episodes.size > 1) {
                    PlainButton(R.drawable.ic_list, "选集", Modifier.align(Alignment.CenterEnd)) { actions.open(Panel.Episodes) }
                }
            }
        }
    }
}

/** All there is over a locked picture; sits where the lock was closed. */
@Composable
internal fun BoxScope.Unlock(onClick: () -> Unit) {
    Box(
        Modifier.align(Alignment.BottomStart).safeDrawingPadding().padding(horizontal = 16.dp).height(BottomRow),
        contentAlignment = Alignment.Center,
    ) {
        PlainButton(R.drawable.ic_lock, "解锁", Modifier.takesFocus(), onClick = onClick)
    }
}

/** The status bar is hidden, so the time and battery show here, with how fast the film comes in. */
@Composable
private fun StatusLine(vm: PlayerViewModel) {
    val context = LocalContext.current
    val status by produceState(DeviceStatus.of(context)) {
        while (true) {
            delay(STATUS_MS)
            value = DeviceStatus.of(context)
        }
    }
    // No room for the speed next to the title.
    val upright = LocalConfiguration.current.orientation == Configuration.ORIENTATION_PORTRAIT
    val style = MochiTheme.textStyles.labelLarge.copy(fontFeatureSettings = "tnum")
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(status.time, style = style, maxLines = 1)
            if (!upright && vm.bytesPerSecond > 0) Text(speedOf(vm.bytesPerSecond), style = style, maxLines = 1)
        }
        Text(
            listOfNotNull(vm.title, vm.subtitle?.takeIf { it.isNotBlank() }).joinToString("  "),
            style = MochiTheme.textStyles.titleSmall.copy(textAlign = TextAlign.Center),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(2f),
        )
        Text(
            status.battery?.let { "$it%" }.orEmpty(),
            style = style.copy(textAlign = TextAlign.End),
            maxLines = 1,
            modifier = Modifier.weight(1f),
        )
    }
}

private class DeviceStatus(val time: String, val battery: Int?) {
    companion object {
        fun of(context: Context): DeviceStatus {
            // Sticky: answers at once with the last known state.
            val battery = ContextCompat.registerReceiver(
                context, null, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, 0) ?: 0
            val level = battery?.takeIf { scale > 0 && it.getBooleanExtra(BatteryManager.EXTRA_PRESENT, false) }
                ?.let { it.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / scale }
            return DeviceStatus(DateFormat.getTimeFormat(context).format(Date()), level)
        }
    }
}

/** `6.7 MB/s`, `320 KB/s`. */
internal fun speedOf(bytes: Long): String =
    if (bytes >= 1_000_000) "%.1f MB/s".format(Locale.ROOT, bytes / 1e6) else "${bytes / 1000} KB/s"

/** The times on both sides of the seek bar; while it is held they follow the finger. */
@Composable
private fun Timeline(vm: PlayerViewModel, onScrub: (Boolean) -> Unit) {
    val player = vm.player
    val progress = rememberProgressStateWithTickInterval(player, TICK_MS)
    var held by remember { mutableStateOf<Long?>(null) }
    val duration = progress.durationMs.takeIf { it != C.TIME_UNSET } ?: 0L
    val position = held ?: progress.currentPositionMs
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Time(clock(position))
        SeekBar(
            position = position,
            buffered = progress.bufferedPositionMs,
            duration = duration,
            onHold = {
                held = it
                onScrub(it != null)
            },
            onSeek = player::seekTo,
            onStep = { if (it < 0) player.seekBack() else player.seekForward() },
            modifier = Modifier.weight(1f),
        )
        Time(if (vm.options.showRemaining) "−" + clock((duration - position).coerceAtLeast(0L)) else clock(duration))
    }
}

@Composable
private fun Time(text: String) =
    Text(text, style = MochiTheme.textStyles.labelLarge.copy(fontFeatureSettings = "tnum"), maxLines = 1)

/** Played, buffered and the rest; jumps to where it is touched and seeks when let go. */
@Composable
private fun SeekBar(
    position: Long,
    buffered: Long,
    duration: Long,
    onHold: (Long?) -> Unit,
    onSeek: (Long) -> Unit,
    onStep: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    var pressed by remember { mutableStateOf(false) }
    val thickness by animateDpAsState(if (pressed) 10.dp else 5.dp)
    Canvas(
        modifier
            .height(44.dp)
            .semantics {
                progressBarRangeInfo = ProgressBarRangeInfo(position.toFloat(), 0f..duration.toFloat().coerceAtLeast(1f))
                setProgress {
                    onSeek(it.toLong())
                    true
                }
            }
            .keySteps(onStep)
            .pointerInput(duration) {
                if (duration <= 0L) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown()
                    var target = 0L
                    fun follow(change: PointerInputChange) {
                        change.consume()
                        target = (duration * (change.position.x / size.width).coerceIn(0f, 1f)).toLong()
                        onHold(target)
                    }
                    try {
                        pressed = true
                        follow(down)
                        if (drag(down.id, ::follow)) onSeek(target)
                    } finally {
                        pressed = false
                        onHold(null)
                    }
                }
            },
    ) {
        val height = thickness.toPx()
        fun track(until: Long, color: Color) {
            val share = if (duration > 0L) (until.toFloat() / duration).coerceIn(0f, 1f) else 0f
            drawRect(color, Offset(0f, center.y - height / 2), Size(size.width * share, height))
        }
        val bar = Path().apply {
            addRoundRect(RoundRect(Rect(Offset(0f, center.y - height / 2), Size(size.width, height)), CornerRadius(height / 2)))
        }
        clipPath(bar) {
            drawRect(Color.White.copy(alpha = 0.24f))
            track(buffered, Color.White.copy(alpha = 0.26f))
            track(position, Color.White)
        }
    }
}

/**
 * Buttons over the picture are veils of white. Real glass cannot be had here: the picture is a
 * SurfaceView, whose pixels never pass through Compose.
 */
@Composable
internal fun overPicture(): MochiButtonColors =
    MochiButtonDefaults.colors(MochiButtonStyle.Tonal).copy(container = Color.White.copy(alpha = 0.16f), content = Color.White)

/** An icon alone: what lies under it is shaded by the gradient at the edges. */
@Composable
private fun PlainButton(
    @DrawableRes icon: Int,
    label: String,
    modifier: Modifier = Modifier,
    iconSize: Dp = 26.dp,
    enabled: Boolean = true,
    faded: Boolean = false,
    onClick: () -> Unit,
) {
    MochiIconButton(onClick, modifier, enabled = enabled, colors = overPicture().copy(container = Color.Transparent), size = 48.dp) {
        Icon(
            painterResource(icon),
            contentDescription = label,
            tint = if (faded || !enabled) Color.White.copy(alpha = 0.5f) else Color.White,
            modifier = Modifier.size(iconSize),
        )
    }
}

@Composable
private fun PillButton(label: String, @DrawableRes icon: Int? = null, enabled: Boolean = true, onClick: () -> Unit) {
    MochiButton(
        onClick,
        enabled = enabled,
        colors = overPicture(),
        minHeight = 36.dp,
        contentPadding = PaddingValues(horizontal = 12.dp),
    ) {
        icon?.let {
            Icon(painterResource(it), contentDescription = null, modifier = Modifier.size(22.dp))
        }
        Text(label, maxLines = 1)
    }
}

internal fun qualityLabel(quality: Quality) = when (quality) {
    Quality.Original -> "原始"
    is Quality.Converted -> quality.tier.label
}

private const val TICK_MS = 500L
private const val STATUS_MS = 10_000L
private val ButtonGap = Arrangement.spacedBy(8.dp)
private val BottomRow = 56.dp
