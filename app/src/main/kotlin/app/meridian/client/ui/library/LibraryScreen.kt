package app.meridian.client.ui.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.meridian.client.R
import app.meridian.client.SignedInScope
import app.meridian.client.api.CollectionSummary
import app.meridian.client.api.ItemCard
import app.meridian.client.api.ItemSort
import app.meridian.client.api.LibraryShelf
import app.meridian.client.api.MeridianClient
import app.meridian.client.ui.common.CollectionTile
import app.meridian.client.ui.common.PagedGrid
import app.meridian.client.ui.common.Pager
import app.meridian.client.ui.common.PosterTile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

enum class Kind(val label: String, val wire: String?) {
    All("全部", null),
    Movie("电影", "movie"),
    Tv("剧集", "tv"),
    Anime("动画", "anime"),
    Collections("合集", null),
}

private val SortLabels = mapOf(
    ItemSort.Updated to "最近更新",
    ItemSort.Rating to "评分最高",
    ItemSort.Year to "年份最新",
    ItemSort.Title to "片名 A–Z",
)

@Composable
fun LibraryScreen(
    signedIn: SignedInScope,
    onSessionExpired: () -> Unit,
    onOpen: (String) -> Unit,
    onOpenCollection: (CollectionSummary) -> Unit,
    request: String?,
    onRequestHandled: () -> Unit,
) {
    val vm = viewModel(key = signedIn.session.token) { LibraryViewModel(signedIn.client, onSessionExpired) }
    LaunchedEffect(request) {
        if (request != null) {
            vm.chooseLibrary(request)
            onRequestHandled()
        }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { LibraryPicker(vm) },
                actions = { if (vm.kind != Kind.Collections) SortMenu(vm.sort, vm::chooseSort) },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(Kind.entries) { kind ->
                    FilterChip(
                        selected = kind == vm.kind,
                        onClick = { vm.chooseKind(kind) },
                        label = { Text(kind.label) },
                    )
                }
            }
            val bottom = PaddingValues(bottom = padding.calculateBottomPadding())
            if (vm.kind == Kind.Collections) {
                PagedGrid(vm.collections, key = { it.tmdbId }, contentPadding = bottom, empty = "还没有合集") {
                    CollectionTile(it, onOpenCollection)
                }
            } else {
                PagedGrid(vm.works, key = { it.id }, contentPadding = bottom, empty = "这里还没有作品") {
                    PosterTile(it, onOpen)
                }
            }
        }
    }
}

/** The title doubles as the library switch when there is more than one. */
@Composable
private fun LibraryPicker(vm: LibraryViewModel) {
    var open by remember { mutableStateOf(false) }
    val current = vm.libraries.firstOrNull { it.libraryId == vm.libraryId }
    val choosable = vm.libraries.size > 1
    Box {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = if (choosable) Modifier.clickable { open = true } else Modifier,
        ) {
            Text(current?.name ?: "片库", maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (choosable) Icon(painterResource(R.drawable.ic_arrow_drop_down), contentDescription = "选择媒体库")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text("全部媒体库") },
                trailingIcon = { RadioButton(selected = vm.libraryId == null, onClick = null) },
                onClick = {
                    open = false
                    vm.chooseLibrary(null)
                },
            )
            vm.libraries.forEach { library ->
                DropdownMenuItem(
                    text = { Text("${library.name}  ${library.totalItems}") },
                    trailingIcon = { RadioButton(selected = vm.libraryId == library.libraryId, onClick = null) },
                    onClick = {
                        open = false
                        vm.chooseLibrary(library.libraryId)
                    },
                )
            }
        }
    }
}

@Composable
private fun SortMenu(sort: ItemSort, onPick: (ItemSort) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(painterResource(R.drawable.ic_sort), contentDescription = "排序") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            SortLabels.forEach { (value, label) ->
                DropdownMenuItem(
                    text = { Text(label) },
                    trailingIcon = { RadioButton(selected = value == sort, onClick = null) },
                    onClick = {
                        open = false
                        onPick(value)
                    },
                )
            }
        }
    }
}

class LibraryViewModel(private val client: MeridianClient, onSessionExpired: () -> Unit) : ViewModel() {
    var libraries by mutableStateOf<List<LibraryShelf>>(emptyList())
        private set
    var libraryId by mutableStateOf<String?>(null)
        private set
    var kind by mutableStateOf(Kind.All)
        private set
    var sort by mutableStateOf(ItemSort.Updated)
        private set

    val works = Pager<ItemCard>(viewModelScope, onSessionExpired) { offset ->
        client.items(libraryId = libraryId, mediaKind = kind.wire, sort = sort, offset = offset).let { it.items to it.total }
    }
    val collections = Pager<CollectionSummary>(viewModelScope, onSessionExpired) { offset ->
        client.collections(offset = offset).let { it.items to it.total }
    }

    init {
        works.reset()
        viewModelScope.launch {
            try {
                libraries = client.home().libraries
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Without the list the title stays plain; works still load.
            }
        }
    }

    /** A kind other than 全部 spans every library, like the web cinema. */
    fun chooseKind(value: Kind) {
        if (value == kind) return
        kind = value
        if (value != Kind.All) libraryId = null
        if (value == Kind.Collections) {
            if (collections.total < 0) collections.reset()
        } else {
            works.reset()
        }
    }

    fun chooseLibrary(id: String?) {
        if (id == libraryId && kind == Kind.All) return
        libraryId = id
        kind = Kind.All
        works.reset()
    }

    fun chooseSort(value: ItemSort) {
        if (value == sort) return
        sort = value
        works.reset()
    }
}
