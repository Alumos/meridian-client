package app.meridian.client.ui.detail

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import app.meridian.client.R
import app.meridian.client.SignedInScope
import app.meridian.client.api.Episode
import app.meridian.client.api.ItemDetail
import app.meridian.client.api.PlayTarget
import app.meridian.client.api.SkipRule
import app.meridian.client.api.formatClock
import app.meridian.client.api.parseClock
import app.meridian.client.ui.LocalBottomBar
import app.meridian.client.ui.common.PosterTile
import app.meridian.client.ui.common.Star
import app.meridian.client.ui.common.TitleArt
import app.meridian.client.ui.common.rememberSeed
import app.meridian.client.ui.common.tinted
import app.meridian.client.ui.home.episodeLabel
import app.meridian.client.ui.player.TrackPick
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch
import java.util.Locale

@Composable
fun DetailScreen(
    signedIn: SignedInScope,
    itemId: String,
    onBack: () -> Unit,
    onSessionExpired: () -> Unit,
    onPlay: (fileId: String, title: String, subtitle: String?, tracks: TrackPick?) -> Unit,
    onOpen: (String) -> Unit,
    onOpenCollection: (tmdbId: Long, name: String) -> Unit,
) {
    val vm = viewModel(key = itemId) { DetailViewModel(signedIn.client, itemId, onSessionExpired) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refreshQuietly() }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(vm.notice) {
        vm.notice?.let {
            vm.notice = null
            snackbar.showSnackbar(it)
        }
    }
    var editingSkips by rememberSaveable { mutableStateOf(false) }
    var pickingTracks by rememberSaveable { mutableStateOf(false) }
    val ready = vm.state as? DetailState.Ready
    // Opaque while loading too: it slides over the page it was opened from.
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        when (val state = vm.state) {
            DetailState.Loading -> LoadingIndicator(Modifier.align(Alignment.Center))
            is DetailState.Failed -> Column(
                Modifier.align(Alignment.Center).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(state.message, style = MaterialTheme.typography.bodyLarge)
                Button(onClick = { vm.load() }) { Text("重试") }
            }
            is DetailState.Ready -> DetailContent(
                state.detail,
                vm,
                signedIn,
                onPlay = { file, title, subtitle -> onPlay(file, title, subtitle, vm.tracks.takeIf { it != TrackPick() }) },
                onPickTracks = { pickingTracks = true },
                onOpen = onOpen,
                onOpenCollection = onOpenCollection,
            )
        }
        Row(
            Modifier
                .fillMaxWidth()
                // Clear of a camera cutout at the side in landscape, not only of the status bar.
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RoundButton(R.drawable.ic_arrow_back, "返回", onBack)
            Spacer(Modifier.weight(1f))
            if (vm.isAdmin && ready != null) {
                Box {
                    var menu by remember { mutableStateOf(false) }
                    RoundButton(R.drawable.ic_more_horiz, "更多") { menu = true }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(
                            text = { Text("片头片尾") },
                            leadingIcon = { Icon(painterResource(R.drawable.ic_fast_forward), contentDescription = null) },
                            onClick = {
                                menu = false
                                vm.openSkipRules()
                                editingSkips = true
                            },
                        )
                    }
                }
            }
        }
        SnackbarHost(
            snackbar,
            Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = LocalBottomBar.current),
        )
    }
    if (editingSkips && ready != null) SkipRulesSheet(ready.detail, vm) { editingSkips = false }
    if (pickingTracks && ready != null) TrackSheet(ready.detail, vm) { pickingTracks = false }
}

/** A see-through round button that reads on any artwork. */
@Composable
private fun RoundButton(icon: Int, description: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = Color.Black.copy(alpha = 0.35f),
        contentColor = Color.White,
        modifier = Modifier.size(44.dp),
    ) {
        Box(contentAlignment = Alignment.Center) { Icon(painterResource(icon), contentDescription = description) }
    }
}

