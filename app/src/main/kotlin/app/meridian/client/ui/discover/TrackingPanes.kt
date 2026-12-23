package app.meridian.client.ui.discover

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import app.meridian.client.ui.common.Field
import app.meridian.client.ui.common.Icon
import app.meridian.client.ui.common.PagedGrid
import app.meridian.client.ui.common.tappable
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiIconDropdown
import ui.feice.mochi.basic.MochiItem
import ui.feice.mochi.basic.MochiProgressBar
import ui.feice.mochi.basic.Text
import ui.feice.mochi.theme.MochiTheme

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
            .then(if (onClick != null) Modifier.tappable(MochiTheme.shapes.large, onClick = onClick) else Modifier),
    ) {
        OutsidePoster(tmdbImageUrl(poster), Modifier.width(60.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = MochiTheme.textStyles.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            lines.filter { it.isNotBlank() }.forEach {
                Text(
                    it,
                    style = MochiTheme.textStyles.bodySmall,
                    color = MochiTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        end()
    }
}

@Composable
internal fun SubscriptionsPane(vm: DiscoverViewModel, padding: PaddingValues, grid: LazyGridState, onFindReleases: (DiscoverItem) -> Unit) {
    var limits by remember { mutableStateOf(false) }
    PagedGrid(
        vm.subscriptions,
        key = { it.id },
        contentPadding = padding,
        state = grid,
        empty = "还没有订阅",
        columns = RowCells,
        header = {
            if (vm.isAdmin) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "limits") {
                    Box(Modifier.fillMaxWidth(), Alignment.CenterEnd) {
                        MochiButton(
                            onClick = {
                                vm.loadPoints()
                                limits = true
                            },
                            style = MochiButtonStyle.Text,
                        ) { Text("积分上限") }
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
            style = MochiTheme.textStyles.titleSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        MochiProgressBar((download.progress / 100).toFloat().coerceIn(0f, 1f), Modifier.fillMaxWidth())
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
            val actions = listOfNotNull(
                ("立即搜索并入库" to { vm.acquire(item) }).takeUnless { item.done },
                "重新统计缺集" to { vm.recount(item) },
                "取消订阅" to { dropping = true },
            )
            MochiIconDropdown(
                expanded = menu,
                onExpandedChange = { menu = it },
                items = actions.map { (label, _) -> MochiItem(label, destructive = label == actions.last().first) }.toImmutableList(),
                onItemClick = { actions[it].second() },
            ) { Icon(painterResource(R.drawable.ic_more_horiz), contentDescription = "更多") }
        }
    }
    MochiDialog(
        visible = dropping,
        onDismissRequest = { dropping = false },
        title = "取消订阅「${item.title}」？",
        actions = persistentListOf(
            MochiDialogAction("保留", MochiDialogActionRole.Cancel) { dropping = false },
            MochiDialogAction("取消订阅", MochiDialogActionRole.Destructive) {
                dropping = false
                vm.unsubscribe(item)
            },
        ),
    )
}

@Composable
private fun PointsDialog(points: PointsLimits, onDismiss: () -> Unit, onSave: (Int, Int) -> Unit) {
    var release by remember { mutableStateOf(points.perRelease.toString()) }
    var day by remember { mutableStateOf(points.perDay.toString()) }
    val number = KeyboardOptions(keyboardType = KeyboardType.Number)
    val digits: (String) -> String = { it.filter(Char::isDigit).take(6) }
    MochiDialog(
        visible = true,
        onDismissRequest = onDismiss,
        title = "自动入库的积分上限",
        actions = persistentListOf(
            MochiDialogAction("取消", MochiDialogActionRole.Cancel, onClick = onDismiss),
            MochiDialogAction(
                "保存",
                MochiDialogActionRole.Primary,
                enabled = release.toIntOrNull() != null && day.toIntOrNull() != null,
            ) { onSave(release.toInt(), day.toInt()) },
        ),
    ) {
        Field("每个资源", release, { release = digits(it) }, keyboard = number)
        Spacer(Modifier.height(12.dp))
        Field("每天（今天已用 ${points.spent}）", day, { day = digits(it) }, keyboard = number)
    }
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
internal fun CalendarPane(vm: DiscoverViewModel, padding: PaddingValues, grid: LazyGridState) {
    // The first entry of a day carries its heading.
    val heads = remember(vm.calendar.items) { vm.calendar.items.distinctBy { it.date }.toSet() }
    PagedGrid(
        vm.calendar,
        key = { "${it.date}:${it.title}:${it.seasonNumber}:${it.episodeNumber}" },
        contentPadding = padding,
        state = grid,
        empty = "这段时间没有更新",
        columns = GridCells.Fixed(1),
    ) { CalendarRow(it, heading = it in heads) }
}

@Composable
private fun CalendarRow(entry: CalendarEntry, heading: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (heading) Text(dayLabel(entry.date), style = MochiTheme.textStyles.titleLarge, modifier = Modifier.padding(top = 8.dp))
        PosterRow(
            poster = entry.posterPath,
            title = entry.title,
            lines = listOf(
                listOfNotNull("S${entry.seasonNumber}E${entry.episodeNumber}", entry.episodeName?.takeIf { it.isNotBlank() })
                    .joinToString(" · "),
            ),
        ) {
            val (text, color) = when (entry.status) {
                "in_library" -> "已入库" to MochiTheme.colorScheme.primary
                "missing" -> "缺集" to MochiTheme.colorScheme.error
                else -> "" to MochiTheme.colorScheme.onSurfaceVariant
            }
            Text(text, style = MochiTheme.textStyles.labelLarge, color = color)
        }
    }
}

@Composable
internal fun RequestsPane(vm: DiscoverViewModel, padding: PaddingValues, grid: LazyGridState) {
    PagedGrid(vm.requests, key = { it.id }, contentPadding = padding, state = grid, empty = "还没有求片", columns = RowCells) { RequestRow(it, vm) }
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
                MochiButton(onClick = { vm.review(request, approve = false) }, enabled = !vm.busy, style = MochiButtonStyle.Text) { Text("婉拒") }
                MochiButton(onClick = { vm.review(request, approve = true) }, enabled = !vm.busy, style = MochiButtonStyle.Text) { Text("批准") }
            }
        }
    }
}
