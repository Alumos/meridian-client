package app.meridian.client.ui.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.media3.ui.compose.ContentFrame
import androidx.media3.ui.compose.material3.buttons.PlayPauseButton
import androidx.media3.ui.compose.material3.buttons.SeekBackButton
import androidx.media3.ui.compose.material3.buttons.SeekForwardButton
import androidx.media3.ui.compose.material3.indicator.DurationText
import androidx.media3.ui.compose.material3.indicator.PositionText
import androidx.media3.ui.compose.material3.indicator.ProgressSlider
import app.meridian.client.R
import app.meridian.client.api.Tier
import kotlinx.coroutines.delay

@Composable
fun PlayerScreen(vm: PlayerViewModel, title: String, subtitle: String?, onBack: () -> Unit) {
    var controls by remember { mutableStateOf(true) }
    var picking by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }

    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { vm.player.pause() }
    LaunchedEffect(controls, vm.playing, picking) {
        if (controls && vm.playing && !picking) {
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
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                    controls = !controls
                },
        ) {
            ContentFrame(player = vm.player, modifier = Modifier.fillMaxSize())

            if (vm.switching) LoadingIndicator(Modifier.align(Alignment.Center))

            AnimatedVisibility(controls && vm.failure == null, enter = fadeIn(), exit = fadeOut()) {
                Controls(vm, title, subtitle, onBack, onQuality = { picking = true })
            }

            vm.failure?.let { message ->
                Column(
                    Modifier.align(Alignment.Center).padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(message, color = Color.White, style = MaterialTheme.typography.bodyLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        TextButton(onClick = onBack) { Text("返回") }
                        Button(onClick = vm::retry) { Text("重试") }
                    }
                }
            }

            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).safeDrawingPadding())
        }
        }

        if (picking) {
            QualitySheet(vm, onDismiss = { picking = false })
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
private fun Controls(
    vm: PlayerViewModel,
    title: String,
    subtitle: String?,
    onBack: () -> Unit,
    onQuality: () -> Unit,
) {
    val player = vm.player
    Box(
        Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = 0.7f),
                    0.25f to Color.Transparent,
                    0.7f to Color.Transparent,
                    1f to Color.Black.copy(alpha = 0.75f),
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
                Text(title, color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!subtitle.isNullOrBlank()) {
                    Text(subtitle, color = Color.White.copy(alpha = 0.75f), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (vm.tiers.isNotEmpty()) {
                TextButton(onClick = onQuality, enabled = !vm.switching) {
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

        Row(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PositionText(player)
            Spacer(Modifier.width(12.dp))
            ProgressSlider(player, Modifier.weight(1f))
            Spacer(Modifier.width(12.dp))
            DurationText(player)
        }
    }
}

@Composable
private fun QualitySheet(vm: PlayerViewModel, onDismiss: () -> Unit) {
    val options: List<Pair<Quality, String>> =
        listOf<Pair<Quality, String>>(Quality.Original to "原始") +
            vm.tiers.map { Quality.Converted(it) to tierText(it) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(bottom = 24.dp)) {
            options.forEach { (option, label) ->
                val selected = option == vm.quality
                ListItem(
                    leadingContent = { RadioButton(selected = selected, onClick = null) },
                    modifier = Modifier.selectable(selected = selected) {
                        onDismiss()
                        vm.choose(option)
                    },
                ) {
                    Text(label)
                }
            }
        }
    }
}

private fun qualityLabel(quality: Quality) = when (quality) {
    Quality.Original -> "原始"
    is Quality.Converted -> quality.tier.label
}

private fun tierText(tier: Tier) = "${tier.label}  ·  ${"%.1f".format(tier.defaultKbps / 1000f)} Mbps"

private const val HIDE_CONTROLS_MS = 3_500L
