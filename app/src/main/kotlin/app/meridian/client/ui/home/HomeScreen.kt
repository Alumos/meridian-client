package app.meridian.client.ui.home

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import app.meridian.client.R
import app.meridian.client.SignedInScope
import app.meridian.client.api.CinemaHome
import app.meridian.client.api.ContinueWatching
import app.meridian.client.api.ItemCard
import app.meridian.client.api.NextUp
import app.meridian.client.api.formatClock
import app.meridian.client.ui.LocalSideBar
import app.meridian.client.ui.LocalSignedIn
import app.meridian.client.ui.common.EdgeFade
import app.meridian.client.ui.common.scrollEdge
import app.meridian.client.ui.common.Failure
import app.meridian.client.ui.common.Icon
import app.meridian.client.ui.common.LibraryCover
import app.meridian.client.ui.common.LibraryCoverShape
import app.meridian.client.ui.common.Loading
import app.meridian.client.ui.common.PosterTile
import app.meridian.client.ui.common.Star
import app.meridian.client.ui.common.TileShape
import app.meridian.client.ui.common.TitleArt
import app.meridian.client.ui.common.fadeInto
import app.meridian.client.ui.common.pagePadding
import app.meridian.client.ui.common.rememberSeed
import app.meridian.client.ui.common.tappable
import app.meridian.client.ui.common.tinted
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiProgressBar
import ui.feice.mochi.basic.MochiRefreshIndicator
import ui.feice.mochi.basic.Text
import ui.feice.mochi.basic.mochiRefreshHold
import ui.feice.mochi.basic.rememberMochiRefreshState
import ui.feice.mochi.effect.glass.LocalMochiBackdrop
import ui.feice.mochi.effect.glass.mochiBackdropSource
import ui.feice.mochi.effect.glass.rememberMochiBackdrop
import ui.feice.mochi.effect.overscroll.rememberMochiOverscrollEffect
import ui.feice.mochi.theme.MochiTheme

@Composable
fun HomeScreen(
    signedIn: SignedInScope,
    onSessionExpired: () -> Unit,
    onOpen: (itemId: String) -> Unit,
    onPlay: (fileId: String, title: String, subtitle: String?) -> Unit,
    onOpenLibrary: (libraryId: String) -> Unit,
    onOpenFavorites: () -> Unit,
    onOpenContinue: () -> Unit,
) {
    val vm = viewModel(key = signedIn.session.token) { HomeViewModel(signedIn.client, onSessionExpired) }
    // Coming back from the player or a detail page brings new progress.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refreshQuietly() }
    when (val state = vm.state) {
        HomeState.Loading -> Loading()
        is HomeState.Failed -> Failure(state.message, onRetry = { vm.load() })
        is HomeState.Ready ->
            HomeContent(state.home, signedIn, vm::refresh, onOpen, onPlay, onOpenLibrary, onOpenFavorites, onOpenContinue)
    }
}

