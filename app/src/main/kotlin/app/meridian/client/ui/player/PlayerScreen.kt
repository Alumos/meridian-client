package app.meridian.client.ui.player

import android.view.accessibility.CaptioningManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.SubtitleView
import androidx.media3.ui.compose.ContentFrame
import androidx.media3.ui.compose.material3.buttons.PlayPauseButton
import androidx.media3.ui.compose.material3.buttons.SeekBackButton
import androidx.media3.ui.compose.material3.buttons.SeekForwardButton
import androidx.media3.ui.compose.material3.indicator.DurationText
import androidx.media3.ui.compose.material3.indicator.PositionText
import androidx.media3.ui.compose.material3.indicator.ProgressSlider
import app.meridian.client.R
import app.meridian.client.api.Tier
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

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

    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { vm.player.pause() }
    LaunchedEffect(controls, vm.playing, sheet) {
        if (controls && vm.playing && sheet == null) {
            delay(HIDE_CONTROLS_MS)
            controls = false
        }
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
                    .pointerInput(inPip) {
                        if (inPip) return@pointerInput
                        // Two fingers scale the picture, one moves an enlarged one around.
                        detectTransformGestures { _, pan, gestureZoom, _ ->
                            val moved = pictureFrame(
                                size.width.toFloat(),
                                size.height.toFloat(),
                                vm.aspect,
                                vm.fitMode,
                                (zoom * gestureZoom).coerceIn(MIN_ZOOM, MAX_ZOOM),
                                panX + pan.x,
                                panY + pan.y,
                            ) ?: return@detectTransformGestures
                            zoom = (zoom * gestureZoom).coerceIn(MIN_ZOOM, MAX_ZOOM)
                            panX = moved.left + moved.width / 2 - size.width / 2f
                            panY = moved.top + moved.height / 2 - size.height / 2f
                        }
                    }
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                        controls = !controls
                    },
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

                if (vm.switching) LoadingIndicator(Modifier.align(Alignment.Center))

                if (!inPip) {
                    AnimatedVisibility(controls && vm.failure == null, enter = fadeIn(), exit = fadeOut()) {
                        Controls(vm, onBack, onSheet = { sheet = it })
                    }
                    SkipButton(vm, Modifier.align(Alignment.BottomEnd).safeDrawingPadding().padding(end = 24.dp, bottom = 120.dp))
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
                DurationText(player)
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
        val style = vm.subtitleStyle
        Heading("字幕样式")
        SliderRow("大小", style.scale, SubtitleStyle.SCALES, times(style.scale)) { vm.styleSubtitles(style.copy(scale = it)) }
        SliderRow("副字幕大小", style.secondaryScale, SubtitleStyle.SCALES, times(style.secondaryScale)) {
            vm.styleSubtitles(style.copy(secondaryScale = it))
        }
        SliderRow("上下", style.lift, SubtitleStyle.LIFTS, percent(style.lift)) { vm.styleSubtitles(style.copy(lift = it)) }
        SliderRow("左右", style.shift, SubtitleStyle.SHIFTS, percent(style.shift, signed = true)) {
            vm.styleSubtitles(style.copy(shift = it))
        }
        if (style != SubtitleStyle()) {
            TextButton(onClick = { vm.styleSubtitles(SubtitleStyle()) }, modifier = Modifier.padding(horizontal = 12.dp)) {
                Text("恢复默认")
            }
        }
    }
}

@Composable
private fun DanmakuChoices(vm: PlayerViewModel) {
    val settings = vm.danmakuSettings
    val set: (DanmakuSettings) -> Unit = vm::setDanmaku
    SwitchRow("弹幕", settings.visible) { set(settings.copy(visible = it)) }
    danmakuNote(vm.danmakuStatus)?.let { note ->
        Text(
            note,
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

private fun danmakuNote(status: String?): String? = when (status) {
    "unmatched" -> "没有找到这一集的弹幕"
    "busy" -> "弹幕来源暂时繁忙，稍后自动重试"
    "unavailable" -> "弹幕暂时取不到"
    else -> null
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
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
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

private fun speedLabel(speed: Float): String = "${speed.toString().removeSuffix(".0")}×"

private const val HIDE_CONTROLS_MS = 3_500L
private val PANEL_WIDTH = 380.dp
