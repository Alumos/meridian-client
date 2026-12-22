package app.meridian.client.ui.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.meridian.client.R
import app.meridian.client.SignedInScope
import app.meridian.client.api.ContinueWatching
import app.meridian.client.api.MeridianClient
import app.meridian.client.api.allContinueWatching
import app.meridian.client.ui.common.PagedGrid
import app.meridian.client.ui.common.Pager
import app.meridian.client.ui.home.ContinueCard

/** Everything in progress; the shelf on 首页 has only the latest dozen. */
@Composable
fun ContinueScreen(
    signedIn: SignedInScope,
    onBack: () -> Unit,
    onSessionExpired: () -> Unit,
    onPlay: (fileId: String, title: String, subtitle: String?) -> Unit,
) {
    val vm = viewModel { ContinueViewModel(signedIn.client, onSessionExpired) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.items.refresh() }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("继续观看") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "返回") }
                },
            )
        },
    ) { padding ->
        PagedGrid(
            vm.items,
            key = { it.mediaFileId },
            contentPadding = padding,
            empty = "没有看到一半的作品",
            columns = GridCells.Adaptive(160.dp),
        ) { ContinueCard(it, signedIn, Modifier.fillMaxWidth(), onPlay) }
    }
}

class ContinueViewModel(client: MeridianClient, onSessionExpired: () -> Unit) : ViewModel() {
    val items = Pager<ContinueWatching>(viewModelScope, onSessionExpired) {
        client.allContinueWatching().distinctBy { it.mediaFileId }.let { it to it.size.toLong() }
    }
}
