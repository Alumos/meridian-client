package app.meridian.client.ui.discover

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.meridian.client.SignedInScope
import app.meridian.client.api.DiscoverItem
import app.meridian.client.api.MeridianClient
import app.meridian.client.api.MeridianException
import app.meridian.client.api.RapidFile
import app.meridian.client.api.Release
import app.meridian.client.api.ReleaseSource
import app.meridian.client.api.TakeOutcome
import app.meridian.client.api.previewRapid
import app.meridian.client.api.searchReleases
import app.meridian.client.api.takeRelease
import app.meridian.client.ui.common.Failure
import app.meridian.client.ui.common.Loading
import app.meridian.client.ui.common.Notice
import app.meridian.client.ui.common.Page
import app.meridian.client.ui.common.Sheet
import app.meridian.client.ui.common.plus
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import ui.feice.mochi.basic.MochiBarButton
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.MochiHorizontalDivider
import ui.feice.mochi.basic.MochiSheetContent
import ui.feice.mochi.basic.Text
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiScrollEdgeDefaults
import ui.feice.mochi.theme.MochiTheme

/** What the sources offer for one title, to add to the library. */
@Composable
fun ReleasesScreen(
    signedIn: SignedInScope,
    item: DiscoverItem,
    onBack: () -> Unit,
    onSessionExpired: () -> Unit,
    onOpenShare: (link: String, code: String?, accountId: String?) -> Unit,
) {
    val vm = viewModel { ReleasesViewModel(signedIn.client, item, onSessionExpired) }
    LaunchedEffect(vm.share) {
        vm.share?.let {
            vm.share = null
            onOpenShare(it.link.orEmpty(), it.receiveCode, it.accountId)
        }
    }
    val list = rememberLazyListState()
    val sources = vm.sources
    Page(
        item.title,
        onBack,
        MochiScrollEdgeDefaults.progress(list),
        pinnedHeight = if (sources == null) 0.dp else 52.dp,
        pinned = {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                item { MochiChip("全部", selected = vm.source == null, onClick = { vm.source = null }) }
                items(sources.orEmpty(), key = { it.instanceId }) {
                    MochiChip("${it.name} ${it.releases.size}", selected = vm.source == it.instanceId, onClick = { vm.source = it.instanceId })
                }
            }
        },
    ) { padding ->
        when {
            sources != null -> Offers(vm, sources, list, padding)
            vm.error != null -> Failure(vm.error.orEmpty(), onRetry = vm::load)
            else -> Loading()
        }
    }
    Notice(vm.notice) { vm.notice = null }
    vm.picking?.let { FilePicker(it, vm) }
}

