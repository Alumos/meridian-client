package app.meridian.client.ui.library

import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.painterResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.meridian.client.R
import app.meridian.client.SignedInScope
import app.meridian.client.api.ItemCard
import app.meridian.client.api.MeridianClient
import app.meridian.client.ui.common.PagedGrid
import app.meridian.client.ui.common.Pager
import app.meridian.client.ui.common.PosterTile

@Composable
fun FavoritesScreen(signedIn: SignedInScope, onBack: () -> Unit, onSessionExpired: () -> Unit, onOpen: (String) -> Unit) {
    val vm = viewModel { FavoritesViewModel(signedIn.client, onSessionExpired) }
    // Also after a detail page, where the heart may have been taken back.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.works.refresh() }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("收藏") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "返回") }
                },
            )
        },
    ) { padding ->
        PagedGrid(vm.works, key = { it.id }, contentPadding = padding, empty = "还没有收藏") { PosterTile(it, onOpen) }
    }
}

class FavoritesViewModel(client: MeridianClient, onSessionExpired: () -> Unit) : ViewModel() {
    val works = Pager<ItemCard>(viewModelScope, onSessionExpired) { offset ->
        client.items(favorites = true, offset = offset).let { it.items to it.total }
    }
}
