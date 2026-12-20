package app.meridian.client.ui.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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
import app.meridian.client.api.CollectionDetail
import app.meridian.client.api.MeridianClient
import app.meridian.client.api.MeridianException
import app.meridian.client.ui.LocalBottomBar
import app.meridian.client.ui.common.PosterTile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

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
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "返回") }
                },
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())) {
            val detail = vm.detail
            val error = vm.error
            when {
                detail != null -> LazyVerticalGrid(
                    columns = GridCells.Adaptive(112.dp),
                    contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, padding.calculateBottomPadding() + LocalBottomBar.current + 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    items(detail.items, key = { it.id }) { PosterTile(it, onOpen) }
                }
                error != null -> Column(
                    Modifier.align(Alignment.Center).padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(error, style = MaterialTheme.typography.bodyLarge)
                    Button(onClick = vm::load) { Text("重试") }
                }
                else -> LoadingIndicator(Modifier.align(Alignment.Center))
            }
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
