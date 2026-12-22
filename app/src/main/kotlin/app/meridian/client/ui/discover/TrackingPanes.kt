package app.meridian.client.ui.discover

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.meridian.client.R
import app.meridian.client.api.Acquisition
import app.meridian.client.api.CalendarEntry
import app.meridian.client.api.DiscoverItem
import app.meridian.client.api.MediaRequest
import app.meridian.client.api.PointsLimits
import app.meridian.client.api.Subscription
import app.meridian.client.api.tmdbImageUrl
import app.meridian.client.ui.common.PagedGrid
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val RowCells = GridCells.Adaptive(320.dp)

/** Poster, title and a line or two; what can be done sits at the end. */
@Composable
private fun PosterRow(
    poster: String?,
    title: String,
    lines: List<String>,
    onClick: (() -> Unit)? = null,
    end: @Composable () -> Unit = {},
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
    ) {
        OutsidePoster(tmdbImageUrl(poster), Modifier.width(60.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            lines.filter { it.isNotBlank() }.forEach {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        end()
    }
}

@Composable
internal fun SubscriptionsPane(vm: DiscoverViewModel, padding: PaddingValues, onFindReleases: (DiscoverItem) -> Unit) {
    var limits by remember { mutableStateOf(false) }
    PagedGrid(
        vm.subscriptions,
        key = { it.id },
        contentPadding = padding,
        empty = "还没有订阅",
        columns = RowCells,
        header = {
            if (vm.isAdmin) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "limits") {
                    Box(Modifier.fillMaxWidth(), Alignment.CenterEnd) {
                        TextButton(onClick = {
                            vm.loadPoints()
                            limits = true
                        }) { Text("积分上限") }
                    }
                }
            }
            vm.downloads.forEach { item(span = { GridItemSpan(maxLineSpan) }, key = "d-${it.id}") { DownloadRow(it) } }
        },
    ) { SubscriptionRow(it, vm, onFindReleases) }
    if (limits) {
        val points = vm.points
        if (points == null) {
            if (!vm.busy) limits = false
        } else {
            PointsDialog(points, onDismiss = { limits = false }) { release, day ->
                limits = false
                vm.savePoints(release, day)
            }
        }
    }
}