@Composable
private fun Offers(vm: ReleasesViewModel, sources: List<ReleaseSource>, list: LazyListState, padding: PaddingValues) {
    val shown = remember(sources, vm.source) { sources.filter { vm.source == null || it.instanceId == vm.source } }
    // Offers that match the title first; the rest stay, dimmed, in case the match was wrong.
    val offers = remember(shown) {
        shown.flatMap { source -> source.found.map { Offer(source, it) } }.sortedByDescending { it.release.matched }
    }
    LazyColumn(state = list, contentPadding = padding.plus(horizontal = 20.dp, top = 8.dp, bottom = 24.dp)) {
        items(shown.filter { it.error != null }) {
            Text(
                "${it.name}：${it.error}",
                style = MochiTheme.textStyles.bodyMedium,
                color = MochiTheme.colorScheme.error,
                modifier = Modifier.padding(vertical = 10.dp),
            )
        }
        items(offers) {
            OfferRow(it, vm)
            MochiHorizontalDivider()
        }
        if (offers.isEmpty()) {
            item {
                Box(Modifier.fillMaxWidth().padding(48.dp), Alignment.Center) {
                    Text("没有找到资源", style = MochiTheme.textStyles.bodyLarge, color = MochiTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun OfferRow(offer: Offer, vm: ReleasesViewModel) {
    val release = offer.release
    Row(
        Modifier.fillMaxWidth().padding(vertical = 12.dp).alpha(if (release.matched) 1f else 0.5f),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(release.title, style = MochiTheme.textStyles.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(
                    release.sizeBytes?.takeIf { it > 0 }?.let(::sizeLabel),
                    release.fileCount?.takeIf { it > 1 }?.let { "$it 集" },
                    release.resolution,
                    release.subtitle,
                    release.seeders?.let { "$it 做种" },
                    when (val cost = release.cost) {
                        0 -> null
                        null -> "积分未标明"
                        else -> "$cost 积分"
                    },
                ).joinToString(" · "),
                style = MochiTheme.textStyles.bodySmall,
                color = MochiTheme.colorScheme.onSurfaceVariant,
            )
        }
        val label = when {
            offer.key in vm.taken -> "已提交"
            vm.confirming == offer.key -> release.cost?.let { "花 $it 积分" } ?: "确认花积分"
            release.expandable -> "选集"
            release.delivery == Release.Delivery.Rapid -> "秒传入库"
            release.delivery == Release.Delivery.Share -> "打开分享"
            else -> "下载入库"
        }
        MochiButton(
            onClick = { vm.take(offer) },
            enabled = vm.busy == null && offer.key !in vm.taken,
            style = if (vm.confirming == offer.key) MochiButtonStyle.Filled else MochiButtonStyle.Tonal,
            contentPadding = PaddingValues(horizontal = 18.dp),
            minHeight = 40.dp,
        ) { Text(if (vm.busy == offer.key) "…" else label) }
    }
}

/** Which files of a pack to add; what they cost stands over the list. */
@Composable
private fun FilePicker(picking: Picking, vm: ReleasesViewModel) {
    var chosen by remember(picking) { mutableStateOf(picking.files.map { it.sha1 }.toSet()) }
    val all = chosen.size == picking.files.size
    val points = picking.files.filter { it.sha1 in chosen }.sumOf { it.points ?: 0 }
    val cost = picking.offer.release.cost
    val price = when {
        points > 0 -> "$points 积分"
        cost == null -> "积分未标明"
        cost > 0 -> "$cost 积分"
        else -> null
    }
    Sheet(
        picking.title,
        onDismiss = { vm.picking = null },
        action = { MochiBarButton("入库", onClick = { vm.takeFiles(picking, chosen) }, enabled = chosen.isNotEmpty() && vm.busy == null) },
    ) {
        MochiSheetContent {
            MochiListSection(header = listOfNotNull("已选 ${chosen.size} 个", price).joinToString(" · ")) {
                MochiListRow(
                    if (all) "全不选" else "全选",
                    onClick = { chosen = if (all) emptySet() else picking.files.map { it.sha1 }.toSet() },
                )
                picking.files.forEach { file ->
                    MochiListRow(
                        file.fileName,
                        subtitle = listOfNotNull(sizeLabel(file.sizeBytes), file.points?.takeIf { it > 0 }?.let { "$it 积分" }).joinToString(" · "),
                        onClick = { chosen = if (file.sha1 in chosen) chosen - file.sha1 else chosen + file.sha1 },
                        checked = file.sha1 in chosen,
                    )
                }
            }
        }
    }
}

internal fun sizeLabel(bytes: Long): String {
    val gb = bytes / 1e9
    return if (gb >= 1) String.format(Locale.ROOT, "%.1f GB", gb) else String.format(Locale.ROOT, "%.0f MB", bytes / 1e6)
}

data class Offer(val source: ReleaseSource, val release: Release) {
    val key: String get() = "${source.instanceId}:${release.id}"
}

data class Picking(val offer: Offer, val title: String, val files: List<RapidFile>)

class ReleasesViewModel(
    private val client: MeridianClient,
    private val item: DiscoverItem,
    private val onSessionExpired: () -> Unit,
) : ViewModel() {
    var sources by mutableStateOf<List<ReleaseSource>?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    /** Only this source's offers, all when `null`. */
    var source by mutableStateOf<String?>(null)

    /** The offer whose cost was shown and waits for a second tap. */
    var confirming by mutableStateOf<String?>(null)
        private set
    var busy by mutableStateOf<String?>(null)
        private set
    var taken by mutableStateOf<Set<String>>(emptySet())
        private set
    var picking by mutableStateOf<Picking?>(null)
    var notice by mutableStateOf<String?>(null)

    /** A share to open for importing. */
    var share by mutableStateOf<TakeOutcome?>(null)

    init {
        load()
    }

    fun load() {
        error = null
        viewModelScope.launch {
            try {
                sources = client.searchReleases(item)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = explain(e)
            }
        }
    }

    /** Several files open the picker, points ask once more, everything else goes ahead. */
    fun take(offer: Offer) {
        val release = offer.release
        when {
            release.expandable -> run(offer) {
                val preview = client.previewRapid(offer.source.instanceId, release, item)
                when (preview.kind) {
                    "share" -> share = TakeOutcome("share", link = preview.url)
                    "rapid" if preview.files.isNotEmpty() ->
                        picking = Picking(offer, preview.folderName ?: release.title, preview.files)
                    else -> confirmOrTake(offer)
                }
            }
            else -> run(offer) { confirmOrTake(offer) }
        }
    }

    private suspend fun confirmOrTake(offer: Offer) {
        if (offer.release.cost != 0 && confirming != offer.key) {
            confirming = offer.key
            return
        }
        confirming = null
        finish(offer, client.takeRelease(offer.source.instanceId, offer.release, item))
    }

    fun takeFiles(picking: Picking, chosen: Set<String>) {
        val files = picking.files.map { it.sha1 }.filter { it in chosen }
        run(picking.offer) {
            finish(picking.offer, client.takeRelease(picking.offer.source.instanceId, picking.offer.release, item, files))
            this.picking = null
        }
    }

    private fun finish(offer: Offer, outcome: TakeOutcome) {
        if (outcome.kind == "share") {
            share = outcome
            return
        }
        taken = taken + offer.key
        notice = when (outcome.kind) {
            "rapid" -> "正在秒传 ${outcome.fileCount} 个文件"
            else -> "已交给 ${outcome.downloader ?: "下载器"}"
        }
    }

    private fun run(offer: Offer, block: suspend () -> Unit) {
        if (busy != null) return
        busy = offer.key
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                notice = explain(e)
            } finally {
                busy = null
            }
        }
    }

    private fun explain(e: Exception): String {
        if (e is MeridianException && e.status == 401) onSessionExpired()
        return failureText(e)
    }
}