@Composable
private fun DetailContent(
    detail: ItemDetail,
    vm: DetailViewModel,
    signedIn: SignedInScope,
    onPlay: (String, String, String?) -> Unit,
    onPickTracks: () -> Unit,
    onOpen: (String) -> Unit,
    onOpenCollection: (Long, String) -> Unit,
) {
    val item = detail.item
    val target = detail.playTarget()
    val surface = MaterialTheme.colorScheme.surface
    val list = rememberLazyListState()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val portrait = maxWidth < 600.dp
        val artwork = if (portrait) {
            signedIn.client.imageUrl(item.posterPath ?: item.backdropPath, 780)
        } else {
            signedIn.client.imageUrl(item.backdropPath ?: item.posterPath, 1280)
        }
        val background by animateColorAsState(tinted(rememberSeed(artwork), surface), tween(700), label = "page")
        // A landscape phone keeps the title in view.
        val heroHeight = if (portrait) maxWidth * 1.3f else (maxWidth * 9f / 16f).coerceAtMost(minOf(560.dp, maxHeight * 0.7f))
        val density = LocalDensity.current
        val covered by remember(heroHeight) {
            derivedStateOf {
                list.firstVisibleItemIndex > 0 ||
                    list.firstVisibleItemScrollOffset > with(density) { (heroHeight - TopBarHeight - 64.dp).toPx() }
            }
        }
        val veil by animateFloatAsState(if (covered) 0.94f else 0f, label = "veil")
        LazyColumn(
            state = list,
            modifier = Modifier.fillMaxSize().background(background),
            contentPadding = PaddingValues(
                bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + LocalBottomBar.current + 32.dp,
            ),
        ) {
            item(key = "hero") { Hero(item.title, item.logoPath, artwork, heroHeight, background, signedIn) }
            item(key = "summary") {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                    Summary(detail, target, vm, onPlay, onPickTracks)
                }
            }
            if (detail.isSeries && detail.playableSeasons.isNotEmpty()) {
                item(key = "episodes") {
                    Episodes(detail, vm, target, signedIn) { episode ->
                        episode.primaryFileId?.let { file ->
                            onPlay(file, item.title, episodeLabel(episode.seasonNumber, episode.episodeNumber, episode.title))
                        }
                    }
                }
            }
            if (detail.cast.isNotEmpty()) {
                item(key = "cast") { Cast(detail, signedIn) }
            }
            item.collection?.takeIf { vm.collectionItems.isNotEmpty() }?.let { collection ->
                item(key = "collection") {
                    Section(collection.name, onMore = { onOpenCollection(collection.id, collection.name) }) {
                        items(vm.collectionItems, key = { it.id }) { card ->
                            PosterTile(card, onOpen, Modifier.width(112.dp))
                        }
                    }
                }
            }
            if (vm.similar.isNotEmpty()) {
                item(key = "similar") {
                    Section("类似作品") {
                        items(vm.similar, key = { it.id }) { PosterTile(it, onOpen, Modifier.width(112.dp)) }
                    }
                }
            }
            if (detail.videoTracks(target?.mediaFileId).isNotEmpty()) {
                item(key = "media") { MediaInfo(detail, target?.mediaFileId) }
            }
        }
        // Behind the status bar and the round buttons once the artwork is gone, so neither sits on text.
        Box(
            Modifier
                .fillMaxWidth()
                .background(background.copy(alpha = veil))
                .statusBarsPadding()
                .height(TopBarHeight),
        )
    }
}

