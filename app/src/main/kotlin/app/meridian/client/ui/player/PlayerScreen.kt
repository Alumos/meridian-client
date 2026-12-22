package app.meridian.client.ui.player

import android.media.AudioManager
import android.view.accessibility.CaptioningManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.media3.common.C
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.SubtitleView
import androidx.media3.ui.compose.ContentFrame
import androidx.media3.ui.compose.material3.buttons.PlayPauseButton
import androidx.media3.ui.compose.material3.buttons.SeekBackButton
import androidx.media3.ui.compose.material3.buttons.SeekForwardButton
import androidx.media3.ui.compose.material3.indicator.DurationText
import androidx.media3.ui.compose.material3.indicator.RemainingDurationText
import androidx.media3.ui.compose.material3.indicator.PositionText
import androidx.media3.ui.compose.material3.indicator.ProgressSlider
import app.meridian.client.R
import app.meridian.client.api.Tier
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class Sheet { Quality, Tracks, Speed, Picture, Danmaku }

/** [inPip] shows the picture alone, for the small window. */
@Composable
fun PlayerScreen(vm: PlayerViewModel, inPip: Boolean, onBack: () -> Unit) {
    var controls by remember { mutableStateOf(true) }
    var sheet by remember { mutableStateOf<Sheet?>(null) }
    val snackbar = remember { SnackbarHostState() }
    var screen by remember { mutableStateOf(IntSize.Zero) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var panX by remember { mutableFloatStateOf(0f) }
    var panY by remember { mutableFloatStateOf(0f) }
    val picture = pictureFrame(screen.width.toFloat(), screen.height.toFloat(), vm.aspect, vm.fitMode, zoom, panX, panY)
    val hidden = picture?.hiddenBelow(screen.height.toFloat()) ?: 0f
    LaunchedEffect(hidden) { vm.pictureHidden(hidden) }
    var hint by remember { mutableStateOf<GestureHint?>(null) }
    val gestures = rememberGestures(
        vm = vm,
        width = { screen.width.toFloat() },
        height = { screen.height.toFloat() },
        enlarged = { zoom > 1f },
        onTap = { controls = !controls },
        onHint = { hint = it },
        currentHint = { hint },
        onTransform = { pan, gestureZoom ->
            val scaled = (zoom * gestureZoom).coerceIn(MIN_ZOOM, MAX_ZOOM)
            pictureFrame(
                screen.width.toFloat(),
                screen.height.toFloat(),
                vm.aspect,
                vm.fitMode,
                scaled,
                panX + pan.x,
                panY + pan.y,
            )?.let { moved ->
                zoom = scaled
                panX = moved.left + moved.width / 2 - screen.width / 2f
                panY = moved.top + moved.height / 2 - screen.height / 2f
            }
        },
    )

    var leftPlaying by remember { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        leftPlaying = vm.player.playWhenReady
        vm.player.pause()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_START) {
        if (leftPlaying && vm.options.playOnReturn) vm.player.play()
        leftPlaying = false
    }
    LaunchedEffect(controls, vm.playing, sheet) {
        if (controls && vm.playing && sheet == null && vm.options.hideSeconds > 0) {
            delay(vm.options.hideSeconds * 1_000L)
            controls = false
        }
    }
    // Short waits, as after most seeks, are not worth a flash of the indicator.
    val busy = (vm.switching || vm.buffering) && vm.failure == null
    var waiting by remember { mutableStateOf(false) }
    LaunchedEffect(busy) {
        if (busy) delay(400)
        waiting = busy
    }
    LaunchedEffect(vm.notice) {
        vm.notice?.let {
            snackbar.showSnackbar(it)
            vm.notice = null
        }
    }

    // Video is watched in the dark whatever the system theme; Media3's controls take the content color.
    MaterialTheme(colorScheme = darkColorScheme()) {
        CompositionLocalProvider(LocalContentColor provides Color.White) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .onSizeChanged { screen = it }
                    // For keys and accessibility; touches are taken by the detector inside it.
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                        controls = !controls
                    }
                    .pointerInput(inPip) { if (!inPip) detectPlayerGestures(gestures) },
            ) {
                // Sized and placed by hand rather than scaled: the picture is a SurfaceView, which
                // ignores Compose's layer transforms.
                ContentFrame(
                    player = vm.player,
                    modifier = Modifier.placeAt(picture),
                    contentScale = if (vm.aspect == null) ContentScale.Fit else ContentScale.FillBounds,
                )
                val onScreen = picture?.visibleOn(screen.width.toFloat(), screen.height.toFloat())
                if (!inPip) DanmakuLayer(vm, Modifier.placeAt(onScreen))
                Subtitles(vm, onScreen?.let { it.width / it.height } ?: (16f / 9f), Modifier.placeAt(onScreen))

                if (waiting) LoadingIndicator(Modifier.align(Alignment.Center).size(72.dp))

                if (!inPip) {
                    AnimatedVisibility(controls && vm.failure == null, enter = fadeIn(), exit = fadeOut()) {
                        Controls(vm, onBack, onSheet = { sheet = it })
                    }
                    SkipButton(vm, Modifier.align(Alignment.BottomEnd).safeDrawingPadding().padding(end = 24.dp, bottom = 120.dp))
                }

                if (!inPip) {
                    hint?.let { GestureHintPill(it, Modifier.align(Alignment.TopCenter).safeDrawingPadding().padding(top = 24.dp)) }
                }

                vm.failure?.let { message ->
                    Column(
                        Modifier.align(Alignment.Center).padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(message, color = Color.White, style = MaterialTheme.typography.bodyLarge)
                        if (!inPip) {
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                TextButton(onClick = onBack) { Text("返回") }
                                Button(onClick = vm::retry) { Text("重试") }
                            }
                        }
                    }
                }

                SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).safeDrawingPadding())

                SidePanel(
                    sheet.takeUnless { inPip },
                    vm,
                    onFit = { mode ->
                        vm.chooseFit(mode)
                        zoom = 1f
                        panX = 0f
                        panY = 0f
                    },
                    onDismiss = { sheet = null },
                )
            }
        }

        vm.confirming?.let { tier ->
            AlertDialog(
                onDismissRequest = vm::dismissConfirm,
                title = { Text("不在家里的网络") },
                text = { Text("转成 ${tier.label} 会占用家里的上行带宽，继续吗？") },
                confirmButton = { TextButton(onClick = { vm.confirm(tier) }) { Text("继续") } },
                dismissButton = { TextButton(onClick = vm::dismissConfirm) { Text("取消") } },
            )
        }
    }
}

