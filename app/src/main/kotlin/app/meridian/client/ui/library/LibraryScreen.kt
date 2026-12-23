package app.meridian.client.ui.library

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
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
import app.meridian.client.ui.common.BarMenu
import app.meridian.client.ui.common.CollectionTile
import app.meridian.client.ui.common.Page
import app.meridian.client.ui.common.PagedGrid
import app.meridian.client.ui.common.Pager
import app.meridian.client.ui.common.PosterTile
import app.meridian.client.ui.common.Segments
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import ui.feice.mochi.navigation.MochiScrollEdgeDefaults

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
    libraryId: String?,
    onBack: () -> Unit,
) {
    val vm = viewModel(key = signedIn.session.token) { LibraryViewModel(signedIn.client, libraryId, onSessionExpired) }
    val works = rememberLazyGridState()
    val collections = rememberLazyGridState()
    val inCollections = vm.kind == Kind.Collections
    // Another filter or order starts from the top; coming back to this page does not.
    var shown by rememberSaveable { mutableStateOf("") }
    val filter = "${vm.kind} ${vm.libraryId} ${vm.sort}"
    LaunchedEffect(filter) {
        if (shown.isNotEmpty() && shown != filter) works.scrollToItem(0)
        shown = filter
    }
    Page(
        // Empty until the names are loaded, rather than another title for a moment.
        title = if (vm.libraryId == null) "全部作品" else vm.libraries.firstOrNull { it.libraryId == vm.libraryId }?.name.orEmpty(),
        onBack = onBack,
        scrolled = MochiScrollEdgeDefaults.progress(if (inCollections) collections else works),
        actions = {
            if (vm.libraries.size > 1) {
                val ids = listOf(null) + vm.libraries.map { it.libraryId }
                BarMenu(R.drawable.ic_library, "选择媒体库", listOf("全部作品") + vm.libraries.map { it.name }, ids.indexOf(vm.libraryId)) {
                    vm.chooseLibrary(ids[it])
                }
            }
            if (!inCollections) {
                BarMenu(R.drawable.ic_sort, "排序", ItemSort.entries.map(SortLabels::getValue), vm.sort.ordinal) {
                    vm.chooseSort(ItemSort.entries[it])
                }
            }
        },
        pinnedHeight = 52.dp,
        pinned = {
            Segments(
                items = Kinds,
                selected = vm.kind.ordinal,
                onSelect = { vm.chooseKind(Kind.entries[it]) },
                modifier = Modifier.padding(horizontal = 16.dp).widthIn(max = 480.dp).fillMaxWidth(),
            )
        },
    ) { padding ->
        if (inCollections) {
            PagedGrid(vm.collections, key = { it.tmdbId }, contentPadding = padding, state = collections, empty = "还没有合集") {
                CollectionTile(it, onOpenCollection)
            }
        } else {
            PagedGrid(vm.works, key = { it.id }, contentPadding = padding, state = works, empty = "这里还没有作品") {
                PosterTile(it, onOpen)
            }
        }
    }
}

private val Kinds = Kind.entries.map { it.label }.toImmutableList()

class LibraryViewModel(private val client: MeridianClient, library: String?, onSessionExpired: () -> Unit) : ViewModel() {
    var libraries by mutableStateOf<List<LibraryShelf>>(emptyList())
        private set
    var libraryId by mutableStateOf(library)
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