@Composable
private fun HomeContent(
    home: CinemaHome,
    signedIn: SignedInScope,
    onRefresh: suspend () -> Unit,
    onOpen: (String) -> Unit,
    onPlay: (String, String, String?) -> Unit,
    onOpenLibrary: (String) -> Unit,
    onOpenFavorites: () -> Unit,
    onOpenContinue: () -> Unit,
) {
    val list = rememberLazyListState()
    val heroes = home.heroItems
    val pager = rememberPagerState { heroes.size }
    val surface = MochiTheme.colorScheme.surface
    val overscroll = rememberMochiOverscrollEffect()
    val pull = rememberMochiRefreshState(overscroll, list, onRefresh)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val portrait = maxWidth < 600.dp
        val seed = rememberSeed(heroes.getOrNull(pager.currentPage)?.let { heroImage(signedIn, it, portrait) })
        // Read only while drawing: the page is painted anew as the colour turns, never composed anew.
        val background = animateColorAsState(tinted(seed, surface), tween(700), label = "page")
        val heroInView by remember { derivedStateOf { list.firstVisibleItemIndex == 0 } }
        val heroHeight = heroHeight(portrait, maxWidth, maxHeight)
        val density = LocalDensity.current
        // Behind the status bar once the artwork is nearly gone, so the clock never sits on a title.
        val covered by remember(heroes.isEmpty(), heroHeight) {
            derivedStateOf {
                heroes.isEmpty() || list.firstVisibleItemIndex > 0 ||
                    list.firstVisibleItemScrollOffset > with(density) { (heroHeight - 120.dp).toPx() }
            }
        }
        val veil = animateFloatAsState(if (covered) 1f else 0f, label = "veil")
        val padding = pagePadding()
        val backdrop = rememberMochiBackdrop(surface)
        LazyColumn(
            state = list,
            modifier = Modifier
                .fillMaxSize()
                .mochiBackdropSource(backdrop)
                .drawBehind { drawRect(background.value) }
                .mochiRefreshHold(pull),
            contentPadding = PaddingValues(bottom = padding.calculateBottomPadding() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(28.dp),
            overscrollEffect = overscroll,
        ) {
            item(key = "hero") {
                if (heroes.isEmpty()) {
                    Spacer(Modifier.statusBarsPadding().height(TopRowHeight))
                } else {
                    Hero(heroes, pager, portrait, heroHeight, background, heroInView, signedIn, onOpen)
                }
            }
            shelves(home, signedIn, onOpen, onPlay, onOpenLibrary, onOpenFavorites, onOpenContinue)
        }
        MochiRefreshIndicator(pull, Modifier.align(Alignment.TopCenter).statusBarsPadding())
        Box(
            Modifier
                .fillMaxWidth()
                .height(WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + EdgeFade)
                .scrollEdge({ background.value }, { veil.value }),
        )
        CompositionLocalProvider(LocalMochiBackdrop provides backdrop) {
            MochiBarIconButton(onOpenFavorites, Modifier.align(Alignment.TopEnd).padding(padding).padding(horizontal = 16.dp)) {
                Icon(painterResource(R.drawable.ic_favorite_filled), contentDescription = "收藏")
            }
        }
    }
}

/** Tall in portrait; 16:9 otherwise, short enough on a landscape phone to show the title. */
private fun heroHeight(portrait: Boolean, width: Dp, height: Dp): Dp =
    if (portrait) width * 1.3f else (width * 9f / 16f).coerceAtMost(minOf(560.dp, height * 0.7f))

