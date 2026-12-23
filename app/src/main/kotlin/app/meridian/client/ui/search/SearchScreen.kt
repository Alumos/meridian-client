package app.meridian.client.ui.search

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.meridian.client.SignedInScope
import app.meridian.client.api.CollectionSummary
import app.meridian.client.api.ItemCard
import app.meridian.client.api.MeridianClient
import app.meridian.client.ui.common.CollectionTile
import app.meridian.client.ui.common.Page
import app.meridian.client.ui.common.PagedGrid
import app.meridian.client.ui.common.Pager
import app.meridian.client.ui.common.PosterTile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import ui.feice.mochi.basic.MochiSearchBar
import ui.feice.mochi.basic.Text
import ui.feice.mochi.navigation.MochiScrollEdgeDefaults
import ui.feice.mochi.theme.MochiTheme

@Composable
fun SearchScreen(
    signedIn: SignedInScope,
    onSessionExpired: () -> Unit,
    onOpen: (String) -> Unit,
    onOpenCollection: (CollectionSummary) -> Unit,
) {
    val vm = viewModel(key = signedIn.session.token) { SearchViewModel(signedIn.client, onSessionExpired) }
    val focus = remember { FocusRequester() }
    // Only the first visit opens the keyboard; coming back from a result keeps the list in view.
    var focused by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!focused) {
            focus.requestFocus()
            focused = true
        }
    }
    val grid = rememberLazyGridState()
    Page(
        title = "搜索",
        scrolled = MochiScrollEdgeDefaults.progress(grid),
        pinnedHeight = 60.dp,
        pinned = {
            MochiSearchBar(
                query = vm.query,
                onQueryChange = { vm.query = it },
                placeholder = "片名、原名",
                modifier = Modifier.padding(horizontal = 16.dp).widthIn(max = 640.dp).fillMaxWidth().focusRequester(focus),
            )
        },
    ) { padding ->
        if (vm.searched.isEmpty()) return@Page
        // Works usually answer first; when the collections row lands above them, show it.
        var shown by rememberSaveable { mutableStateOf("") }
        val results = "${vm.searched} ${vm.collections.isNotEmpty()}"
        LaunchedEffect(results) {
            if (shown != results) grid.scrollToItem(0)
            shown = results
        }
        PagedGrid(
            vm.works,
            key = { it.id },
            contentPadding = padding,
            empty = if (vm.collections.isEmpty()) "没有找到「${vm.searched}」" else null,
            state = grid,
            header = {
                if (vm.collections.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }, key = "collections") {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Heading("合集")
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                items(vm.collections, key = { it.tmdbId }) {
                                    CollectionTile(it, onOpenCollection, Modifier.width(112.dp))
                                }
                            }
                        }
                    }
                    if (vm.works.items.isNotEmpty()) {
                        item(span = { GridItemSpan(maxLineSpan) }, key = "works") { Heading("作品") }
                    }
                }
            },
        ) { PosterTile(it, onOpen) }
    }
}

@Composable
private fun Heading(text: String) {
    Text(text, style = MochiTheme.textStyles.titleMedium)
}

@OptIn(FlowPreview::class)
class SearchViewModel(private val client: MeridianClient, onSessionExpired: () -> Unit) : ViewModel() {
    var query by mutableStateOf("")
    /** The text the results belong to, trimmed; empty shows nothing. */
    var searched by mutableStateOf("")
        private set
    var collections by mutableStateOf<List<CollectionSummary>>(emptyList())
        private set

    val works = Pager<ItemCard>(viewModelScope, onSessionExpired) { offset ->
        client.items(query = searched, offset = offset).let { it.items to it.total }
    }

    init {
        viewModelScope.launch {
            snapshotFlow { query }
                .map { it.trim() }
                .debounce(SEARCH_DELAY_MS)
                .distinctUntilChanged()
                .collectLatest { text ->
                    searched = text
                    collections = emptyList()
                    if (text.isEmpty()) {
                        works.clear()
                        return@collectLatest
                    }
                    works.reset()
                    collections = try {
                        client.collections(query = text, limit = COLLECTION_LIMIT).items
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        emptyList()
                    }
                }
        }
    }

    private companion object {
        const val SEARCH_DELAY_MS = 300L
        const val COLLECTION_LIMIT = 20
    }
}

