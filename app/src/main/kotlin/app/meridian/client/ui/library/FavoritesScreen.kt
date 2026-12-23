package app.meridian.client.ui.library

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.meridian.client.SignedInScope
import app.meridian.client.api.ItemCard
import app.meridian.client.api.MeridianClient
import app.meridian.client.ui.common.Page
import app.meridian.client.ui.common.PagedGrid
import app.meridian.client.ui.common.Pager
import app.meridian.client.ui.common.PosterTile
import ui.feice.mochi.navigation.MochiScrollEdgeDefaults

@Composable
fun FavoritesScreen(signedIn: SignedInScope, onBack: () -> Unit, onSessionExpired: () -> Unit, onOpen: (String) -> Unit) {
    val vm = viewModel { FavoritesViewModel(signedIn.client, onSessionExpired) }
    // Also after a detail page, where the heart may have been taken back.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.works.refresh() }
    val grid = rememberLazyGridState()
    Page("收藏", onBack, MochiScrollEdgeDefaults.progress(grid)) { padding ->
        PagedGrid(vm.works, key = { it.id }, contentPadding = padding, state = grid, empty = "还没有收藏") { PosterTile(it, onOpen) }
    }
}

class FavoritesViewModel(client: MeridianClient, onSessionExpired: () -> Unit) : ViewModel() {
    val works = Pager<ItemCard>(viewModelScope, onSessionExpired) { offset ->
        client.items(favorites = true, offset = offset).let { it.items to it.total }
    }
}
