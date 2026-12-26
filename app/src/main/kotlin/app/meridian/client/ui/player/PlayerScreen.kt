package app.meridian.client.ui.player

import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import android.app.Activity
import android.content.pm.ActivityInfo
import android.content.res.Configuration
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
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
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
import app.meridian.client.R
import app.meridian.client.api.Tier
import app.meridian.client.ui.common.AudioOutputSection
import app.meridian.client.ui.common.Notice
import app.meridian.client.ui.common.Segments
import app.meridian.client.ui.common.Spinner
import app.meridian.client.ui.home.episodeLabel
import kotlin.math.roundToInt
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.Text
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.theme.LocalContentColor
import ui.feice.mochi.theme.MochiTheme

internal enum class Panel { Quality, Audio, Subtitles, Speed, More, Danmaku, Info, Episodes }

/** [inPip] shows the picture alone, for the small window that [onPip] asks for. */
@Composable
fun PlayerScreen(vm: PlayerViewModel, inPip: Boolean, onBack: () -> Unit, onPip: (() -> Unit)?) {
    val activity = LocalActivity.current
    val scope = rememberCoroutineScope()

    /** Nothing but the lock itself answers to touches. */
    var locked by remember { mutableStateOf(false) }
    var controls by remember { mutableStateOf(true) }
    var panel by remember { mutableStateOf<Panel?>(null) }
    var scrubbing by remember { mutableStateOf(false) }
    // Every key pressed keeps the controls up a while longer.
    var keysPressed by remember { mutableIntStateOf(0) }
    var screen by remember { mutableStateOf(IntSize.Zero) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var panX by remember { mutableFloatStateOf(0f) }
    var panY by remember { mutableFloatStateOf(0f) }
    val picture = pictureFrame(screen.width.toFloat(), screen.height.toFloat(), vm.aspect, vm.fitMode, zoom, panX, panY)
    val hidden = picture?.hiddenBelow(screen.height.toFloat()) ?: 0f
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
    LaunchedEffect(controls, vm.playing, panel, scrubbing, keysPressed) {
        if (controls && vm.playing && panel == null && !scrubbing && vm.options.hideSeconds > 0) {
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

    val fit: (FitMode) -> Unit = { mode ->
        vm.chooseFit(mode)
        zoom = 1f
        panX = 0f
        panY = 0f
    }
    val actions = PlayerActions(
        close = onBack,
        open = { panel = it },
        nextFit = {
            val mode = FitMode.entries[(vm.fitMode.ordinal + 1) % FitMode.entries.size]
            fit(mode)
            val shown = GestureHint.Label(R.drawable.ic_aspect_ratio, mode.label)
            hint = shown
            scope.launch {
                delay(HINT_MS)
                if (hint === shown) hint = null
            }
        },
        rotate = { activity?.turn() },
        pip = onPip,
        lock = { locked = true },
    )
    // Leaving by accident is what the lock is for; Back shows the way out of it instead.
    BackHandler(enabled = locked) { controls = true }
    LaunchedEffect(vm.failure) { if (vm.failure != null) locked = false }

    val showControls = controls && !locked && panel == null && !inPip && vm.failure == null
    val onScreen = picture?.visibleOn(screen.width.toFloat(), screen.height.toFloat())
    // Dialogue at the bottom makes way for the seek bar and the buttons under it.
    val covered = with(LocalDensity.current) { BottomControls.toPx() }
    val raised = if (showControls && onScreen != null) onScreen.raisedAbove(screen.height - covered) else 0f
    LaunchedEffect(hidden, raised) { vm.placePictureSubtitles(hidden, raised) }
    val pictureOnly = !controls && panel == null && !inPip && vm.failure == null
    val skippable = vm.introEnd != null || vm.inCredits
    CompositionLocalProvider(LocalContentColor provides Color.White) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black)
                .onSizeChanged { screen = it }
                .onPreviewKeyEvent {
                    keysPressed++
                    val wakes = pictureOnly && it.key in Arrows
                    if (wakes && it.type == KeyEventType.KeyDown) controls = true
                    wakes
                }
                .takesFocus(pictureOnly && !skippable)
                // For keys and accessibility; touches are taken by the detector inside it.
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                    controls = !controls
                }
                .pointerInput(inPip, panel == null, locked) {
                    when {
                        inPip || panel != null -> Unit
                        locked -> detectTapGestures { controls = !controls }
                        else -> detectPlayerGestures(gestures)
                    }
                },
        ) {
            // Sized and placed by hand rather than scaled: the picture is a SurfaceView, which
            // ignores Compose's layer transforms.
            ContentFrame(
                player = vm.player,
                modifier = Modifier.placeAt(picture),
                contentScale = if (vm.aspect == null) ContentScale.Fit else ContentScale.FillBounds,
            )
            if (!inPip) DanmakuLayer(vm, Modifier.placeAt(onScreen))
            Subtitles(vm, raised, onScreen?.let { it.width / it.height } ?: (16f / 9f), Modifier.placeAt(onScreen))

            // The controls have a button in the middle; the spinner takes its place only without them.
            if (waiting && !showControls) Spinner(Modifier.align(Alignment.Center))

            if (!inPip) {
                AnimatedVisibility(showControls, enter = fadeIn(), exit = fadeOut()) {
                    PlayerControls(vm, showControls, actions, onScrub = { scrubbing = it })
                }
                if (locked && controls) Unlock { locked = false }
                if (!locked) {
                    SkipButton(vm, takesFocus = pictureOnly, Modifier.align(Alignment.BottomEnd).safeDrawingPadding().padding(end = 20.dp, bottom = 164.dp))
                }
                hint?.let { GestureHintPill(it, Modifier.align(Alignment.TopCenter).safeDrawingPadding().padding(top = 24.dp)) }
            }

            vm.failure?.let { message ->
                Column(
                    Modifier.align(Alignment.Center).padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(message, style = MochiTheme.textStyles.bodyLarge)
                    if (!inPip) {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            MochiButton(onClick = onBack, colors = overPicture()) { Text("返回") }
                            MochiButton(onClick = vm::retry, modifier = Modifier.takesFocus()) { Text("重试") }
                        }
                    }
                }
            }

            SidePanel(
                panel.takeUnless { inPip },
                vm,
                onFit = fit,
                onDismiss = { panel = null },
            )
        }
    }
    Notice(vm.notice) { vm.notice = null }
    ConfirmUpload(vm)
}

