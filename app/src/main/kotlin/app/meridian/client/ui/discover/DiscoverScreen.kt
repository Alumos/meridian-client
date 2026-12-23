package app.meridian.client.ui.discover

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import app.meridian.client.R
import app.meridian.client.SignedInScope
import app.meridian.client.api.DiscoverItem
import app.meridian.client.api.ShareDrive
import app.meridian.client.api.tmdbImageUrl
import app.meridian.client.ui.LocalSignedIn
import app.meridian.client.ui.common.Badge
import app.meridian.client.ui.common.Icon
import app.meridian.client.ui.common.Notice
import app.meridian.client.ui.common.Page
import app.meridian.client.ui.common.PagedGrid
import app.meridian.client.ui.common.Segments
import app.meridian.client.ui.common.Sheet
import app.meridian.client.ui.common.TileShape
import app.meridian.client.ui.common.tappable
import coil3.compose.AsyncImage
import java.time.Year
import kotlinx.collections.immutable.toImmutableList
import ui.feice.mochi.basic.MochiBarButton
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.MochiDropdown
import ui.feice.mochi.basic.MochiItem
import ui.feice.mochi.basic.MochiSearchBar
import ui.feice.mochi.basic.MochiSheetContent
import ui.feice.mochi.basic.Text
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiScrollEdgeDefaults
import ui.feice.mochi.theme.MochiTheme

/** Titles beyond the library: charts and search, then what is tracked, airing and asked for. */
@Composable
fun DiscoverScreen(
    signedIn: SignedInScope,
    onSessionExpired: () -> Unit,
    onOpen: (itemId: String) -> Unit,
    onFindReleases: (DiscoverItem) -> Unit,
    onOpenShare: (link: String, accountId: String) -> Unit,
) {
    val vm = viewModel(key = signedIn.session.token) { DiscoverViewModel(signedIn.client, onSessionExpired) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refreshSection() }
    // One per section, so each keeps its place.
    val grids = Section.entries.associateWith { rememberLazyGridState() }
    val grid = grids.getValue(vm.section)
    val charts = vm.section == Section.Charts
    var limiting by remember { mutableStateOf(false) }
    Page(
        title = "发现",
        scrolled = MochiScrollEdgeDefaults.progress(grid),
        actions = {
            if (vm.section == Section.Subscriptions && vm.points != null) MochiBarButton("积分上限", onClick = { limiting = true })
        },
        pinnedHeight = if (charts) 112.dp else 52.dp,
        pinned = {
            Column(
                Modifier.padding(horizontal = 16.dp).widthIn(max = 640.dp).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Segments(
                    items = Sections,
                    selected = vm.section.ordinal,
                    onSelect = { vm.show(Section.entries[it]) },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (charts) {
                    MochiSearchBar(
                        query = vm.query,
                        onQueryChange = { vm.query = it },
                        placeholder = if (vm.isAdmin) "搜片，或粘贴分享链接" else "搜片",
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
    ) { padding ->
        when (vm.section) {
            Section.Charts -> Charts(vm, padding, grid, onOpenShare)
            Section.Subscriptions -> SubscriptionsPane(vm, padding, grid, onFindReleases)
            Section.Calendar -> CalendarPane(vm, padding, grid)
            Section.Requests -> RequestsPane(vm, padding, grid)
        }
    }
    Notice(vm.notice) { vm.notice = null }
    vm.points?.takeIf { limiting }?.let { PointsDialog(it, onDismiss = { limiting = false }, onSave = vm::savePoints) }
    vm.selected?.let { item ->
        ItemSheet(
            item = item,
            vm = vm,
            onDismiss = { vm.selected = null },
            onOpen = {
                vm.selected = null
                onOpen(it)
            },
            onFindReleases = {
                vm.selected = null
                onFindReleases(item)
            },
        )
    }
}

private val Sections = Section.entries.map { it.label }.toImmutableList()

@Composable
private fun Charts(vm: DiscoverViewModel, padding: PaddingValues, grid: LazyGridState, onOpenShare: (String, String) -> Unit) {
    val linkDrives = vm.linkDrives
    // The grid holds on to the poster it shows first, which would leave the rows out of sight above it.
    if (linkDrives != null) LaunchedEffect(Unit) { grid.scrollToItem(0) }
    PagedGrid(
        vm.items,
        key = { it.key },
        contentPadding = padding,
        state = grid,
        empty = vm.chartMessage ?: "没有找到作品",
        header = {
            if (linkDrives != null) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "link") {
                    LinkDrives(linkDrives) { onOpenShare(vm.query.trim(), it.accountId) }
                }
            }
            if (vm.query.isBlank()) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "charts") {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(vm.charts, key = { it.id }) {
                            MochiChip(it.label, selected = it.id == vm.chart, onClick = { vm.chooseChart(it.id) })
                        }
                    }
                }
                if (vm.chart == FILTERED) item(span = { GridItemSpan(maxLineSpan) }, key = "filters") { Filters(vm) }
            }
        },
    ) { DiscoverTile(it) { vm.selected = it } }
}

