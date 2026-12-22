package app.meridian.client.ui.discover

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.meridian.client.R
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
import app.meridian.client.ui.LocalBottomBar
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.util.Locale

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
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(vm.notice) {
        vm.notice?.let {
            vm.notice = null
            snackbar.showSnackbar(it)
        }
    }
    LaunchedEffect(vm.share) {
        vm.share?.let {
            vm.share = null
            onOpenShare(it.link.orEmpty(), it.receiveCode, it.accountId)
        }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(item.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "返回") }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar, Modifier.padding(bottom = LocalBottomBar.current)) },
    ) { padding ->
        val sources = vm.sources
        when {
            sources != null -> Column(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())) {
                Offers(vm, sources, padding.calculateBottomPadding())
            }
            vm.error != null -> Column(
                Modifier.fillMaxSize().padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(vm.error.orEmpty(), style = MaterialTheme.typography.bodyLarge)
                Button(onClick = vm::load) { Text("重试") }
            }
            else -> Box(Modifier.fillMaxSize(), Alignment.Center) { LoadingIndicator() }
        }
    }
    vm.picking?.let { FilePicker(it, vm) }
}

@Composable
private fun Offers(vm: ReleasesViewModel, sources: List<ReleaseSource>, bottom: androidx.compose.ui.unit.Dp) {
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        item { FilterChip(selected = vm.source == null, onClick = { vm.source = null }, label = { Text("全部") }) }
        items(sources, key = { it.instanceId }) {
            FilterChip(
                selected = vm.source == it.instanceId,
                onClick = { vm.source = it.instanceId },
                label = { Text("${it.name} ${it.releases.size}") },
            )
        }
    }
    val shown = sources.filter { vm.source == null || it.instanceId == vm.source }
    // Offers that match the title first; the rest stay, dimmed, in case the match was wrong.
    val offers = remember(shown) {
        shown.flatMap { source -> source.found.map { Offer(source, it) } }.sortedByDescending { it.release.matched }
    }
    LazyColumn(contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = bottom + LocalBottomBar.current + 24.dp)) {
        items(shown.filter { it.error != null }) {
            Text(
                "${it.name}：${it.error}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(vertical = 10.dp),
            )
        }
        items(offers) {
            OfferRow(it, vm)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        }
        if (offers.isEmpty()) {
            item {
                Box(Modifier.fillMaxWidth().padding(48.dp), Alignment.Center) {
                    Text("没有找到资源", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
            Text(release.title, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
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
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        val label = when {
            offer.key in vm.taken -> "已提交"
            vm.confirming == offer.key -> release.cost?.let { "花 $it 积分" } ?: "确认花积分"
            release.expandable -> "选集"
            release.delivery == Release.Delivery.Rapid -> "秒传"
            release.delivery == Release.Delivery.Share -> "入库"
            else -> "下载"
        }
        if (vm.confirming == offer.key) {
            Button(onClick = { vm.take(offer) }, enabled = vm.busy == null) { Text(label) }
        } else {
            FilledTonalButton(onClick = { vm.take(offer) }, enabled = vm.busy == null && offer.key !in vm.taken) {
                Text(if (vm.busy == offer.key) "…" else label)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FilePicker(picking: Picking, vm: ReleasesViewModel) {
    var chosen by remember(picking) { mutableStateOf(picking.files.map { it.sha1 }.toSet()) }
    ModalBottomSheet(onDismissRequest = { vm.picking = null }) {
        LazyColumn(Modifier.weight(1f, fill = false)) {
            item {
                Row(
                    Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(picking.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = {
                        chosen = if (chosen.size == picking.files.size) emptySet() else picking.files.map { it.sha1 }.toSet()
                    }) { Text(if (chosen.size == picking.files.size) "全不选" else "全选") }
                }
            }
            items(picking.files, key = { it.sha1 }) { file ->
                val flip = { chosen = if (file.sha1 in chosen) chosen - file.sha1 else chosen + file.sha1 }
                Row(
                    Modifier.fillMaxWidth().clickable(onClick = flip).padding(horizontal = 24.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Checkbox(checked = file.sha1 in chosen, onCheckedChange = null)
                    Column(Modifier.weight(1f)) {
                        Text(file.fileName, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(
                            listOfNotNull(sizeLabel(file.sizeBytes), file.points?.takeIf { it > 0 }?.let { "$it 积分" }).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        val points = picking.files.filter { it.sha1 in chosen }.sumOf { it.points ?: 0 }
        Button(
            onClick = { vm.takeFiles(picking, chosen) },
            enabled = chosen.isNotEmpty() && vm.busy == null,
            modifier = Modifier.fillMaxWidth().padding(24.dp),
        ) {
            val cost = picking.offer.release.cost
            Text(
                "入库 ${chosen.size} 个" + when {
                    points > 0 -> " · $points 积分"
                    cost == null -> " · 积分未标明"
                    cost > 0 -> " · $cost 积分"
                    else -> ""
                },
            )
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