/** Converting away from home goes through the home's upload line, so it is asked first. */
@Composable
private fun ConfirmUpload(vm: PlayerViewModel) {
    // Keeps the words while the dialog closes.
    var asked by remember { mutableStateOf<Tier?>(null) }
    vm.confirming?.let { asked = it }
    MochiDialog(
        visible = vm.confirming != null,
        onDismissRequest = vm::dismissConfirm,
        title = "不在家里的网络",
        message = "转成 ${asked?.label.orEmpty()} 会占用家里的上行带宽，继续吗？",
        actions = persistentListOf(
            MochiDialogAction("取消", MochiDialogActionRole.Cancel, onClick = vm::dismissConfirm),
            MochiDialogAction("继续", MochiDialogActionRole.Primary) { vm.confirming?.let(vm::confirm) },
        ),
    )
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

/**
 * Media3's Compose frame draws the picture only. Subtitles go on top through the View renderer,
 * which keeps ASS placement and follows the system caption settings, over the part of the
 * picture that is on screen: positioned lines land on the picture rather than on the black
 * bars, and stay readable when it is enlarged.
 */
@Composable
private fun Subtitles(vm: PlayerViewModel, raised: Float, aspect: Float, modifier: Modifier) {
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
            val style = vm.subtitleStyle.run { copy(lift = maxOf(lift, raised)) }
            view.setCues(arrangeCues(vm.cues, vm.secondaryText, style, baseSize, aspect.takeIf { it > 0f } ?: (16f / 9f)))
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
private fun SkipButton(vm: PlayerViewModel, takesFocus: Boolean, modifier: Modifier) {
    val label = when {
        vm.introEnd != null -> "跳过片头"
        vm.inCredits -> "下一集"
        else -> null
    }
    AnimatedVisibility(label != null, modifier, enter = fadeIn(), exit = fadeOut()) {
        MochiButton(
            onClick = { if (vm.introEnd != null) vm.skipIntro() else vm.playNext(finished = true) },
            modifier = Modifier.takesFocus(takesFocus && label != null),
            colors = overPicture().copy(container = Color.Black.copy(alpha = 0.6f)),
        ) {
            Text(label.orEmpty())
        }
    }
}

/**
 * Choices slide in from the right inside the player, instead of a bottom sheet: a sheet opens its
 * own window, which brings the status bar back and starts half open on a landscape phone.
 */
@Composable
private fun BoxScope.SidePanel(panel: Panel?, vm: PlayerViewModel, onFit: (FitMode) -> Unit, onDismiss: () -> Unit) {
    // Keeps the content while the panel slides away.
    var shown by remember { mutableStateOf(panel) }
    if (panel != null) shown = panel
    BackHandler(enabled = panel != null, onBack = onDismiss)

    AnimatedVisibility(panel != null, Modifier.matchParentSize(), enter = fadeIn(), exit = fadeOut()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.4f))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
        )
    }
    AnimatedVisibility(
        panel != null,
        Modifier.align(Alignment.CenterEnd),
        enter = slideInHorizontally { it },
        exit = slideOutHorizontally { it },
    ) {
        // A long season scrolls by itself, and only what is on screen is made.
        val scrolls = shown != Panel.Episodes
        Column(
            Modifier
                // Leaves the picture in sight, and a place to tap, on an upright phone.
                .padding(start = 48.dp)
                .width(PANEL_WIDTH)
                .takesFocus(panel != null)
                // Arrow keys stay in the panel until it closes.
                .focusProperties { onExit = { if (panel != null) cancelFocusChange() } }
                .focusGroup()
                .fillMaxHeight()
                .clip(RoundedCornerShape(topStart = 28.dp, bottomStart = 28.dp))
                .background(MochiTheme.colorScheme.background.copy(alpha = 0.88f))
                .then(if (scrolls) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical + WindowInsetsSides.End))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            when (shown) {
                Panel.Quality -> QualityChoices(vm, onDismiss)
                Panel.Audio -> AudioChoices(vm)
                Panel.Subtitles -> SubtitleChoices(vm)
                Panel.Speed -> SpeedChoices(vm, onDismiss)
                Panel.More -> PictureChoices(vm, onFit, onDismiss)
                Panel.Info -> PlaybackInfo(vm)
                Panel.Episodes -> EpisodeChoices(vm, onDismiss)
                Panel.Danmaku -> Card { DanmakuControls(vm.danmakuSettings, vm::setDanmaku, note = danmakuNote(vm.danmakuStatus)) }
                null -> Unit
            }
        }
    }
}

