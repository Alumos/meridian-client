package app.meridian.client.ui.search

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.meridian.client.R
import app.meridian.client.SignedInScope
import app.meridian.client.api.CollectionSummary
import app.meridian.client.api.ItemCard
import app.meridian.client.api.MeridianClient
import app.meridian.client.ui.common.CollectionTile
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

@Composable
fun SearchScreen(
    signedIn: SignedInScope,
    onSessionExpired: () -> Unit,
    onOpen: (String) -> Unit,
    onOpenCollection: (CollectionSummary) -> Unit,
) {
    val vm = viewModel(key = signedIn.session.token) { SearchViewModel(signedIn.client, onSessionExpired) }
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = remember { FocusRequester() }
    // Only the first visit opens the keyboard; coming back from a result keeps the list in view.
    var focused by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!focused) {
            focus.requestFocus()
            focused = true
        }
    }
    Scaffold(
        topBar = {
            TextField(
                value = vm.query,
                onValueChange = { vm.query = it },
                placeholder = { Text("片名、原名") },
                leadingIcon = { Icon(painterResource(R.drawable.ic_search), contentDescription = null) },
                trailingIcon = {
                    if (vm.query.isNotEmpty()) {
                        IconButton(onClick = { vm.query = "" }) {
                            Icon(painterResource(R.drawable.ic_close), contentDescription = "清空")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(28.dp),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .focusRequester(focus),
            )
        },
    ) { padding ->
        if (vm.searched.isEmpty()) return@Scaffold
        val grid = rememberLazyGridState()
        // Works usually answer first; when the collections row lands above them, show it.
        LaunchedEffect(vm.searched, vm.collections.isNotEmpty()) { grid.scrollToItem(0) }
        PagedGrid(
            vm.works,
            key = { it.id },
            modifier = Modifier.padding(top = padding.calculateTopPadding()),
            contentPadding = PaddingValues(bottom = padding.calculateBottomPadding()),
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
    Text(text, style = MaterialTheme.typography.titleMedium)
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