/** Turns gestures into playback, volume and brightness changes; the settings are read when the player opens. */
@Composable
private fun rememberGestures(
    vm: PlayerViewModel,
    width: () -> Float,
    height: () -> Float,
    enlarged: () -> Boolean,
    onTap: () -> Unit,
    onHint: (GestureHint?) -> Unit,
    currentHint: () -> GestureHint?,
    onTransform: (pan: Offset, zoom: Float) -> Unit,
): GestureHandler {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    return remember(vm) {
        val settings = GestureSettings.read(PlayerPrefs.of(context))
        val audio = context.getSystemService(AudioManager::class.java)
        object : GestureHandler {
            private var from = 0L
            private var target = 0L
            private var level = 0f

            override fun tap() = onTap()

            override fun doubleTap(x: Float) {
                val player = vm.player
                if (settings.haptics) haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                when {
                    settings.doubleTapSeek && x < width() / 3 -> {
                        player.seekBack()
                        flash(GestureHint.Label(R.drawable.ic_fast_rewind, "${vm.options.rewindSeconds} 秒"))
                    }
                    settings.doubleTapSeek && x > width() * 2 / 3 -> {
                        player.seekForward()
                        flash(GestureHint.Label(R.drawable.ic_fast_forward, "${vm.options.forwardSeconds} 秒"))
                    }
                    player.playWhenReady -> player.pause()
                    else -> player.play()
                }
            }

            override fun holdStart(): Boolean {
                if (settings.holdSpeed == 0f || !vm.player.isPlaying) return false
                if (settings.haptics) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                vm.player.setPlaybackSpeed(settings.holdSpeed)
                onHint(GestureHint.Label(R.drawable.ic_speed, speedLabel(settings.holdSpeed)))
                return true
            }

            override fun holdEnd() {
                vm.player.setPlaybackSpeed(vm.speed)
                onHint(null)
            }

            override fun dragStart(start: Offset, moved: Offset): DragKind? {
                val kind = dragKind(start.x, width(), moved.x, moved.y, enlarged(), settings) ?: return null
                when (kind) {
                    DragKind.Seek -> {
                        if (vm.player.duration == C.TIME_UNSET || !vm.player.isCurrentMediaItemSeekable) return null
                        from = vm.player.currentPosition
                        target = from
                    }
                    DragKind.Brightness -> level = activity?.brightness() ?: return null
                    DragKind.Volume -> level = audio.mediaVolume()
                    DragKind.Pan -> Unit
                }
                return kind
            }

            override fun drag(kind: DragKind, change: Offset, total: Offset) {
                when (kind) {
                    DragKind.Seek -> {
                        val duration = vm.player.duration.coerceAtLeast(0L)
                        target = swipeTarget(from, duration, total.x, width())
                        onHint(GestureHint.Seek(target, from, duration))
                    }
                    DragKind.Brightness -> {
                        level = (level - change.y / height()).coerceIn(0f, 1f)
                        activity?.setBrightness(level)
                        onHint(GestureHint.Level(R.drawable.ic_brightness, level))
                    }
                    DragKind.Volume -> {
                        level = (level - change.y / height()).coerceIn(0f, 1f)
                        audio.setMediaVolume(level)
                        onHint(GestureHint.Level(R.drawable.ic_volume, level))
                    }
                    DragKind.Pan -> onTransform(change, 1f)
                }
            }

            override fun dragEnd(kind: DragKind, completed: Boolean) {
                if (kind == DragKind.Seek && completed && target != from) vm.player.seekTo(target)
                onHint(null)
            }

            override fun transform(pan: Offset, zoom: Float) = onTransform(pan, zoom)

            private fun flash(shown: GestureHint) {
                onHint(shown)
                scope.launch {
                    delay(HINT_MS)
                    if (currentHint() === shown) onHint(null)
                }
            }
        }
    }
}