@Composable
private fun QualityChoices(vm: PlayerViewModel, onDone: () -> Unit) {
    val options: List<Pair<Quality, String>> =
        listOf<Pair<Quality, String>>(Quality.Original to "原始") +
            vm.tiers.map { Quality.Converted(it) to tierText(it) }
    MochiListSection {
        options.forEach { (option, label) ->
            Choice(label, selected = option == vm.quality) {
                onDone()
                vm.choose(option)
            }
        }
    }
}

/** Picks stay open, here and for subtitles: a track and its timing are often set together. */
@Composable
private fun AudioChoices(vm: PlayerViewModel) {
    if (vm.audioChoices.isNotEmpty()) {
        MochiListSection(header = "音轨") {
            vm.audioChoices.forEach { choice ->
                Choice(choice.label, selected = choice.ordinal == vm.audioSelected) { vm.chooseAudio(choice.ordinal) }
            }
        }
    }
    AudioOutputSection()
    Card("音画同步") { DelayControl("声音", vm.audioDelay, vm::delayAudio) }
}

private enum class SubtitlePage(val label: String) { Main("主字幕"), Second("副字幕"), Style("样式") }

@Composable
private fun SubtitleChoices(vm: PlayerViewModel) {
    // Part of the picture: there is nothing to style or to move.
    val fixed = vm.burned != null && vm.secondarySelected == null
    val pages = if (fixed) listOf(SubtitlePage.Main, SubtitlePage.Second) else SubtitlePage.entries
    var picked by remember { mutableStateOf(SubtitlePage.Main) }
    val page = picked.takeIf { it in pages } ?: SubtitlePage.Main
    Segments(remember(pages) { pages.map { it.label }.toImmutableList() }, pages.indexOf(page), { picked = pages[it] }, Modifier.fillMaxWidth())
    when (page) {
        SubtitlePage.Main -> {
            if (vm.textSelected != null) MochiListSection { Toggle("AI 翻译", vm.translating, vm::translate) }
            MochiListSection {
                Choice("关闭", selected = vm.textSelected == null) { vm.chooseText(null) }
                vm.textChoices.forEach { choice ->
                    Choice(choice.label, selected = choice.key == vm.textSelected) {
                        if (choice.key == vm.secondarySelected) vm.chooseSecondary(null)
                        vm.chooseText(choice.key)
                    }
                }
            }
        }
        SubtitlePage.Second -> {
            val pictures = vm.pictureChoices().map { it.key }
            MochiListSection {
                Choice("关闭", selected = vm.secondarySelected == null) { vm.chooseSecondary(null) }
                vm.textChoices.filter { it.key != vm.textSelected && it.key !in pictures }.forEach { choice ->
                    Choice(choice.label, selected = choice.key == vm.secondarySelected) { vm.chooseSecondary(choice.key) }
                }
            }
        }
        SubtitlePage.Style -> {
            Card { SubtitleStyleControls(vm.subtitleStyle, vm::styleSubtitles) }
            Card("字幕同步") { DelayControl("字幕", vm.textDelay, vm::delayText) }
        }
    }
}

