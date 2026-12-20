package app.meridian.client.ui.home

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.layout.width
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
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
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
import androidx.core.graphics.ColorUtils
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.palette.graphics.Palette
import app.meridian.client.R
import app.meridian.client.SignedInScope
import app.meridian.client.api.CinemaHome
import app.meridian.client.api.ContinueWatching
import app.meridian.client.api.ItemCard
import app.meridian.client.api.LibraryShelf
import app.meridian.client.api.NextUp
import app.meridian.client.ui.LocalBottomBar
import app.meridian.client.ui.LocalSignedIn
import app.meridian.client.ui.common.PosterTile
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@Composable
fun HomeScreen(
    signedIn: SignedInScope,
    onSessionExpired: () -> Unit,
    onOpen: (itemId: String) -> Unit,
    onPlay: (fileId: String, title: String, subtitle: String?) -> Unit,
    onOpenLibrary: (libraryId: String) -> Unit,
) {
    val vm = viewModel(key = signedIn.session.token) { HomeViewModel(signedIn.client, onSessionExpired) }
    // Coming back from the player or a detail page brings new progress.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refreshQuietly() }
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
            modifier = Modifier.fillMaxSize(),
        ) {
            HomeContent(state.home, signedIn, onOpen, onPlay, onOpenLibrary)
        }
    }
}

@Composable
private fun HomeContent(
    home: CinemaHome,
    signedIn: SignedInScope,
    onOpen: (String) -> Unit,
    onPlay: (String, String, String?) -> Unit,
    onOpenLibrary: (String) -> Unit,
) {
    val list = rememberLazyListState()
    val heroes = home.heroItems
    val pager = rememberPagerState { heroes.size }
    val surface = MaterialTheme.colorScheme.surface
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val portrait = maxWidth < 600.dp
        val seed = rememberSeed(heroes.getOrNull(pager.currentPage)?.let { heroImage(signedIn, it, portrait) })
        val background by animateColorAsState(tinted(seed, surface), tween(700), label = "page")
        val heroInView by remember { derivedStateOf { list.firstVisibleItemIndex == 0 } }
        val heroHeight = heroHeight(portrait, maxWidth)
        val density = LocalDensity.current
        // Behind the status bar once the artwork is nearly gone, so the clock never sits on a title.
        val covered by remember(heroes.isEmpty(), heroHeight) {
            derivedStateOf {
                heroes.isEmpty() || list.firstVisibleItemIndex > 0 ||
                    list.firstVisibleItemScrollOffset > with(density) { (heroHeight - 120.dp).toPx() }
            }
        }
        val veil by animateFloatAsState(if (covered) 0.94f else 0f, label = "veil")
        LazyColumn(
            state = list,
            modifier = Modifier.fillMaxSize().background(background),
            contentPadding = PaddingValues(
                bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + LocalBottomBar.current + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(28.dp),
        ) {
            item(key = "hero") {
                if (heroes.isEmpty()) {
                    Brand(Modifier.statusBarsPadding().padding(start = 20.dp, top = 12.dp))
                } else {
                    Hero(heroes, pager, portrait, heroHeight, background, heroInView, signedIn, onOpen)
                }
            }
            shelves(home, signedIn, onOpen, onPlay, onOpenLibrary)
        }
        Box(
            Modifier
                .fillMaxWidth()
                .windowInsetsTopHeight(WindowInsets.statusBars)
                .background(background.copy(alpha = veil)),
        )
    }
}

private fun heroHeight(portrait: Boolean, width: Dp): Dp =
    if (portrait) width * 1.3f else (width * 9f / 16f).coerceAtMost(560.dp)

private fun LazyListScope.shelves(
    home: CinemaHome,
    signedIn: SignedInScope,
    onOpen: (String) -> Unit,
    onPlay: (String, String, String?) -> Unit,
    onOpenLibrary: (String) -> Unit,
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
    val libraries = home.libraries.filter { it.items.isNotEmpty() }
    if (libraries.isNotEmpty()) {
        item(key = "libraries") {
            Shelf("媒体库") {
                items(libraries, key = { it.libraryId }) { LibraryCard(it) { onOpenLibrary(it.libraryId) } }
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
            Shelf("收藏") {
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
    background: Color,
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
                modifier = Modifier.fillMaxSize().clickable { onOpen(item.id) },
            )
        }
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = 0.35f),
                    0.16f to Color.Transparent,
                    0.45f to Color.Transparent,
                    0.72f to background.copy(alpha = 0.88f),
                    1f to background,
                ),
            ),
        )
        Brand(Modifier.statusBarsPadding().padding(start = 16.dp, top = 8.dp))
        val current = items.getOrNull(pager.currentPage)
        if (current != null) {
            Column(
                Modifier.align(Alignment.BottomCenter).padding(horizontal = 24.dp).padding(bottom = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    current.title,
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Facts(current)
                current.overview?.takeIf { it.isNotBlank() }?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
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
    val rating = (item.ratingTmdb ?: item.ratingDouban)?.takeIf { it > 0 }
    val rest = listOfNotNull(
        item.releaseYear?.toString(),
        item.genres.take(2).joinToString("/").ifBlank { null },
        item.contentRating?.takeIf { it.isNotBlank() },
    )
    if (rating == null && rest.isEmpty()) return
    Text(
        buildAnnotatedString {
            if (rating != null) {
                withStyle(SpanStyle(color = Star)) { append("★ ") }
                append(String.format(Locale.ROOT, "%.1f", rating))
                if (rest.isNotEmpty()) append("   ")
            }
            append(rest.joinToString("   "))
        },
        style = MaterialTheme.typography.bodyMedium,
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
                    .background(MaterialTheme.colorScheme.onSurface.copy(alpha = if (on) 0.9f else 0.3f)),
            )
        }
    }
}