@Composable
private fun Controls(vm: PlayerViewModel, onBack: () -> Unit, onSheet: (Sheet) -> Unit) {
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
            Modifier.align(Alignment.TopStart).fillMaxWidth().padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "返回", tint = Color.White)
            }
            Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                Text(vm.title, color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                vm.subtitle?.takeIf { it.isNotBlank() }?.let {
                    Text(it, color = Color.White.copy(alpha = 0.75f), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (vm.tiers.isNotEmpty()) {
                TextButton(onClick = { onSheet(Sheet.Quality) }, enabled = !vm.switching) {
                    Text(qualityLabel(vm.quality), color = Color.White)
                }
            }
        }

        Row(
            Modifier.align(Alignment.Center),
            horizontalArrangement = Arrangement.spacedBy(32.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SeekBackButton(player)
            PlayPauseButton(player, Modifier.size(72.dp))
            SeekForwardButton(player)
        }

        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PositionText(player)
                Spacer(Modifier.width(12.dp))
                ProgressSlider(player, Modifier.weight(1f))
                Spacer(Modifier.width(12.dp))
                if (vm.options.showRemaining) RemainingDurationText(player) else DurationText(player)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { onSheet(Sheet.Speed) }) {
                    Icon(painterResource(R.drawable.ic_speed), contentDescription = "倍速", tint = Color.White)
                    Spacer(Modifier.width(8.dp))
                    Text(speedLabel(vm.speed), color = Color.White)
                }
                if (vm.audioChoices.size > 1 || vm.textChoices.isNotEmpty()) {
                    IconButton(onClick = { onSheet(Sheet.Tracks) }) {
                        Icon(painterResource(R.drawable.ic_subtitles), contentDescription = "音轨和字幕", tint = Color.White)
                    }
                }
                IconButton(onClick = { onSheet(Sheet.Picture) }) {
                    Icon(painterResource(R.drawable.ic_aspect_ratio), contentDescription = "画面", tint = Color.White)
                }
                if (vm.danmakuStatus != "disabled") {
                    IconButton(onClick = { onSheet(Sheet.Danmaku) }) {
                        Icon(
                            painterResource(R.drawable.ic_danmaku),
                            contentDescription = "弹幕",
                            tint = if (vm.danmakuSettings.visible) Color.White else Color.White.copy(alpha = 0.5f),
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                if (vm.next != null) {
                    TextButton(onClick = { vm.playNext() }, enabled = !vm.switching) {
                        Icon(painterResource(R.drawable.ic_skip_next), contentDescription = null, tint = Color.White)
                        Spacer(Modifier.width(8.dp))
                        Text("下一集", color = Color.White)
                    }
                }
            }
        }
    }
}

/**
 * Media3's Compose frame draws the picture only. Subtitles go on top through the View renderer,
 * which keeps ASS placement and follows the system caption settings, over the part of the
 * picture that is on screen: positioned lines land on the picture rather than on the black
 * bars, and stay readable when it is enlarged.
 */
@Composable
private fun Subtitles(vm: PlayerViewModel, aspect: Float, modifier: Modifier) {
    val context = LocalContext.current
    val captioning = remember { context.getSystemService(CaptioningManager::class.java) }
    // The system's caption size still counts, under the viewer's own scale.
    val baseSize = remember { DEFAULT_TEXT_SIZE * (captioning?.fontScale ?: 1f) }
    AndroidView(
        factory = { viewContext ->
            SubtitleView(viewContext).apply {
                // The system default is a black box behind white text; only use it when the
                // viewer turned captions on. Otherwise outlined text, as video players draw it.
                if (captioning?.isEnabled == true) setUserDefaultStyle() else setStyle(OutlinedCaptions)
                setUserDefaultTextSize()
            }
        },
        update = { view ->
            view.setCues(arrangeCues(vm.cues, vm.secondaryText, vm.subtitleStyle, baseSize, aspect.takeIf { it > 0f } ?: (16f / 9f)))
        },
        modifier = modifier,
    )
}

/** Fills [frame] exactly; the whole parent until the frame is known. */
private fun Modifier.placeAt(frame: Frame?): Modifier =
    if (frame == null) {
        fillMaxSize()
    } else {
        layout { measurable, constraints ->
            val placeable = measurable.measure(
                Constraints.fixed(frame.width.roundToInt().coerceAtLeast(1), frame.height.roundToInt().coerceAtLeast(1)),
            )
            layout(constraints.maxWidth, constraints.maxHeight) {
                placeable.place(frame.left.roundToInt(), frame.top.roundToInt())
            }
        }
    }

private val OutlinedCaptions = CaptionStyleCompat(
    android.graphics.Color.WHITE,
    android.graphics.Color.TRANSPARENT,
    android.graphics.Color.TRANSPARENT,
    CaptionStyleCompat.EDGE_TYPE_OUTLINE,
    android.graphics.Color.BLACK,
    null,
)

/** Stays on screen with the controls hidden, as long as the intro or the credits play. */
@Composable
private fun SkipButton(vm: PlayerViewModel, modifier: Modifier) {
    val label = when {
        vm.introEnd != null -> "跳过片头"
        vm.inCredits -> "下一集"
        else -> null
    }
    AnimatedVisibility(label != null, modifier, enter = fadeIn(), exit = fadeOut()) {
        FilledTonalButton(onClick = { if (vm.introEnd != null) vm.skipIntro() else vm.playNext(finished = true) }) {
            Text(label.orEmpty())
        }
    }
}

/**
 * Choices slide in from the right inside the player, instead of a bottom sheet: a sheet opens its
 * own window, which brings the status bar back and starts half open on a landscape phone.
 */
@Composable
private fun BoxScope.SidePanel(sheet: Sheet?, vm: PlayerViewModel, onFit: (FitMode) -> Unit, onDismiss: () -> Unit) {
    // Keeps the content while the panel slides away.
    var shown by remember { mutableStateOf(sheet) }
    if (sheet != null) shown = sheet
    BackHandler(enabled = sheet != null, onBack = onDismiss)

    AnimatedVisibility(sheet != null, Modifier.matchParentSize(), enter = fadeIn(), exit = fadeOut()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.4f))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
        )
    }
    AnimatedVisibility(
        sheet != null,
        Modifier.align(Alignment.CenterEnd),
        enter = slideInHorizontally { it },
        exit = slideOutHorizontally { it },
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(topStart = 28.dp, bottomStart = 28.dp),
            modifier = Modifier.fillMaxHeight().width(PANEL_WIDTH),
        ) {
            Column(
                Modifier
                    .verticalScroll(rememberScrollState())
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical + WindowInsetsSides.End))
                    .padding(vertical = 16.dp),
            ) {
                when (shown) {
                    Sheet.Quality -> QualityChoices(vm, onDismiss)
                    Sheet.Tracks -> TrackChoices(vm)
                    Sheet.Speed -> SpeedChoices(vm, onDismiss)
                    Sheet.Picture -> FitMode.entries.forEach { mode ->
                        Choice(mode.label, selected = mode == vm.fitMode) {
                            onDismiss()
                            onFit(mode)
                        }
                    }.also {
                        if (vm.quality == Quality.Original && Kernel.has(Kernel.Mpv)) {
                            HorizontalDivider(Modifier.padding(vertical = 8.dp))
                            Kernel.entries.forEach { kernel ->
                                Choice(kernel.label, selected = kernel == vm.kernel) {
                                    onDismiss()
                                    vm.chooseKernel(kernel)
                                }
                            }
                        }
                    }
                    Sheet.Danmaku -> DanmakuChoices(vm)
                    null -> Unit
                }
            }
        }
    }
}