/** What is playing and with what, for when something looks or sounds wrong. */
@Composable
private fun PlaybackInfo(vm: PlayerViewModel) {
    val lines = listOfNotNull(
        "内核" to vm.kernel.label,
        "画质" to qualityLabel(vm.quality),
        vm.streams.firstOrNull { it.streamType == "video" }?.pictureFacts?.takeIf { it.isNotEmpty() }?.let { "片源" to it.joinToString(" · ") },
        vm.audioChoices.firstOrNull { it.ordinal == vm.audioSelected }?.let { "音轨" to it.label },
        vm.textChoices.firstOrNull { it.key == vm.textSelected }?.let { "字幕" to it.label },
    )
    Card {
        lines.forEach { (name, value) ->
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(name, style = MochiTheme.textStyles.labelMedium, color = MochiTheme.colorScheme.onSurfaceVariant)
                Text(value, style = MochiTheme.textStyles.bodyMedium)
            }
        }
    }
}

/** Opens at the episode that is playing. */
@Composable
private fun EpisodeChoices(vm: PlayerViewModel, onDone: () -> Unit) {
    val current = vm.episodes.indexOfFirst { it.id == vm.episodeId }
    val list = rememberLazyListState(initialFirstVisibleItemIndex = (current - 1).coerceAtLeast(0))
    LazyColumn(state = list) {
        items(vm.episodes, key = { it.id }) { episode ->
            Choice(episodeLabel(episode.seasonNumber, episode.episodeNumber, episode.title).orEmpty(), selected = episode.id == vm.episodeId) {
                onDone()
                vm.playEpisode(episode)
            }
        }
    }
}

@Composable
private fun PictureChoices(vm: PlayerViewModel, onFit: (FitMode) -> Unit, onDone: () -> Unit) {
    MochiListSection {
        FitMode.entries.forEach { mode ->
            Choice(mode.label, selected = mode == vm.fitMode) {
                onDone()
                onFit(mode)
            }
        }
    }
    if (vm.quality == Quality.Original && Kernel.has(Kernel.Mpv)) {
        MochiListSection {
            Kernel.entries.forEach { kernel ->
                Choice(kernel.label, selected = kernel == vm.kernel) {
                    onDone()
                    vm.chooseKernel(kernel)
                }
            }
        }
    }
}

@Composable
private fun SpeedChoices(vm: PlayerViewModel, onDone: () -> Unit) {
    MochiListSection {
        PlayerViewModel.SPEEDS.forEach { value ->
            Choice(speedLabel(value), selected = value == vm.speed) {
                onDone()
                vm.chooseSpeed(value)
            }
        }
    }
}

@Composable
private fun Choice(label: String, selected: Boolean, onClick: () -> Unit) =
    MochiListRow(label, onClick = onClick, checked = selected, selected = selected, role = Role.RadioButton)

private fun danmakuNote(status: String?): String? = when (status) {
    "unmatched" -> "没有找到这一集的弹幕"
    "busy" -> "弹幕来源暂时繁忙，稍后自动重试"
    "unavailable" -> "弹幕暂时取不到"
    else -> null
}

private fun tierText(tier: Tier) = "${tier.label}  ·  ${"%.1f".format(tier.defaultKbps / 1000f)} Mbps"

internal fun speedLabel(speed: Float): String = "${speed.toString().removeSuffix(".0")}×"

private val Arrows = setOf(Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight)

/** Stands the picture up or lays it down, until the player closes. */
private fun Activity.turn() {
    val upright = resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
    requestedOrientation = if (upright) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
}

private const val HINT_MS = 600L
private val BottomControls = 96.dp
private val PANEL_WIDTH = 380.dp
