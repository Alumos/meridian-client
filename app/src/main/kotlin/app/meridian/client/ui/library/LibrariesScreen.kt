package app.meridian.client.ui.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import app.meridian.client.R
import app.meridian.client.SignedInScope
import app.meridian.client.ui.LocalBottomBar
import app.meridian.client.ui.common.LibraryCover
import app.meridian.client.ui.home.HomeState
import app.meridian.client.ui.home.HomeViewModel

/** Every library as its cover; the button on top opens all works together. */
@Composable
fun LibrariesScreen(signedIn: SignedInScope, onSessionExpired: () -> Unit, onOpenLibrary: (id: String?) -> Unit) {
    val vm = viewModel(key = signedIn.session.token) { HomeViewModel(signedIn.client, onSessionExpired) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("片库") },
                actions = {
                    IconButton(onClick = { onOpenLibrary(null) }) {
                        Icon(painterResource(R.drawable.ic_library), contentDescription = "全部作品")
                    }
                },
            )
        },
    ) { padding ->
        when (val state = vm.state) {
            HomeState.Loading -> Box(Modifier.fillMaxSize(), Alignment.Center) { LoadingIndicator() }
            is HomeState.Failed -> Column(
                Modifier.fillMaxSize().padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(state.message, style = MaterialTheme.typography.bodyLarge)
                Button(onClick = { vm.load() }) { Text("重试") }
            }
            is HomeState.Ready -> PullToRefreshBox(
                isRefreshing = vm.refreshing,
                onRefresh = { vm.load(refresh = true) },
                modifier = Modifier.fillMaxSize().padding(top = padding.calculateTopPadding()),
            ) {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(160.dp),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 8.dp,
                        bottom = padding.calculateBottomPadding() + LocalBottomBar.current + 24.dp,
                    ),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(state.home.libraries, key = { it.libraryId }) { library ->
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            LibraryCover(library, Modifier.fillMaxWidth(), named = false) { onOpenLibrary(library.libraryId) }
                            Text(
                                library.name,
                                style = MaterialTheme.typography.titleSmall,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
        }
    }
}
