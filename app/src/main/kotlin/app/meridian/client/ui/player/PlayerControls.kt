package app.meridian.client.ui.player

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.media3.common.C
import androidx.media3.ui.compose.state.rememberPlayPauseButtonState
import androidx.media3.ui.compose.state.rememberProgressStateWithTickInterval
import androidx.media3.ui.compose.state.rememberSeekBackButtonState
import androidx.media3.ui.compose.state.rememberSeekForwardButtonState
import app.meridian.client.R
import app.meridian.client.ui.common.Icon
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

/** Everything over the picture while the controls are [shown]; [onScrub] tells when the seek bar is held. */
@Composable
internal fun PlayerControls(
    vm: PlayerViewModel,
    shown: Boolean,
    onBack: () -> Unit,
    onPanel: (Panel) -> Unit,
    onScrub: (Boolean) -> Unit,
) {
    val player = vm.player
    Box(
        Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = 0.7f),
                    0.25f to Color.Transparent,
                    0.6f to Color.Transparent,
                    1f to Color.Black.copy(alpha = 0.8f),
                ),
            )
            .safeDrawingPadding(),
    ) {
        Row(
            Modifier.align(Alignment.TopStart).fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RoundButton(R.drawable.ic_arrow_back, "返回", onClick = onBack)
            Column(Modifier.weight(1f)) {
                Text(vm.title, style = MochiTheme.textStyles.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                vm.subtitle?.takeIf { it.isNotBlank() }?.let {
                    Text(
                        it,
                        color = Color.White.copy(alpha = 0.75f),
                        style = MochiTheme.textStyles.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (vm.tiers.isNotEmpty()) {
                PillButton(qualityLabel(vm.quality), enabled = !vm.switching) { onPanel(Panel.Quality) }
            }
        }

        Row(
            Modifier.align(Alignment.Center),
            horizontalArrangement = Arrangement.spacedBy(32.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // No gradient lies under these, so they bring their own shade.
            val shade = overPicture().copy(container = Color.Black.copy(alpha = 0.45f))
            val back = rememberSeekBackButtonState(player)
            val play = rememberPlayPauseButtonState(player)
            val forward = rememberSeekForwardButtonState(player)
            RoundButton(R.drawable.ic_fast_rewind, "快退", size = 52.dp, colors = shade, enabled = back.isEnabled, onClick = back::onClick)
            RoundButton(
                if (play.showPlay) R.drawable.ic_play else R.drawable.ic_pause,
                if (play.showPlay) "播放" else "暂停",
                size = 72.dp,
                colors = shade,
                enabled = play.isEnabled,
                modifier = Modifier.takesFocus(shown),
                onClick = play::onClick,
            )
            RoundButton(R.drawable.ic_fast_forward, "快进", size = 52.dp, colors = shade, enabled = forward.isEnabled, onClick = forward::onClick)
        }

        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Timeline(vm, onScrub)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                PillButton(speedLabel(vm.speed), R.drawable.ic_speed) { onPanel(Panel.Speed) }
                if (vm.audioChoices.size > 1 || vm.textChoices.isNotEmpty()) {
                    RoundButton(R.drawable.ic_subtitles, "音轨和字幕") { onPanel(Panel.Tracks) }
                }
                RoundButton(R.drawable.ic_aspect_ratio, "画面") { onPanel(Panel.Picture) }
                if (vm.danmakuStatus != "disabled") {
                    RoundButton(R.drawable.ic_danmaku, "弹幕", faded = !vm.danmakuSettings.visible) { onPanel(Panel.Danmaku) }
                }
                Spacer(Modifier.weight(1f))
                if (vm.next != null) {
                    PillButton("下一集", R.drawable.ic_skip_next, enabled = !vm.switching) { vm.playNext() }
                }
            }
        }
    }
}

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

@Composable
private fun RoundButton(
    @DrawableRes icon: Int,
    label: String,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    enabled: Boolean = true,
    faded: Boolean = false,
    colors: MochiButtonColors = overPicture(),
    onClick: () -> Unit,
) {
    MochiIconButton(onClick, modifier, enabled = enabled, colors = colors, size = size) {
        Icon(
            painterResource(icon),
            contentDescription = label,
            tint = if (faded) Color.White.copy(alpha = 0.5f) else Color.White,
            modifier = Modifier.size(size * 0.5f),
        )
    }
}

@Composable
private fun PillButton(label: String, @DrawableRes icon: Int? = null, enabled: Boolean = true, onClick: () -> Unit) {
    MochiButton(
        onClick,
        enabled = enabled,
        colors = overPicture(),
        minHeight = 44.dp,
        contentPadding = PaddingValues(horizontal = 16.dp),
    ) {
        icon?.let {
            Icon(painterResource(it), contentDescription = null, modifier = Modifier.size(22.dp))
        }
        Text(label, maxLines = 1)
    }
}

private fun qualityLabel(quality: Quality) = when (quality) {
    Quality.Original -> "原始"
    is Quality.Converted -> quality.tier.label
}

private const val TICK_MS = 500L
