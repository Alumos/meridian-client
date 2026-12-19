package app.meridian.client.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import app.meridian.client.SignedInScope
import app.meridian.client.api.CinemaHome
import app.meridian.client.api.ContinueWatching
import app.meridian.client.api.ItemCard
import app.meridian.client.api.NextUp
import coil3.compose.AsyncImage

@Composable
fun HomeScreen(
    signedIn: SignedInScope,
    onSignOut: () -> Unit,
    onOpen: (itemId: String) -> Unit,
    onPlay: (fileId: String, title: String, subtitle: String?) -> Unit,
) {
    val vm = viewModel(key = signedIn.session.token) { HomeViewModel(signedIn.client, onSignOut) }
    // Coming back from the player or a detail page brings new progress.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refreshQuietly() }
    val scroll = TopAppBarDefaults.enterAlwaysScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = { Text("Meridian") },
                actions = { TextButton(onClick = onSignOut) { Text("退出登录") } },
                scrollBehavior = scroll,
            )
        },
    ) { padding ->
        when (val state = vm.state) {
            HomeState.Loading -> Box(Modifier.fillMaxSize().padding(padding), Alignment.Center) {
                LoadingIndicator()
            }
            is HomeState.Failed -> Column(
                Modifier.fillMaxSize().padding(padding).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(state.message, style = MaterialTheme.typography.bodyLarge)
                Button(onClick = { vm.load() }) { Text("重试") }
            }
            is HomeState.Ready -> PullToRefreshBox(
                isRefreshing = vm.refreshing,
                onRefresh = { vm.load(refresh = true) },
                modifier = Modifier.fillMaxSize().padding(padding),
            ) {
                HomeContent(state.home, signedIn, onOpen, onPlay)
            }
        }
    }
}

@Composable
private fun HomeContent(
    home: CinemaHome,
    signedIn: SignedInScope,
    onOpen: (String) -> Unit,
    onPlay: (String, String, String?) -> Unit,
) {
    LazyColumn(
        contentPadding = PaddingValues(bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(28.dp),
    ) {
        if (home.continueWatching.isNotEmpty()) {
            item(key = "continue") {
                Shelf("继续观看") {
                    items(home.continueWatching, key = { it.mediaFileId }) { ContinueCard(it, signedIn, onPlay) }
                }
            }
        }
        if (home.upNext.isNotEmpty()) {
            item(key = "next") {
                Shelf("接下来") {
                    items(home.upNext, key = { it.episodeId }) { NextUpCard(it, signedIn, onPlay) }
                }
            }
        }
        if (home.recentlyAdded.isNotEmpty()) {
            item(key = "recent") {
                Shelf("最近添加") {
                    items(home.recentlyAdded, key = { it.id }) { PosterCard(it, signedIn, onOpen) }
                }
            }
        }
        home.libraries.filter { it.items.isNotEmpty() }.forEach { shelf ->
            item(key = "lib-${shelf.libraryId}") {
                Shelf(shelf.name) {
                    items(shelf.items, key = { it.id }) { PosterCard(it, signedIn, onOpen) }
                }
            }
        }
    }
}

@Composable
private fun Shelf(title: String, content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            title,
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(horizontal = 20.dp),
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}

private val LandscapeWidth = 260.dp

/** Tap ripple shape: rounded like the artwork on top, nearly square under the text so no glyph is cut. */
private val CardShape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp, bottomStart = 4.dp, bottomEnd = 4.dp)
private val PosterWidth = 128.dp

@Composable
private fun ContinueCard(item: ContinueWatching, signedIn: SignedInScope, onPlay: (String, String, String?) -> Unit) {
    val subtitle = episodeLabel(item.seasonNumber, item.episodeNumber, item.episodeTitle)
    Column(
        Modifier.width(LandscapeWidth).clip(CardShape).clickable { onPlay(item.mediaFileId, item.title, subtitle) },
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box {
            Artwork(
                signedIn.client.imageUrl(item.stillPath ?: item.backdropPath, 600),
                ratio = 16f / 9f,
                width = LandscapeWidth,
            )
            LinearProgressIndicator(
                progress = { item.progress },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(10.dp),
            )
        }
        CardText(item.title, subtitle)
    }
}

@Composable
private fun NextUpCard(item: NextUp, signedIn: SignedInScope, onPlay: (String, String, String?) -> Unit) {
    val subtitle = episodeLabel(item.seasonNumber, item.episodeNumber, item.episodeTitle)
    Column(
        Modifier.width(LandscapeWidth).clip(CardShape).clickable { onPlay(item.mediaFileId, item.seriesTitle, subtitle) },
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Artwork(
            signedIn.client.imageUrl(item.stillPath ?: item.backdropPath, 600),
            ratio = 16f / 9f,
            width = LandscapeWidth,
        )
        CardText(item.seriesTitle, subtitle)
    }
}

@Composable
private fun PosterCard(item: ItemCard, signedIn: SignedInScope, onOpen: (String) -> Unit) {
    Column(
        Modifier.width(PosterWidth).clip(CardShape).clickable { onOpen(item.id) },
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Artwork(signedIn.client.imageUrl(item.posterPath, 342), ratio = 2f / 3f, width = PosterWidth)
        CardText(item.title, item.releaseYear?.toString())
    }
}

@Composable
internal fun Artwork(url: String?, ratio: Float, width: Dp) {
    val signedIn = app.meridian.client.ui.LocalSignedIn.current
    AsyncImage(
        model = url,
        contentDescription = null,
        imageLoader = signedIn.images,
        contentScale = ContentScale.Crop,
        modifier = Modifier
            .width(width)
            .aspectRatio(ratio)
            .clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
    )
}

@Composable
private fun CardText(title: String, subtitle: String?) {
    Column {
        Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (!subtitle.isNullOrBlank()) {
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

internal fun episodeLabel(season: Int?, episode: Int?, title: String?): String? {
    val code = if (season != null && episode != null) "S${season}E$episode" else null
    return listOfNotNull(code, title?.takeIf { it.isNotBlank() }).joinToString(" · ").ifBlank { null }
}
