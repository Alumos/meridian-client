package app.meridian.client.ui.discover

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.meridian.client.R
import app.meridian.client.SignedInScope
import app.meridian.client.api.MeridianClient
import app.meridian.client.api.MeridianException
import app.meridian.client.api.ShareDrive
import app.meridian.client.api.ShareEntry
import app.meridian.client.api.cloudWorkspace
import app.meridian.client.api.ingestShare
import app.meridian.client.api.listShare
import app.meridian.client.api.receiveShare
import app.meridian.client.api.shareDrives
import app.meridian.client.ui.common.Icon
import app.meridian.client.ui.common.Loading
import app.meridian.client.ui.common.Page
import app.meridian.client.ui.common.pagePadding
import app.meridian.client.ui.common.tappable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiCheckbox
import ui.feice.mochi.basic.MochiTextField
import ui.feice.mochi.basic.Text
import ui.feice.mochi.navigation.MochiScrollEdgeDefaults
import ui.feice.mochi.theme.MochiTheme

/** The files of a drive share, to pick from and add to the library. */
@Composable
fun ShareScreen(
    signedIn: SignedInScope,
    link: String,
    code: String?,
    accountId: String?,
    onBack: () -> Unit,
    onSessionExpired: () -> Unit,
) {
    val vm = viewModel { ShareViewModel(signedIn.client, link, code, accountId, onSessionExpired) }
    BackHandler(vm.path.size > 1) { vm.up() }
    val list = rememberLazyListState()
    Page(
        title = vm.path.lastOrNull()?.name ?: "分享",
        onBack = { if (vm.path.size > 1) vm.up() else onBack() },
        scrolled = MochiScrollEdgeDefaults.progress(list),
    ) { padding ->
        when {
            vm.path.isEmpty() && vm.loading -> Loading()
            vm.path.isEmpty() -> CodeForm(vm)
            else -> Column(Modifier.fillMaxSize()) {
                val direction = LocalLayoutDirection.current
                val start = padding.calculateStartPadding(direction)
                val end = padding.calculateEndPadding(direction)
                LazyColumn(
                    Modifier.weight(1f).fillMaxWidth(),
                    state = list,
                    contentPadding = PaddingValues(start = start, top = padding.calculateTopPadding(), end = end),
                ) {
                    items(vm.entries, key = { it.id }) { EntryRow(it, vm) }
                    if (vm.hasMore) {
                        item {
                            Box(Modifier.fillMaxWidth().padding(12.dp), Alignment.Center) {
                                MochiButton(onClick = vm::more, enabled = !vm.loading, style = MochiButtonStyle.Tonal) { Text("加载更多") }
                            }
                        }
                    }
                }
                Actions(vm, Modifier.padding(start = start, end = end, bottom = padding.calculateBottomPadding()))
            }
        }
    }
}

/** Shown when the share did not open, most often for want of its code. */
@Composable
private fun CodeForm(vm: ShareViewModel) {
    var code by remember { mutableStateOf("") }
    Column(
        Modifier.fillMaxSize().padding(pagePadding()).padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        vm.message?.let { Text(it, style = MochiTheme.textStyles.bodyLarge) }
        MochiTextField(value = code, onValueChange = { code = it.trim() }, placeholder = "提取码", modifier = Modifier.widthIn(max = 280.dp))
        MochiButton(onClick = { vm.open(code) }) { Text("打开") }
    }
}