@Composable
private fun Hero(title: String, logo: String?, artwork: String?, height: Dp, background: Color, signedIn: SignedInScope) {
    Box(Modifier.fillMaxWidth().height(height)) {
        AsyncImage(
            model = artwork,
            contentDescription = null,
            imageLoader = signedIn.images,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = 0.35f),
                    0.16f to Color.Transparent,
                    0.5f to Color.Transparent,
                    0.8f to background.copy(alpha = 0.88f),
                    1f to background,
                ),
            ),
        )
        Box(Modifier.align(Alignment.BottomCenter).padding(horizontal = 24.dp, vertical = 4.dp)) {
            TitleArt(logo, title, MaterialTheme.colorScheme.onSurface, Modifier.widthIn(max = 300.dp).height(minOf(96.dp, height * 0.3f))) {
                Text(
                    title,
                    style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Rating, file facts, genres, the play button, watched and favourite, the overview and each source's rating. */
@Composable
private fun Summary(
    detail: ItemDetail,
    target: PlayTarget?,
    vm: DetailViewModel,
    onPlay: (String, String, String?) -> Unit,
    onPickTracks: () -> Unit,
) {
    val item = detail.item
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        Modifier.widthIn(max = 640.dp).padding(horizontal = 24.dp).padding(top = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val rating = detail.rating
        val age = item.contentRating?.takeIf { it.isNotBlank() }
        if (rating != null || age != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                rating?.let {
                    Text(
                        buildAnnotatedString {
                            withStyle(SpanStyle(color = Star)) { append("★ ") }
                            append(String.format(Locale.ROOT, "%.1f", it))
                        },
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                age?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier
                            .border(BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface), RoundedCornerShape(4.dp))
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                    )
                }
            }
        }
        detail.facts(target).takeIf { it.isNotEmpty() }?.let {
            Text(it.joinToString("   "), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
        }
        detail.genres.takeIf { it.isNotEmpty() }?.let {
            Text(it.joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = muted, textAlign = TextAlign.Center)
        }
        if (target != null) {
            Button(
                onClick = {
                    onPlay(target.mediaFileId, item.title, target.episode?.let { episodeLabel(it.seasonNumber, it.episodeNumber, it.title) })
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.onSurface,
                    contentColor = MaterialTheme.colorScheme.surface,
                ),
                contentPadding = ButtonDefaults.contentPaddingFor(ButtonDefaults.MediumContainerHeight),
                modifier = Modifier.padding(top = 6.dp).fillMaxWidth(0.86f).widthIn(max = 420.dp),
            ) {
                Icon(painterResource(R.drawable.ic_play), contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(if (target.resumeMs > 0) "继续播放" else "播放", style = MaterialTheme.typography.titleMedium)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
            IconToggleButton(
                checked = detail.isPlayed,
                onCheckedChange = { vm.setPlayed(if (detail.isSeries) null else detail.primaryFileId, it) },
            ) {
                Icon(
                    painterResource(if (detail.isPlayed) R.drawable.ic_check_circle else R.drawable.ic_check_circle_outline),
                    contentDescription = "已看",
                    modifier = Modifier.size(28.dp),
                )
            }
            IconToggleButton(checked = detail.isFavorite, onCheckedChange = { vm.toggleFavorite() }) {
                Icon(
                    painterResource(if (detail.isFavorite) R.drawable.ic_favorite_filled else R.drawable.ic_favorite),
                    contentDescription = "收藏",
                    modifier = Modifier.size(28.dp),
                )
            }
            val file = target?.mediaFileId
            if (detail.audioTracks(file).size > 1 || detail.subtitleTracks(file).isNotEmpty()) {
                IconButton(onClick = onPickTracks) {
                    Icon(painterResource(R.drawable.ic_headphones), contentDescription = "音轨和字幕", modifier = Modifier.size(28.dp))
                }
            }
        }
        val episode = target?.episode
        val overview = item.overview?.takeIf { it.isNotBlank() }
        if (overview != null) {
            Overview(
                buildAnnotatedString {
                    if (episode != null) {
                        withStyle(SpanStyle(color = MaterialTheme.colorScheme.onSurface)) {
                            append("[${seasonName(detail, episode.seasonNumber)} · 第 ${episode.episodeNumber} 集] ")
                        }
                    }
                    append(overview)
                },
            )
        }
        detail.ratings.takeIf { it.isNotEmpty() }?.let { ratings ->
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                ratings.forEach { (source, value) ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            source,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier
                                .background(MaterialTheme.colorScheme.onSurfaceVariant, RoundedCornerShape(4.dp))
                                .padding(horizontal = 4.dp, vertical = 1.dp),
                        )
                        Text(value, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}

@Composable
private fun Overview(text: androidx.compose.ui.text.AnnotatedString) {
    var expanded by remember { mutableStateOf(false) }
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = if (expanded) Int.MAX_VALUE else 3,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp).clickable { expanded = !expanded },
    )
}

/**
 * The season picker, jumps to the first and last episode, ranges of episodes for long seasons and a
 * row of episode cards that starts at the one the play button would play.
 */
@Composable
private fun Episodes(detail: ItemDetail, vm: DetailViewModel, target: PlayTarget?, signedIn: SignedInScope, onPlay: (Episode) -> Unit) {
    val season = vm.season ?: return
    val episodes = remember(detail, season) {
        detail.episodes.filter { it.seasonNumber == season }.sortedBy { it.episodeNumber }
    }
    val start = episodes.indexOfFirst { it.id == target?.episode?.id }.coerceAtLeast(0)
    val row = key(season) { rememberLazyListState(initialFirstVisibleItemIndex = start) }
    val scope = rememberCoroutineScope()
    Column(Modifier.padding(top = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.padding(start = 12.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box {
                var menu by remember { mutableStateOf(false) }
                val seasons = detail.playableSeasons
                Row(
                    Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(enabled = seasons.size > 1) { menu = true }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(seasonName(detail, season), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    if (seasons.size > 1) Icon(painterResource(R.drawable.ic_arrow_drop_down), contentDescription = null)
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    seasons.forEach { number ->
                        DropdownMenuItem(
                            text = { Text(seasonName(detail, number)) },
                            onClick = {
                                menu = false
                                vm.season = number
                            },
                        )
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = { scope.launch { row.animateScrollToItem(0) } }) {
                Icon(painterResource(R.drawable.ic_first_page), contentDescription = "第一集")
            }
            IconButton(onClick = { scope.launch { row.animateScrollToItem(episodes.lastIndex.coerceAtLeast(0)) } }) {
                Icon(painterResource(R.drawable.ic_last_page), contentDescription = "最后一集")
            }
        }
        val size = if (episodes.size <= 100) 10 else 50
        if (episodes.size > size) {
            val ranges = remember(episodes, size) { episodes.chunked(size) }
            val current by remember(size) { derivedStateOf { row.firstVisibleItemIndex / size } }
            val chips = rememberLazyListState()
            LaunchedEffect(current) { chips.animateScrollToItem((current - 1).coerceAtLeast(0)) }
            LazyRow(state = chips, contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(ranges.size) { i ->
                    val chunk = ranges[i]
                    Surface(
                        onClick = { scope.launch { row.animateScrollToItem(i * size) } },
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (i == current) 0.18f else 0.06f),
                    ) {
                        Text(
                            "${chunk.first().episodeNumber}-${chunk.last().episodeNumber}",
                            style = MaterialTheme.typography.titleSmall,
                            color = if (i == current) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp),
                        )
                    }
                }
            }
        }
        LazyRow(state = row, contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(episodes, key = { it.id }) { episode ->
                EpisodeCard(
                    episode,
                    current = episode.id == target?.episode?.id,
                    signedIn = signedIn,
                    onMarkPlayed = { file -> vm.setPlayed(file, !episode.isPlayed) },
                ) { onPlay(episode) }
            }
        }
    }
}

/** Tap plays; a long press offers to mark the episode watched or not. */
@Composable
private fun EpisodeCard(
    episode: Episode,
    current: Boolean,
    signedIn: SignedInScope,
    onMarkPlayed: (fileId: String) -> Unit,
    onClick: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val file = episode.primaryFileId
    val shape = RoundedCornerShape(16.dp)
    Box {
        Column(
            Modifier
                .width(EpisodeWidth)
                .clip(shape)
                .combinedClickable(enabled = file != null, onClick = onClick, onLongClick = { menu = true }),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .then(if (current) Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, shape) else Modifier)
                    .padding(if (current) 2.dp else 0.dp)
                    .clip(if (current) RoundedCornerShape(14.dp) else shape)
                    .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)),
            ) {
                AsyncImage(
                    model = signedIn.client.imageUrl(episode.stillPath, 400),
                    contentDescription = null,
                    imageLoader = signedIn.images,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                if (episode.isPlayed) {
                    Icon(
                        painterResource(R.drawable.ic_check_circle),
                        contentDescription = "已看",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                            .background(MaterialTheme.colorScheme.surface, CircleShape)
                            .size(22.dp),
                    )
                } else if (episode.progress > 0f) {
                    LinearProgressIndicator(
                        progress = { episode.progress },
                        modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(8.dp),
                    )
                }
            }
            Text(
                listOfNotNull(String.format(Locale.ROOT, "E%02d", episode.episodeNumber), episode.title?.takeIf { it.isNotBlank() })
                    .joinToString(" · "),
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = if (file != null) Color.Unspecified else MaterialTheme.colorScheme.outline,
                modifier = Modifier.padding(top = 4.dp, start = 2.dp, end = 2.dp),
            )
            episode.overview?.takeIf { it.isNotBlank() }?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 2.dp),
                )
            }
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, offset = DpOffset(0.dp, 0.dp)) {
            DropdownMenuItem(
                text = { Text(if (episode.isPlayed) "标记为未看" else "标记为已看") },
                onClick = {
                    menu = false
                    file?.let(onMarkPlayed)
                },
            )
        }
    }
}

private val EpisodeWidth = 248.dp

/** The round buttons' row: 44dp buttons with 8dp above and below. */
private val TopBarHeight = 60.dp

@Composable
private fun Section(title: String, onMore: (() -> Unit)? = null, content: LazyListScope.() -> Unit) {
    Column(Modifier.padding(top = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .padding(horizontal = 12.dp)
                .clip(RoundedCornerShape(12.dp))
                .then(if (onMore != null) Modifier.clickable(onClick = onMore) else Modifier)
                .padding(horizontal = 8.dp, vertical = 2.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (onMore != null) Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null)
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}

/** The tracks inside the file the play button starts, one card per kind. */
@Composable
private fun MediaInfo(detail: ItemDetail, file: String?) {
    val cards = listOf(
        Triple("视频", R.drawable.ic_play, detail.videoTracks(file).map { it.pictureFacts.joinToString("\n") }),
        Triple("音频", R.drawable.ic_headphones, detail.audioTracks(file).map { it.label }),
        Triple("字幕", R.drawable.ic_subtitles, detail.subtitleTracks(file).map { it.label }),
    ).filter { it.third.isNotEmpty() }
    Section("媒体信息") {
        items(cards, key = { it.first }) { (name, icon, lines) ->
            Column(
                Modifier
                    .width(236.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(20.dp))
                    Text(name, style = MaterialTheme.typography.titleSmall)
                }
                lines.take(MAX_TRACK_LINES).forEach {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (lines.size > MAX_TRACK_LINES) {
                    Text("+${lines.size - MAX_TRACK_LINES}", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

private const val MAX_TRACK_LINES = 6

@Composable
private fun Cast(detail: ItemDetail, signedIn: SignedInScope) {
    Section("演职人员") {
        items(detail.cast.take(24)) { member ->
            Column(Modifier.width(76.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                AsyncImage(
                    model = signedIn.client.imageUrl(member.avatarSha256, 185),
                    contentDescription = null,
                    imageLoader = signedIn.images,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(68.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                )
                Spacer(Modifier.size(6.dp))
                Text(
                    member.name,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
                member.character?.takeIf { it.isNotBlank() }?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}
/**
 * Audio and subtitles of the file the play button starts, picked before playing. Sidecar subtitles
 * only show up once playback has started, so they are chosen in the player.
 */
@Composable
private fun TrackSheet(detail: ItemDetail, vm: DetailViewModel, onDismiss: () -> Unit) {
    val file = detail.playTarget()?.mediaFileId
    val audio = detail.audioTracks(file)
    val subtitles = detail.subtitleTracks(file)
    val picked = vm.tracks
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
            if (audio.size > 1) {
                item(key = "audio") { SheetTitle("音轨") }
                val current = picked.audio ?: audio.indexOfFirst { it.isDefault }.coerceAtLeast(0)
                items(audio.size) { i ->
                    PickRow(audio[i].label, i == current) { vm.tracks = picked.copy(audio = i) }
                }
            }
            if (subtitles.isNotEmpty()) {
                item(key = "subtitles") { SheetTitle("字幕") }
                item(key = "auto") { PickRow("自动", picked.text == TrackPick.Text.Auto) { vm.tracks = picked.copy(text = TrackPick.Text.Auto) } }
                item(key = "off") { PickRow("关闭", picked.text == TrackPick.Text.Off) { vm.tracks = picked.copy(text = TrackPick.Text.Off) } }
                items(subtitles.size) { i ->
                    val label = subtitles[i].label
                    val choice = TrackPick.Text.Embedded(i + 1, label)
                    PickRow(label, (picked.text as? TrackPick.Text.Embedded)?.ordinal == i + 1) { vm.tracks = picked.copy(text = choice) }
                }
            }
        }
    }
}

@Composable
private fun SheetTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 4.dp),
    )
}

@Composable
private fun PickRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .selectable(selected = selected, onClick = onClick, role = Role.RadioButton)
            .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(label, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** Skip intro / credits for the whole work or one season; only the super admin sees it. */
@Composable
private fun SkipRulesSheet(detail: ItemDetail, vm: DetailViewModel, onDismiss: () -> Unit) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val close: () -> Unit = { scope.launch { sheet.hide() }.invokeOnCompletion { onDismiss() } }
    var season by rememberSaveable { mutableStateOf<Int?>(null) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        Column(
            Modifier.padding(horizontal = 24.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("片头片尾", style = MaterialTheme.typography.titleLarge)
            val rules = vm.skipRules
            if (rules == null) {
                LoadingIndicator(Modifier.align(Alignment.CenterHorizontally))
                return@Column
            }
            val seasons = if (detail.isSeries) detail.playableSeasons else emptyList()
            if (seasons.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        FilterChip(selected = season == null, onClick = { season = null }, label = { Text("全剧") })
                    }
                    items(seasons) { number ->
                        FilterChip(selected = season == number, onClick = { season = number }, label = { Text(seasonName(detail, number)) })
                    }
                }
            }
            val rule = rules.firstOrNull { it.seasonNumber == season }
            var start by remember(season, rules) { mutableStateOf(formatClock(rule?.introStartMs ?: 0)) }
            var end by remember(season, rules) { mutableStateOf(formatClock(rule?.introEndMs ?: 0)) }
            var credits by remember(season, rules) { mutableStateOf(formatClock(rule?.creditsMs ?: 0)) }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ClockField("片头开始", "0:00", start, { start = it }, Modifier.weight(1f))
                ClockField("片头结束", "1:30", end, { end = it }, Modifier.weight(1f))
            }
            ClockField("片尾时长", "2:00", credits, { credits = it }, Modifier.fillMaxWidth())
            vm.skipError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
            Row(Modifier.align(Alignment.End), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(
                    enabled = !vm.skipSaving && rule != null,
                    onClick = { vm.saveSkipRule(SkipRule(season), close) },
                ) { Text("清除") }
                Button(
                    enabled = !vm.skipSaving,
                    onClick = {
                        val values = listOf(start, end, credits).map(::parseClock)
                        when {
                            values.any { it == null } -> vm.skipError = "时间格式示例：1:30 或 90"
                            values[1]!! > 0 && values[1]!! <= values[0]!! -> vm.skipError = "片头结束需晚于开始"
                            else -> vm.saveSkipRule(SkipRule(season, values[0]!!, values[1]!!, values[2]!!), close)
                        }
                    },
                ) { Text("保存") }
            }
        }
    }
}

@Composable
private fun ClockField(label: String, hint: String, value: String, onChange: (String) -> Unit, modifier: Modifier) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        placeholder = { Text(hint) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
        modifier = modifier,
    )
}

private fun seasonName(detail: ItemDetail, number: Int): String =
    detail.seasons.firstOrNull { it.seasonNumber == number }?.title?.takeIf { it.isNotBlank() }
        ?: if (number == 0) "特别篇" else "第 $number 季"