@Composable
private fun Brand(modifier: Modifier) {
    Surface(modifier = modifier, shape = CircleShape, color = Color.Black.copy(alpha = 0.35f), contentColor = Color.White) {
        Text(
            "Meridian",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
    }
}

/** The most vivid colour of [url]'s image, worked out from a small copy; null until it is known. */
@Composable
private fun rememberSeed(url: String?): Color? {
    val signedIn = LocalSignedIn.current
    val context = LocalContext.current
    val known = remember { HashMap<String, Color>() }
    // Keeps the last colour while the next one is worked out, so the page fades instead of flashing.
    val seed by produceState<Color?>(initialValue = null, url) {
        if (url == null) return@produceState
        known[url]?.let {
            value = it
            return@produceState
        }
        val request = ImageRequest.Builder(context).data(url).size(96).allowHardware(false).build()
        val bitmap = (signedIn.images.execute(request) as? SuccessResult)?.image?.toBitmap() ?: return@produceState
        val rgb = withContext(Dispatchers.Default) {
            Palette.from(bitmap).generate().let { it.vibrantSwatch ?: it.darkVibrantSwatch ?: it.dominantSwatch }?.rgb
        } ?: return@produceState
        Color(rgb).also {
            known[url] = it
            value = it
        }
    }
    return seed
}

/** The page colour for [seed]: deep and muted in dark mode, pale in light mode, so text keeps its contrast. */
private fun tinted(seed: Color?, surface: Color): Color {
    seed ?: return surface
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(seed.toArgb(), hsl)
    val dark = surface.luminance() < 0.5f
    hsl[1] = hsl[1].coerceAtMost(if (dark) 0.55f else 0.45f)
    hsl[2] = if (dark) 0.13f else 0.93f
    return Color(ColorUtils.HSLToColor(hsl))
}

/** A library as a card: its name, its size, and a fan of three of its posters. */
@Composable
private fun LibraryCard(shelf: LibraryShelf, onClick: () -> Unit) {
    val signedIn = LocalSignedIn.current
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(20.dp),
        // A veil of the text colour, so the card takes on the page's tint instead of sitting on it in grey.
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f),
        modifier = Modifier.width(248.dp).height(136.dp),
    ) {
        Box {
            Column(Modifier.align(Alignment.CenterStart).padding(start = 18.dp).width(104.dp)) {
                Text(
                    shelf.name,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "${shelf.totalItems} 部",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val posters = shelf.items.mapNotNull { it.posterPath }.take(3)
            Box(Modifier.align(Alignment.CenterEnd).padding(end = 12.dp).size(width = 118.dp, height = 112.dp)) {
                // Back to front, each a little further right and turned the other way.
                posters.indices.reversed().forEach { i ->
                    val place = posters.size - 1 - i
                    AsyncImage(
                        model = signedIn.client.imageUrl(posters[i], 185),
                        contentDescription = null,
                        imageLoader = signedIn.images,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .offset(x = (place * 26).dp)
                            .graphicsLayer { rotationZ = FanAngles[place.coerceAtMost(FanAngles.lastIndex)] }
                            .shadow(4.dp, RoundedCornerShape(8.dp))
                            .width(62.dp)
                            .aspectRatio(2f / 3f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                    )
                }
            }
        }
    }
}

private val FanAngles = listOf(-10f, -3f, 6f)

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
                .padding(horizontal = 12.dp)
                .clip(RoundedCornerShape(12.dp))
                .then(if (onMore != null) Modifier.clickable(onClick = onMore) else Modifier)
                .padding(horizontal = 8.dp, vertical = 2.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            if (onMore != null) Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null)
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}

private const val HERO_TURN_MS = 6_000L
private val Star = Color(0xFFFFC107)
private val LandscapeWidth = 260.dp
private val PosterWidth = 128.dp

/** Tap ripple shape: rounded like the artwork on top, nearly square under the text so no glyph is cut. */
private val CardShape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp, bottomStart = 4.dp, bottomEnd = 4.dp)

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
internal fun Artwork(url: String?, ratio: Float, width: Dp) {
    val signedIn = LocalSignedIn.current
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