/** Where the pasted link can be opened: one row for each drive that takes it. */
@Composable
private fun LinkDrives(drives: List<ShareDrive>, onOpen: (ShareDrive) -> Unit) {
    MochiListSection {
        if (drives.isEmpty()) MochiListRow("没有能打开这个链接的网盘", enabled = false)
        drives.forEach {
            MochiListRow(
                if (it.enabled) "打开分享" else "网盘已停用",
                leading = { Icon(painterResource(R.drawable.ic_folder), contentDescription = null) },
                value = it.name,
                onClick = { onOpen(it) },
                enabled = it.enabled,
                chevron = it.enabled,
            )
        }
    }
}

@Composable
private fun Filters(vm: DiscoverViewModel) {
    val kind = vm.filters["kind"]
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        item { FilterMenu(Kinds, kind, null) { vm.filter("kind", it) } }
        item {
            val genres = if (kind == "movie") MovieGenres else SeriesGenres.filter { kind != "anime" || it.first != "16" }
            FilterMenu(genres, vm.filters["genre"], "题材") { vm.filter("genre", it) }
        }
        item { FilterMenu(Regions, vm.filters["region"], "地区") { vm.filter("region", it) } }
        item { FilterMenu(Years, vm.filters["year"], "年份") { vm.filter("year", it) } }
        item { FilterMenu(Sorts, vm.filters["sort"], null) { vm.filter("sort", it) } }
    }
}

/** A button opening a menu; [any] names the filter while it is off, `null` when it cannot be off. */
@Composable
private fun FilterMenu(options: List<Pair<String, String>>, value: String?, any: String?, onPick: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val all = if (any == null) options else listOf<Pair<String?, String>>(null to "不限") + options
    MochiDropdown(
        expanded = open,
        onExpandedChange = { open = it },
        items = remember(options, any) { all.map { MochiItem(it.second) }.toImmutableList() },
        onItemClick = { onPick(all[it].first) },
        selectedIndex = all.indexOfFirst { it.first == value },
        buttonMinHeight = 40.dp,
        buttonPadding = PaddingValues(start = 16.dp, end = 10.dp),
    ) {
        Text(options.firstOrNull { it.first == value }?.second ?: any.orEmpty(), style = MochiTheme.textStyles.labelLarge)
        Icon(painterResource(R.drawable.ic_arrow_drop_down), contentDescription = null)
    }
}

private val Kinds = listOf("movie" to "电影", "tv" to "剧集", "anime" to "动画")
private val Sorts = listOf("popular" to "按热度", "rating" to "按评分", "newest" to "按时间")
private val Years = (Year.now().value downTo 1960).map { "$it" to "$it" }
private val Regions = listOf(
    "CN" to "中国大陆", "HK" to "中国香港", "TW" to "中国台湾", "JP" to "日本", "KR" to "韩国", "US" to "美国", "GB" to "英国",
    "FR" to "法国", "DE" to "德国", "ES" to "西班牙", "IN" to "印度", "TH" to "泰国",
)
private val MovieGenres = listOf(
    "28" to "动作", "12" to "冒险", "16" to "动画", "35" to "喜剧", "80" to "犯罪", "99" to "纪录", "18" to "剧情", "10751" to "家庭",
    "14" to "奇幻", "36" to "历史", "27" to "恐怖", "10402" to "音乐", "9648" to "悬疑", "10749" to "爱情", "878" to "科幻",
    "53" to "惊悚", "10752" to "战争", "37" to "西部",
)
private val SeriesGenres = listOf(
    "10759" to "动作冒险", "16" to "动画", "35" to "喜剧", "80" to "犯罪", "99" to "纪录", "18" to "剧情", "10751" to "家庭",
    "10762" to "儿童", "9648" to "悬疑", "10764" to "真人秀", "10765" to "科幻奇幻", "10768" to "战争政治", "37" to "西部",
)

