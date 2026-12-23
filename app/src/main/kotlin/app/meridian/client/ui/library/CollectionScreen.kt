package app.meridian.client.ui.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.meridian.client.SignedInScope
import app.meridian.client.api.CollectionDetail
import app.meridian.client.api.MeridianClient
import app.meridian.client.api.MeridianException
import app.meridian.client.ui.common.Failure
import app.meridian.client.ui.common.Loading
import app.meridian.client.ui.common.Page
import app.meridian.client.ui.common.PosterTile
import app.meridian.client.ui.common.plus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import ui.feice.mochi.navigation.MochiScrollEdgeDefaults

/** The works of one film series, oldest first as the server orders them. */
@Composable
fun CollectionScreen(
    signedIn: SignedInScope,
    tmdbId: Long,
    name: String,
    onBack: () -> Unit,
    onSessionExpired: () -> Unit,
    onOpen: (String) -> Unit,
) {
    val vm = viewModel(key = "collection-$tmdbId") { CollectionViewModel(signedIn.client, tmdbId, onSessionExpired) }
    val grid = rememberLazyGridState()
    Page(name, onBack, MochiScrollEdgeDefaults.progress(grid)) { padding ->
        val detail = vm.detail
        val error = vm.error
        when {
            detail != null -> LazyVerticalGrid(
                columns = GridCells.Adaptive(112.dp),
                state = grid,
                contentPadding = padding.plus(horizontal = 16.dp, top = 8.dp, bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                items(detail.items, key = { it.id }) { PosterTile(it, onOpen) }
            }
            error != null -> Failure(error, onRetry = vm::load)
            else -> Loading()
        }
    }
}

class CollectionViewModel(
    private val client: MeridianClient,
    private val tmdbId: Long,
    private val onSessionExpired: () -> Unit,
) : ViewModel() {
    var detail by mutableStateOf<CollectionDetail?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    init {
        load()
    }

    fun load() {
        error = null
        viewModelScope.launch {
            try {
                detail = client.collection(tmdbId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: MeridianException) {
                if (e.status == 401) onSessionExpired() else error = e.message
            } catch (e: Exception) {
                error = "连不上服务器：${e.message ?: e::class.simpleName}"
            }
        }
    }
}