@Composable
private fun QualityChoices(vm: PlayerViewModel, onDone: () -> Unit) {
    val options: List<Pair<Quality, String>> =
        listOf<Pair<Quality, String>>(Quality.Original to "原始") +
            vm.tiers.map { Quality.Converted(it) to tierText(it) }
    options.forEach { (option, label) ->
        Choice(label, selected = option == vm.quality) {
            onDone()
            vm.choose(option)
        }
    }
}

/** Picks stay open: audio, two subtitle tracks and their style are often set together. */
@Composable
private fun TrackChoices(vm: PlayerViewModel) {
    if (vm.audioChoices.size > 1) {
        Heading("音轨")
        vm.audioChoices.forEach { choice ->
            Choice(choice.label, selected = choice.ordinal == vm.audioSelected) { vm.chooseAudio(choice.ordinal) }
        }
    }
    Heading("字幕")
    if (vm.textSelected != null) SwitchRow("AI 翻译", vm.translating, vm::translate)
    Choice("关闭", selected = vm.textSelected == null) { vm.chooseText(null) }
    vm.textChoices.forEach { choice ->
        Choice(choice.label, selected = choice.key == vm.textSelected) {
            if (choice.key == vm.secondarySelected) vm.chooseSecondary(null)
            vm.chooseText(choice.key)
        }
    }
    val others = vm.textChoices.filter { it.key != vm.textSelected }
    if (others.isNotEmpty()) {
        Heading("副字幕")
        Choice("关闭", selected = vm.secondarySelected == null) { vm.chooseSecondary(null) }
        others.forEach { choice ->
            Choice(choice.label, selected = choice.key == vm.secondarySelected) { vm.chooseSecondary(choice.key) }
        }
    }
    if (vm.textSelected != null || vm.secondarySelected != null) {
        Heading("字幕样式")
        SubtitleStyleControls(vm.subtitleStyle, vm::styleSubtitles)
    }
}

