package app.meridian.client.ui.library

import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.meridian.client.SignedInScope
import app.meridian.client.api.ItemCard
import app.meridian.client.api.MeridianClient
import app.meridian.client.api.worksOf
import app.meridian.client.ui.common.Page
import app.meridian.client.ui.common.PagedGrid
import app.meridian.client.ui.common.Pager
import app.meridian.client.ui.common.PosterTile
import ui.feice.mochi.navigation.MochiScrollEdgeDefaults

/** What the library has with one person, before or behind the camera. */
@Composable
fun PersonScreen(
    signedIn: SignedInScope,
    personId: String,
    name: String,
    onBack: () -> Unit,
    onSessionExpired: () -> Unit,
    onOpen: (String) -> Unit,
) {
    val vm = viewModel(key = personId) { PersonViewModel(signedIn.client, personId, onSessionExpired) }
    val grid = rememberLazyGridState()
    Page(name, onBack, MochiScrollEdgeDefaults.progress(grid)) { padding ->
        PagedGrid(vm.works, key = { it.id }, contentPadding = padding, state = grid, empty = "片库里没有相关作品") { PosterTile(it, onOpen) }
    }
}

class PersonViewModel(client: MeridianClient, personId: String, onSessionExpired: () -> Unit) : ViewModel() {
    val works = Pager<ItemCard>(viewModelScope, onSessionExpired) { offset ->
        client.worksOf(personId, offset).let { it.items to it.total }
    }

    init {
        works.more()
    }
}