/** A poster from outside the server, loaded without the session token. */
@Composable
internal fun OutsidePoster(url: String?, modifier: Modifier) {
    AsyncImage(
        model = url,
        contentDescription = null,
        imageLoader = LocalSignedIn.current.outsideImages,
        contentScale = ContentScale.Crop,
        modifier = modifier
            .aspectRatio(2f / 3f)
            .clip(MochiTheme.shapes.large)
            .background(MochiTheme.colorScheme.surfaceContainerHigh),
    )
}

internal val DiscoverItem.poster: String? get() = posterUrl ?: tmdbImageUrl(posterPath)

@Composable
private fun DiscoverTile(item: DiscoverItem, onClick: () -> Unit) {
    Column(Modifier.tappable(TileShape, onClick = onClick), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box {
            OutsidePoster(item.poster, Modifier.fillMaxWidth())
            val state = when {
                item.inLibrary -> "已入库"
                item.subscribed -> "已订阅"
                item.requested -> "已求片"
                else -> null
            }
            state?.let { Badge(it, Modifier.align(Alignment.TopEnd).padding(6.dp), round = true) }
            item.rating?.let {
                Badge("★ $it", Modifier.align(Alignment.BottomEnd).padding(6.dp), round = false)
            }
        }
        Column {
            Text(item.title, style = MochiTheme.textStyles.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                item.releaseYear?.toString().orEmpty(),
                style = MochiTheme.textStyles.bodySmall,
                color = MochiTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

internal fun kindLabel(kind: String) = Kinds.firstOrNull { it.first == kind }?.second ?: kind

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ItemSheet(
    item: DiscoverItem,
    vm: DiscoverViewModel,
    onDismiss: () -> Unit,
    onOpen: (String) -> Unit,
    onFindReleases: () -> Unit,
) {
    Sheet(item.title, onDismiss) {
        MochiSheetContent {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                OutsidePoster(item.poster, Modifier.width(112.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val muted = MochiTheme.colorScheme.onSurfaceVariant
                    item.originalTitle?.takeIf { it != item.title }?.let {
                        Text(it, style = MochiTheme.textStyles.bodyMedium, color = muted)
                    }
                    Text(
                        listOfNotNull(
                            item.rating?.let { "★ $it" },
                            item.releaseYear?.toString(),
                            kindLabel(item.mediaKind),
                        ).joinToString("   "),
                        style = MochiTheme.textStyles.bodyMedium,
                        color = muted,
                    )
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                item.mediaItemId?.let { id -> MochiButton(onClick = { onOpen(id) }) { Text("打开") } }
                // Titles only Bangumi or a plugin knows have no TMDB id to track them by.
                val known = item.tmdbId > 0
                if (vm.isAdmin) {
                    if (item.mediaItemId == null) {
                        MochiButton(onClick = onFindReleases) { Text("找资源") }
                    } else {
                        MochiButton(onClick = onFindReleases, style = MochiButtonStyle.Tonal) { Text("找资源") }
                    }
                    if (known) {
                        MochiButton(onClick = { vm.subscribe(item) }, enabled = !item.subscribed && !vm.busy, style = MochiButtonStyle.Tonal) {
                            Text(if (item.subscribed) "已订阅" else "订阅")
                        }
                    }
                } else if (known && !item.inLibrary) {
                    MochiButton(onClick = { vm.request(item) }, enabled = !item.requested && !item.subscribed && !vm.busy) {
                        Text(if (item.requested || item.subscribed) "已求片" else "求片")
                    }
                }
            }
            item.overview?.takeIf { it.isNotBlank() }?.let { Text(it, style = MochiTheme.textStyles.bodyMedium) }
        }
    }
}