@Composable
private fun DanmakuChoices(vm: PlayerViewModel) {
    DanmakuControls(vm.danmakuSettings, vm::setDanmaku, note = danmakuNote(vm.danmakuStatus))
}

private fun danmakuNote(status: String?): String? = when (status) {
    "unmatched" -> "没有找到这一集的弹幕"
    "busy" -> "弹幕来源暂时繁忙，稍后自动重试"
    "unavailable" -> "弹幕暂时取不到"
    else -> null
}

@Composable
private fun SpeedChoices(vm: PlayerViewModel, onDone: () -> Unit) {
    PlayerViewModel.SPEEDS.forEach { value ->
        Choice(speedLabel(value), selected = value == vm.speed) {
            onDone()
            vm.chooseSpeed(value)
        }
    }
}

@Composable
private fun Heading(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
    )
}

@Composable
private fun Choice(label: String, selected: Boolean, onClick: () -> Unit) {
    ListItem(
        leadingContent = { RadioButton(selected = selected, onClick = null) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.selectable(selected = selected, onClick = onClick),
    ) {
        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private fun qualityLabel(quality: Quality) = when (quality) {
    Quality.Original -> "原始"
    is Quality.Converted -> quality.tier.label
}

private fun tierText(tier: Tier) = "${tier.label}  ·  ${"%.1f".format(tier.defaultKbps / 1000f)} Mbps"

internal fun speedLabel(speed: Float): String = "${speed.toString().removeSuffix(".0")}×"

private const val HINT_MS = 600L
private val PANEL_WIDTH = 380.dp