@Composable
private fun EntryRow(entry: ShareEntry, vm: ShareViewModel) {
    Row(
        Modifier
            .fillMaxWidth()
            .tappable(RectangleShape) { if (entry.isDir) vm.enter(entry) else vm.toggle(entry) }
            .padding(start = 20.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(
            painterResource(if (entry.isDir) R.drawable.ic_folder else R.drawable.ic_play),
            contentDescription = null,
            tint = if (entry.isDir) MochiTheme.colorScheme.primary else MochiTheme.colorScheme.onSurfaceVariant,
        )
        Column(Modifier.weight(1f)) {
            Text(entry.name, style = MochiTheme.textStyles.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (entry.sizeBytes > 0) {
                Text(
                    sizeLabel(entry.sizeBytes),
                    style = MochiTheme.textStyles.bodySmall,
                    color = MochiTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        MochiCheckbox(checked = entry.id in vm.chosen, onCheckedChange = { vm.toggle(entry) })
    }
}

/** Both ways into the library, for what is ticked or, with nothing ticked, the folder on screen. */
@Composable
private fun Actions(vm: ShareViewModel, modifier: Modifier) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        (vm.message ?: vm.obstacle)?.let {
            Text(it, style = MochiTheme.textStyles.bodyMedium, color = MochiTheme.colorScheme.onSurfaceVariant)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            val count = vm.chosen.size
            Text(
                if (count == 0) "整个目录" else "已选 $count 项",
                style = MochiTheme.textStyles.titleSmall,
                modifier = Modifier.weight(1f),
            )
            MochiButton(onClick = vm::toggleAll, style = MochiButtonStyle.Text) { Text(if (count == 0) "全选" else "清除") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val direct = vm.drive?.direct == true
            if (direct) Take("直接入库", "不占网盘空间", vm::ingest, enabled = !vm.busy, MochiButtonStyle.Filled)
            Take(
                "转存入库",
                "先存到网盘",
                vm::receive,
                enabled = !vm.busy && vm.canReceive,
                if (direct) MochiButtonStyle.Tonal else MochiButtonStyle.Filled,
            )
        }
    }
}

/** A button that also says what its way does to the drive. */
@Composable
private fun RowScope.Take(label: String, effect: String, onClick: () -> Unit, enabled: Boolean, style: MochiButtonStyle) {
    MochiButton(onClick = onClick, enabled = enabled, style = style, modifier = Modifier.weight(1f)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label)
            Text(effect, style = MochiTheme.textStyles.labelSmall)
        }
    }
}

data class Folder(val cid: String, val name: String)

class ShareViewModel(
    private val client: MeridianClient,
    private var link: String,
    private var code: String?,
    private val accountId: String?,
    private val onSessionExpired: () -> Unit,
) : ViewModel() {
    /** Folders from the top of the share down to the one shown; empty until it opened. */
    var path by mutableStateOf<List<Folder>>(emptyList())
        private set
    var entries by mutableStateOf<List<ShareEntry>>(emptyList())
        private set
    var hasMore by mutableStateOf(false)
        private set
    var loading by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)
        private set

    /** Ticked entries and the folder each is in; ticks survive moving between folders. */
    var chosen by mutableStateOf<Map<String, Folder>>(emptyMap())
        private set
    var drive by mutableStateOf<ShareDrive?>(null)
        private set

    /** The folder copies go to, which the server sorts from: empty when there is none, `null` until known. */
    private var pendingCid by mutableStateOf<String?>(null)
    private var page = 1

    /** The ids a copy takes: what is ticked, else the folder on screen. The top of a share has none, so all it lists. */
    private val picked: List<String>
        get() = when {
            chosen.isNotEmpty() -> chosen.keys.toList()
            path.size > 1 -> listOf(path.last().cid)
            hasMore -> emptyList()
            else -> entries.map { it.id }
        }

    val canReceive: Boolean get() = !pendingCid.isNullOrEmpty() && picked.isNotEmpty()

    /** Why copying is out of reach. */
    val obstacle: String?
        get() = when {
            pendingCid == "" -> "「${drive?.name}」还没有设置待整理目录，不能转存"
            hasMore && picked.isEmpty() -> "文件太多，转存前先勾选"
            else -> null
        }

    init {
        open(code)
    }

    fun open(code: String?) {
        this.code = code?.takeIf { it.isNotBlank() }
        load(null, 1) {
            if (drive != null) return@load
            val found = client.shareDrives().firstOrNull {
                if (accountId != null) it.accountId == accountId else it.enabled && it.shareIn(link) != null
            } ?: throw MeridianException(0, "", "没有能打开这个链接的网盘")
            link = found.shareIn(link) ?: link
            drive = found
            viewModelScope.launch {
                // One of another account is no use here.
                pendingCid = runCatching { client.cloudWorkspace(found.accountId) }.getOrNull()
                    ?.takeIf { it.accountId == null || it.accountId == found.accountId }
                    ?.pendingCid?.takeIf { it != "0" }.orEmpty()
            }
        }
    }

    fun enter(entry: ShareEntry) = load(path + Folder(entry.id, entry.name), 1)

    fun up() = load(path.dropLast(1), 1)

    fun more() = load(path, page + 1)

    /** Shows page [wanted] of the last folder of [target], or of the share's top when `null`. */
    private fun load(target: List<Folder>?, wanted: Int, before: suspend () -> Unit = {}) {
        if (loading) return
        loading = true
        message = null
        viewModelScope.launch {
            try {
                before()
                val listing = client.listShare(drive?.accountId.orEmpty(), link, code, target?.last()?.cid ?: "0", wanted)
                code = code ?: listing.receiveCode
                path = target ?: listOf(Folder("0", listing.title?.takeIf { it.isNotBlank() } ?: "分享"))
                entries = if (wanted == 1) listing.entries else (entries + listing.entries).distinctBy { it.id }
                page = wanted
                hasMore = listing.entries.isNotEmpty() && entries.size < listing.total
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = explain(e)
            } finally {
                loading = false
            }
        }
    }

    fun toggle(entry: ShareEntry) {
        chosen = if (entry.id in chosen) chosen - entry.id else chosen + (entry.id to path.last())
    }

    /** Ticks all that is listed, or takes every tick back. */
    fun toggleAll() {
        chosen = if (chosen.isEmpty()) entries.associate { it.id to path.last() } else emptyMap()
    }

    fun ingest() = act { account ->
        val groups = if (chosen.isEmpty()) mapOf(path.last() to emptyList()) else chosen.entries.groupBy({ it.value }, { it.key })
        val saved = groups.map { (folder, files) ->
            client.ingestShare(account, link, code, folder.cid, folder.name.takeIf { folder.cid != "0" }, files)
        }
        if (saved.any { it }) "分享会过期，已改为转存到网盘再入库" else "已开始入库"
    }

    fun receive() = act { account ->
        client.receiveShare(account, link, code, picked, pendingCid.orEmpty(), organize = true)
        "已转存，正在整理入库"
    }

    /** Runs [block] with the account, then shows what it returns. */
    private fun act(block: suspend (accountId: String) -> String) {
        val account = drive?.accountId ?: return
        if (busy) return
        busy = true
        message = null
        viewModelScope.launch {
            try {
                val done = block(account)
                chosen = emptyMap()
                message = done
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = explain(e)
            } finally {
                busy = false
            }
        }
    }

    private fun explain(e: Exception): String {
        if (e is MeridianException && e.status == 401) onSessionExpired()
        return failureText(e)
    }
}
