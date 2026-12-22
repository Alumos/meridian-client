package app.meridian.client.ui.discover

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
import app.meridian.client.api.isShareLink
import app.meridian.client.api.tmdbImageUrl
import app.meridian.client.ui.LocalBottomBar
import app.meridian.client.ui.LocalSignedIn
import app.meridian.client.ui.common.Badge
import app.meridian.client.ui.common.PagedGrid
import app.meridian.client.ui.common.SearchField
import app.meridian.client.ui.common.TileShape
import coil3.compose.AsyncImage
import java.time.Year
import java.util.Locale

/** Titles beyond the library: charts and search, then what is tracked, airing and asked for. */
@Composable
fun DiscoverScreen(
    signedIn: SignedInScope,
    onSessionExpired: () -> Unit,
    onOpen: (itemId: String) -> Unit,
    onFindReleases: (DiscoverItem) -> Unit,
    onOpenShare: (link: String) -> Unit,
) {
    val vm = viewModel(key = signedIn.session.token) { DiscoverViewModel(signedIn.client, onSessionExpired) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refreshSection() }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(vm.notice) {
        vm.notice?.let {
            vm.notice = null
            snackbar.showSnackbar(it)
        }
    }
    Scaffold(
        topBar = {
            SecondaryTabRow(
                selectedTabIndex = vm.section.ordinal,
                containerColor = Color.Transparent,
                modifier = Modifier.statusBarsPadding(),
            ) {
                Section.entries.forEach {
                    Tab(selected = it == vm.section, onClick = { vm.show(it) }, text = { Text(it.label) })
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar, Modifier.padding(bottom = LocalBottomBar.current)) },
    ) { padding ->
        when (vm.section) {
            Section.Charts -> Charts(vm, padding, onOpenShare)
            Section.Subscriptions -> SubscriptionsPane(vm, padding, onFindReleases)
            Section.Calendar -> CalendarPane(vm, padding)
            Section.Requests -> RequestsPane(vm, padding)
        }
    }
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

@Composable
private fun Charts(vm: DiscoverViewModel, padding: PaddingValues, onOpenShare: (String) -> Unit) {
    Column(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())) {
        SearchField(
            value = vm.query,
            onValueChange = { vm.query = it },
            placeholder = if (vm.isAdmin) "搜片，或粘贴分享链接" else "搜片",
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
        )
        if (vm.isAdmin && isShareLink(vm.query)) {
            Button(onClick = { onOpenShare(vm.query.trim()) }, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text("打开分享") }
            return@Column
        }
        if (vm.query.isBlank()) {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(vm.charts, key = { it.id }) {
                    FilterChip(selected = it.id == vm.chart, onClick = { vm.chooseChart(it.id) }, label = { Text(it.label) })
                }
            }
            if (vm.chart == FILTERED) Filters(vm)
        }
        PagedGrid(
            vm.items,
            key = { it.key },
            contentPadding = PaddingValues(bottom = padding.calculateBottomPadding()),
            empty = vm.chartMessage ?: "没有找到作品",
        ) { DiscoverTile(it) { vm.selected = it } }
    }
}

@Composable
private fun Filters(vm: DiscoverViewModel) {
    val kind = vm.filters["kind"]
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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

/** A chip opening a menu; [any] names the filter while it is off, `null` when it cannot be off. */
@Composable
private fun FilterMenu(options: List<Pair<String, String>>, value: String?, any: String?, onPick: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        FilterChip(
            selected = any != null && value != null,
            onClick = { open = true },
            label = { Text(options.firstOrNull { it.first == value }?.second ?: any.orEmpty()) },
            trailingIcon = { Icon(painterResource(R.drawable.ic_arrow_drop_down), contentDescription = null) },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            val all = if (any == null) options else listOf<Pair<String?, String>>(null to "不限") + options
            all.forEach { (id, label) ->
                DropdownMenuItem(text = { Text(label) }, onClick = {
                    open = false
                    onPick(id)
                })
            }
        }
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
            .clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
    )
}

internal val DiscoverItem.poster: String? get() = posterUrl ?: tmdbImageUrl(posterPath)

@Composable
private fun DiscoverTile(item: DiscoverItem, onClick: () -> Unit) {
    Column(Modifier.clip(TileShape).clickable(onClick = onClick), verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
                Badge("★ " + String.format(Locale.ROOT, "%.1f", it), Modifier.align(Alignment.BottomEnd).padding(6.dp), round = false)
            }
        }
        Column {
            Text(item.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                item.releaseYear?.toString().orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

internal fun kindLabel(kind: String) = Kinds.firstOrNull { it.first == kind }?.second ?: kind

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ItemSheet(
    item: DiscoverItem,
    vm: DiscoverViewModel,
    onDismiss: () -> Unit,
    onOpen: (String) -> Unit,
    onFindReleases: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                OutsidePoster(item.poster, Modifier.width(112.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(item.title, style = MaterialTheme.typography.titleLarge)
                    val muted = MaterialTheme.colorScheme.onSurfaceVariant
                    item.originalTitle?.takeIf { it != item.title }?.let {
                        Text(it, style = MaterialTheme.typography.bodyMedium, color = muted)
                    }
                    Text(
                        listOfNotNull(
                            item.rating?.let { "★ " + String.format(Locale.ROOT, "%.1f", it) },
                            item.releaseYear?.toString(),
                            kindLabel(item.mediaKind),
                        ).joinToString("   "),
                        style = MaterialTheme.typography.bodyMedium,
                        color = muted,
                    )
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                item.mediaItemId?.let { id -> Button(onClick = { onOpen(id) }) { Text("打开") } }
                // Titles only Bangumi or a plugin knows have no TMDB id to track them by.
                val known = item.tmdbId > 0
                if (vm.isAdmin) {
                    if (item.mediaItemId == null) {
                        Button(onClick = onFindReleases) { Text("找资源") }
                    } else {
                        FilledTonalButton(onClick = onFindReleases) { Text("找资源") }
                    }
                    if (known) {
                        FilledTonalButton(onClick = { vm.subscribe(item) }, enabled = !item.subscribed && !vm.busy) {
                            Text(if (item.subscribed) "已订阅" else "订阅")
                        }
                    }
                } else if (known && !item.inLibrary) {
                    Button(onClick = { vm.request(item) }, enabled = !item.requested && !item.subscribed && !vm.busy) {
                        Text(if (item.requested || item.subscribed) "已求片" else "求片")
                    }
                }
            }
            item.overview?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        }
    }
}
