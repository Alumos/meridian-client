package app.meridian.client.ui.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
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
import app.meridian.client.ui.common.Failure
import app.meridian.client.ui.common.Icon
import app.meridian.client.ui.common.LibraryCover
import app.meridian.client.ui.common.LibraryCoverShape
import app.meridian.client.ui.common.Loading
import app.meridian.client.ui.common.Page
import app.meridian.client.ui.common.plus
import app.meridian.client.ui.common.tappable
import app.meridian.client.ui.home.HomeState
import app.meridian.client.ui.home.HomeViewModel
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiRefreshIndicator
import ui.feice.mochi.basic.Text
import ui.feice.mochi.basic.mochiRefreshHold
import ui.feice.mochi.basic.rememberMochiRefreshState
import ui.feice.mochi.effect.overscroll.rememberMochiOverscrollEffect
import ui.feice.mochi.navigation.MochiScrollEdgeDefaults
import ui.feice.mochi.theme.MochiTheme

/** Every library as its cover; the button on top opens all works together. */
@Composable
fun LibrariesScreen(signedIn: SignedInScope, onSessionExpired: () -> Unit, onOpenLibrary: (id: String?) -> Unit) {
    val vm = viewModel(key = signedIn.session.token) { HomeViewModel(signedIn.client, onSessionExpired) }
    val grid = rememberLazyGridState()
    val overscroll = rememberMochiOverscrollEffect()
    val pull = rememberMochiRefreshState(overscroll, onRefresh = vm::refresh)
    Page(
        title = "片库",
        scrolled = MochiScrollEdgeDefaults.progress(grid),
        actions = {
            MochiBarIconButton(onClick = { onOpenLibrary(null) }) {
                Icon(painterResource(R.drawable.ic_library), contentDescription = "全部作品")
            }
        },
    ) { padding ->
        when (val state = vm.state) {
            HomeState.Loading -> Loading()
            is HomeState.Failed -> Failure(state.message, onRetry = { vm.load() })
            is HomeState.Ready -> {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(160.dp),
                    state = grid,
                    contentPadding = padding.plus(horizontal = 16.dp, top = 8.dp, bottom = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    overscrollEffect = overscroll,
                    modifier = Modifier.fillMaxSize().mochiRefreshHold(pull),
                ) {
                    items(state.home.libraries, key = { it.libraryId }) { library ->
                        Column(
                            Modifier.tappable(LibraryCoverShape) { onOpenLibrary(library.libraryId) }.padding(bottom = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            LibraryCover(library, Modifier.fillMaxWidth(), named = false)
                            Text(
                                library.name,
                                style = MochiTheme.textStyles.titleSmall.copy(textAlign = TextAlign.Center),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
                MochiRefreshIndicator(pull, Modifier.align(Alignment.TopCenter).padding(top = padding.calculateTopPadding()))
            }
        }
    }
}