@Composable
private fun DownloadRow(download: Acquisition) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            download.subscriptionTitle ?: download.releaseName,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        LinearProgressIndicator(progress = { (download.progress / 100).toFloat().coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun SubscriptionRow(item: Subscription, vm: DiscoverViewModel, onFindReleases: (DiscoverItem) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    var dropping by remember { mutableStateOf(false) }
    val state = when {
        item.done -> "已全部入库"
        item.missingEpisodes.isNotEmpty() -> "缺 ${item.missingEpisodes.size} 集"
        else -> "追踪中"
    }
    PosterRow(
        poster = item.posterPath,
        title = item.title,
        lines = listOf(
            listOfNotNull(item.releaseYear?.toString(), item.targetSeason?.let { "第 $it 季" }, state).joinToString(" · "),
            item.lastSearchNote?.takeUnless { item.done }.orEmpty(),
        ),
        onClick = if (vm.isAdmin) ({ onFindReleases(item.toItem()) }) else null,
    ) {
        if (vm.isAdmin) {
            Box {
                IconButton(onClick = { menu = true }) { Icon(painterResource(R.drawable.ic_more_horiz), contentDescription = "更多") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    if (!item.done) {
                        DropdownMenuItem(text = { Text("立即搜索并入库") }, onClick = {
                            menu = false
                            vm.acquire(item)
                        })
                    }
                    DropdownMenuItem(text = { Text("重新统计缺集") }, onClick = {
                        menu = false
                        vm.recount(item)
                    })
                    DropdownMenuItem(text = { Text("取消订阅") }, onClick = {
                        menu = false
                        dropping = true
                    })
                }
            }
        }
    }
    if (dropping) {
        AlertDialog(
            onDismissRequest = { dropping = false },
            title = { Text("取消订阅「${item.title}」？") },
            confirmButton = {
                TextButton(onClick = {
                    dropping = false
                    vm.unsubscribe(item)
                }) { Text("取消订阅") }
            },
            dismissButton = { TextButton(onClick = { dropping = false }) { Text("保留") } },
        )
    }
}

@Composable
private fun PointsDialog(points: PointsLimits, onDismiss: () -> Unit, onSave: (Int, Int) -> Unit) {
    var release by remember { mutableStateOf(points.perRelease.toString()) }
    var day by remember { mutableStateOf(points.perDay.toString()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("自动入库的积分上限") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                NumberField("每个资源", release) { release = it }
                NumberField("每天（今天已用 ${points.spent}）", day) { day = it }
            }
        },
        confirmButton = {
            TextButton(
                enabled = release.toIntOrNull() != null && day.toIntOrNull() != null,
                onClick = { onSave(release.toInt(), day.toInt()) },
            ) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun NumberField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = { text -> onChange(text.filter(Char::isDigit).take(6)) },
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
    )
}

private val DayFormat = DateTimeFormatter.ofPattern("M月d日 EEE", Locale.SIMPLIFIED_CHINESE)

private fun dayLabel(date: String): String {
    val day = runCatching { LocalDate.parse(date) }.getOrNull() ?: return date
    return when (day) {
        LocalDate.now() -> "今天"
        LocalDate.now().plusDays(1) -> "明天"
        else -> day.format(DayFormat)
    }
}

@Composable
internal fun CalendarPane(vm: DiscoverViewModel, padding: PaddingValues) {
    // The first entry of a day carries its heading.
    val heads = remember(vm.calendar.items) { vm.calendar.items.distinctBy { it.date }.toSet() }
    PagedGrid(
        vm.calendar,
        key = { "${it.date}:${it.title}:${it.seasonNumber}:${it.episodeNumber}" },
        contentPadding = padding,
        empty = "这段时间没有更新",
        columns = GridCells.Fixed(1),
    ) { CalendarRow(it, heading = it in heads) }
}

@Composable
private fun CalendarRow(entry: CalendarEntry, heading: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (heading) Text(dayLabel(entry.date), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 8.dp))
        PosterRow(
            poster = entry.posterPath,
            title = entry.title,
            lines = listOf(
                listOfNotNull("S${entry.seasonNumber}E${entry.episodeNumber}", entry.episodeName?.takeIf { it.isNotBlank() })
                    .joinToString(" · "),
            ),
        ) {
            val (text, color) = when (entry.status) {
                "in_library" -> "已入库" to MaterialTheme.colorScheme.primary
                "missing" -> "缺集" to MaterialTheme.colorScheme.error
                else -> "" to MaterialTheme.colorScheme.onSurfaceVariant
            }
            Text(text, style = MaterialTheme.typography.labelLarge, color = color)
        }
    }
}

@Composable
internal fun RequestsPane(vm: DiscoverViewModel, padding: PaddingValues) {
    PagedGrid(vm.requests, key = { it.id }, contentPadding = padding, empty = "还没有求片", columns = RowCells) { RequestRow(it, vm) }
}

@Composable
private fun RequestRow(request: MediaRequest, vm: DiscoverViewModel) {
    val state = when (request.status) {
        "approved" -> "已批准"
        "fulfilled" -> "已入库"
        "rejected" -> "已婉拒"
        else -> "待审批"
    }
    PosterRow(
        poster = request.posterPath,
        title = request.title,
        lines = listOf(
            listOfNotNull(request.releaseYear?.toString(), kindLabel(request.mediaKind), state).joinToString(" · "),
            request.requesterUsername,
        ),
    ) {
        if (vm.isAdmin && request.status == "pending") {
            Row {
                TextButton(onClick = { vm.review(request, approve = false) }, enabled = !vm.busy) { Text("婉拒") }
                TextButton(onClick = { vm.review(request, approve = true) }, enabled = !vm.busy) { Text("批准") }
            }
        }
    }
}