private fun LazyListScope.shelves(
    home: CinemaHome,
    signedIn: SignedInScope,
    onOpen: (String) -> Unit,
    onPlay: (String, String, String?) -> Unit,
    onOpenLibrary: (String) -> Unit,
    onOpenFavorites: () -> Unit,
    onOpenContinue: () -> Unit,
) {
    if (home.continueWatching.isNotEmpty()) {
        item(key = "continue") {
            Shelf("继续观看", onMore = onOpenContinue) {
                items(home.continueWatching, key = { it.mediaFileId }) { ContinueCard(it, signedIn, Modifier.width(LandscapeWidth), onPlay) }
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
    val libraries = home.libraries.filter { it.items.isNotEmpty() }
    if (libraries.isNotEmpty()) {
        item(key = "libraries") {
            Shelf("媒体库") {
                items(libraries, key = { it.libraryId }) {
                    LibraryCover(it, Modifier.width(240.dp).tappable(LibraryCoverShape) { onOpenLibrary(it.libraryId) })
                }
            }
        }
    }
    if (home.recentlyAdded.isNotEmpty()) {
        item(key = "recent") {
            Shelf("最近添加") {
                items(home.recentlyAdded, key = { it.id }) { PosterTile(it, onOpen, Modifier.width(PosterWidth)) }
            }
        }
    }
    if (home.favorites.isNotEmpty()) {
        item(key = "favorites") {
            Shelf("收藏", onMore = onOpenFavorites) {
                items(home.favorites, key = { it.id }) { PosterTile(it, onOpen, Modifier.width(PosterWidth)) }
            }
        }
    }
    libraries.forEach { shelf ->
        item(key = "lib-${shelf.libraryId}") {
            Shelf(shelf.name, onMore = { onOpenLibrary(shelf.libraryId) }) {
                items(shelf.items, key = { it.id }) { PosterTile(it, onOpen, Modifier.width(PosterWidth)) }
            }
        }
    }
}

/** Portrait screens show the poster, wide ones the backdrop. */
private fun heroImage(signedIn: SignedInScope, item: ItemCard, portrait: Boolean): String? =
    if (portrait) {
        signedIn.client.imageUrl(item.posterPath ?: item.backdropPath, 780)
    } else {
        signedIn.client.imageUrl(item.backdropPath ?: item.posterPath, 1280)
    }

/**
 * Full-bleed artwork that fades into the page colour, with the title, facts and a short overview
 * on the fade. Turns every few seconds while it is on screen.
 */
@Composable
private fun Hero(
    items: List<ItemCard>,
    pager: PagerState,
    portrait: Boolean,
    height: Dp,
    background: State<Color>,
    inView: Boolean,
    signedIn: SignedInScope,
    onOpen: (String) -> Unit,
) {
    LaunchedEffect(pager.settledPage, inView, items.size) {
        if (!inView || items.size < 2) return@LaunchedEffect
        delay(HERO_TURN_MS)
        pager.animateScrollToPage((pager.settledPage + 1) % items.size)
    }
    Box(Modifier.fillMaxWidth().height(height)) {
        HorizontalPager(pager, Modifier.fillMaxSize(), key = { items[it].id }) { page ->
            val item = items[page]
            AsyncImage(
                model = heroImage(signedIn, item, portrait),
                contentDescription = null,
                imageLoader = signedIn.images,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().tappable(RectangleShape) { onOpen(item.id) },
            )
        }
        Box(Modifier.fillMaxSize().fadeInto(background, clear = 0.45f, nearly = 0.72f))
        val current = items.getOrNull(pager.currentPage)
        if (current != null) {
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(start = LocalSideBar.current)
                    .padding(horizontal = 24.dp)
                    .padding(bottom = 8.dp)
                    .widthIn(max = 560.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TitleArt(
                    current.logoPath,
                    current.title,
                    MochiTheme.colorScheme.onSurface,
                    Modifier.widthIn(max = 280.dp).height(if (portrait) 84.dp else 64.dp),
                ) {
                    Text(
                        current.title,
                        style = MochiTheme.textStyles.headlineMedium.copy(fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Facts(current)
                current.overview?.takeIf { it.isNotBlank() }?.let {
                    Text(
                        it,
                        style = MochiTheme.textStyles.bodyMedium.copy(textAlign = TextAlign.Center),
                        color = MochiTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (items.size > 1) Dots(items.size, pager.currentPage)
            }
        }
    }
}

/** Rating, year, two genres and the age rating on one line. */
@Composable
private fun Facts(item: ItemCard) {
    val rating = item.rating
    val rest = listOfNotNull(
        item.releaseYear?.toString(),
        item.genres.take(2).joinToString("/").ifBlank { null },
        item.contentRating?.takeIf { it.isNotBlank() },
    )
    if (rating == null && rest.isEmpty()) return
    BasicText(
        buildAnnotatedString {
            if (rating != null) {
                withStyle(SpanStyle(color = Star)) { append("★ ") }
                append(rating)
                if (rest.isNotEmpty()) append("   ")
            }
            append(rest.joinToString("   "))
        },
        style = MochiTheme.textStyles.bodyMedium.copy(color = MochiTheme.colorScheme.onSurface),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun Dots(count: Int, current: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(count) { i ->
            val on = i == current
            val w by animateDpAsState(if (on) 18.dp else 6.dp, label = "dot")
            Box(
                Modifier
                    .size(width = w, height = 6.dp)
                    .clip(CircleShape)
                    .background(MochiTheme.colorScheme.onSurface.copy(alpha = if (on) 0.9f else 0.3f)),
            )
        }
    }
}

@Composable
private fun Shelf(
    title: String,
    onMore: (() -> Unit)? = null,
    content: LazyListScope.() -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .padding(start = LocalSideBar.current)
                .padding(horizontal = 12.dp)
                .then(if (onMore != null) Modifier.tappable(RoundedCornerShape(12.dp), onClick = onMore) else Modifier)
                .padding(horizontal = 8.dp, vertical = 2.dp),
        ) {
            Text(title, style = MochiTheme.textStyles.titleLarge)
            if (onMore != null) Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null)
        }
        LazyRow(
            contentPadding = PaddingValues(start = LocalSideBar.current + 20.dp, end = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}

private const val HERO_TURN_MS = 6_000L

/** What the button floating at the top needs when there is no artwork under it. */
private val TopRowHeight = 44.dp
private val LandscapeWidth = 260.dp
private val PosterWidth = 128.dp

@Composable
internal fun ContinueCard(
    item: ContinueWatching,
    signedIn: SignedInScope,
    modifier: Modifier,
    onPlay: (String, String, String?) -> Unit,
) {
    val subtitle = episodeLabel(item.seasonNumber, item.episodeNumber, item.episodeTitle)
    Column(
        modifier.tappable(TileShape) { onPlay(item.mediaFileId, item.title, subtitle) },
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box {
            Artwork(
                signedIn.client.imageUrl(item.stillPath ?: item.backdropPath, 600),
                ratio = 16f / 9f,
                modifier = Modifier.fillMaxWidth(),
            )
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .clip(MochiTheme.shapes.large)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.6f))))
                    .padding(start = 10.dp, end = 10.dp, top = 24.dp, bottom = 10.dp),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (item.durationMs > 0) {
                    Text(
                        "${formatClock(item.positionMs.toInt()).ifEmpty { "0:00" }} / ${formatClock(item.durationMs.toInt())}",
                        style = MochiTheme.textStyles.labelMedium,
                        color = Color.White,
                    )
                }
                MochiProgressBar(item.progress, Modifier.fillMaxWidth())
            }
        }
        CardText(item.title, subtitle)
    }
}

@Composable
private fun NextUpCard(item: NextUp, signedIn: SignedInScope, onPlay: (String, String, String?) -> Unit) {
    val subtitle = episodeLabel(item.seasonNumber, item.episodeNumber, item.episodeTitle)
    Column(
        Modifier.width(LandscapeWidth).tappable(TileShape) { onPlay(item.mediaFileId, item.seriesTitle, subtitle) },
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Artwork(
            signedIn.client.imageUrl(item.stillPath ?: item.backdropPath, 600),
            ratio = 16f / 9f,
            modifier = Modifier.width(LandscapeWidth),
        )
        CardText(item.seriesTitle, subtitle)
    }
}

@Composable
internal fun Artwork(url: String?, ratio: Float, modifier: Modifier) {
    val signedIn = LocalSignedIn.current
    AsyncImage(
        model = url,
        contentDescription = null,
        imageLoader = signedIn.images,
        contentScale = ContentScale.Crop,
        modifier = modifier
            .aspectRatio(ratio)
            .clip(MochiTheme.shapes.large)
            .background(MochiTheme.colorScheme.surfaceContainerHigh),
    )
}

@Composable
private fun CardText(title: String, subtitle: String?) {
    Column {
        Text(title, style = MochiTheme.textStyles.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (!subtitle.isNullOrBlank()) {
            Text(
                subtitle,
                style = MochiTheme.textStyles.bodySmall,
                color = MochiTheme.colorScheme.onSurfaceVariant,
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
