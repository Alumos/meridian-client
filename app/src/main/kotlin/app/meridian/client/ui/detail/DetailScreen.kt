package app.meridian.client.ui.detail

import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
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
import app.meridian.client.api.CastMember
import app.meridian.client.api.Episode
import app.meridian.client.api.ItemDetail
import app.meridian.client.api.PlayTarget
import app.meridian.client.api.RatingSite
import app.meridian.client.api.SkipRule
import app.meridian.client.api.formatClock
import app.meridian.client.api.parseClock
import app.meridian.client.ui.LocalSideBar
import app.meridian.client.ui.common.AudioOutputSection
import app.meridian.client.ui.common.Chip
import app.meridian.client.ui.common.EdgeFade
import app.meridian.client.ui.common.TextMenu
import app.meridian.client.ui.common.scrollEdge
import app.meridian.client.ui.common.switchesAudioOutput
import app.meridian.client.ui.common.BarMenu
import app.meridian.client.ui.common.Failure
import app.meridian.client.ui.common.Field
import app.meridian.client.ui.common.Icon
import app.meridian.client.ui.common.Loading
import app.meridian.client.ui.common.Notice
import app.meridian.client.ui.common.PosterTile
import app.meridian.client.ui.common.Sheet
import app.meridian.client.ui.common.Spinner
import app.meridian.client.ui.common.TitleArt
import app.meridian.client.ui.common.fadeInto
import app.meridian.client.ui.common.pagePadding
import app.meridian.client.ui.common.rememberSeed
import app.meridian.client.ui.common.tappable
import app.meridian.client.ui.common.tinted
import app.meridian.client.ui.common.veiledButton
import app.meridian.client.ui.home.episodeLabel
import app.meridian.client.ui.player.TrackPick
import coil3.compose.AsyncImage
import java.util.Locale
import kotlinx.coroutines.launch
import ui.feice.mochi.basic.MochiBarButton
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonDefaults
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiContextMenu
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.basic.MochiItem
import ui.feice.mochi.basic.MochiProgressBar
import ui.feice.mochi.basic.MochiSheetContent
import ui.feice.mochi.basic.Text
import ui.feice.mochi.effect.glass.LocalMochiBackdrop
import ui.feice.mochi.effect.glass.mochiBackdropSource
import ui.feice.mochi.effect.glass.rememberMochiBackdrop
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiTitleBarDefaults
import ui.feice.mochi.theme.MochiTheme

@Composable
fun DetailScreen(
    signedIn: SignedInScope,
    itemId: String,
    onBack: () -> Unit,
    onSessionExpired: () -> Unit,
    onPlay: (fileId: String, title: String, subtitle: String?, tracks: TrackPick?) -> Unit,
    onOpen: (String) -> Unit,
    onOpenCollection: (tmdbId: Long, name: String) -> Unit,
    onOpenPerson: (personId: String, name: String) -> Unit,
) {
    val vm = viewModel(key = itemId) { DetailViewModel(signedIn.client, itemId, onSessionExpired) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refreshQuietly() }
    var editingSkips by rememberSaveable { mutableStateOf(false) }
    var picking by rememberSaveable { mutableStateOf<Picking?>(null) }
    val ready = vm.state as? DetailState.Ready
    val surface = MochiTheme.colorScheme.surface
    val backdrop = rememberMochiBackdrop(surface)
    // Opaque while loading too: it fades in over the page it was opened from.
    Box(Modifier.fillMaxSize().background(surface)) {
        Box(Modifier.fillMaxSize().mochiBackdropSource(backdrop)) {
            when (val state = vm.state) {
                DetailState.Loading -> Loading()
                is DetailState.Failed -> Failure(state.message, onRetry = { vm.load() })
                is DetailState.Ready -> DetailContent(
                    state.detail,
                    vm,
                    signedIn,
                    onPlay = { file, title, subtitle -> onPlay(file, title, subtitle, vm.tracks.takeIf { it != TrackPick() }) },
                    onPick = { picking = it },
                    onOpen = onOpen,
                    onOpenCollection = onOpenCollection,
                    onOpenPerson = onOpenPerson,
                )
            }
        }
        CompositionLocalProvider(LocalMochiBackdrop provides backdrop) {
            Row(Modifier.fillMaxWidth().padding(pagePadding()).padding(horizontal = 16.dp)) {
                MochiBackButton(onClick = onBack)
                Spacer(Modifier.weight(1f))
                if (vm.isAdmin && ready != null) {
                    BarMenu(R.drawable.ic_more_horiz, "更多", listOf("片头片尾")) {
                        vm.openSkipRules()
                        editingSkips = true
                    }
                }
            }
        }
    }
    Notice(vm.notice) { vm.notice = null }
    if (editingSkips && ready != null) SkipRulesSheet(ready.detail, vm) { editingSkips = false }
    ready?.detail?.let { detail ->
        when (picking) {
            Picking.Audio -> AudioSheet(detail, vm) { picking = null }
            Picking.Subtitles -> SubtitleSheet(detail, vm) { picking = null }
            null -> Unit
        }
    }
}

@Composable
private fun DetailContent(
    detail: ItemDetail,
    vm: DetailViewModel,
    signedIn: SignedInScope,
    onPlay: (String, String, String?) -> Unit,
    onPick: (Picking) -> Unit,
    onOpen: (String) -> Unit,
    onOpenCollection: (Long, String) -> Unit,
    onOpenPerson: (String, String) -> Unit,
) {
    val item = detail.item
    val target = detail.playTarget(vm.chosen)
    val surface = MochiTheme.colorScheme.surface
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val bar = with(LocalDensity.current) { (pagePadding().calculateTopPadding() + MochiTitleBarDefaults.Height).roundToPx() }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val portrait = maxWidth < 600.dp
        val artwork = if (portrait) {
            signedIn.client.imageUrl(item.posterPath ?: item.backdropPath, 780)
        } else {
            signedIn.client.imageUrl(item.backdropPath ?: item.posterPath, 1280)
        }
        // Read only while drawing, as on 首页.
        val background = animateColorAsState(tinted(rememberSeed(artwork), surface), tween(700), label = "page")
        // A landscape phone keeps the title in view.
        val heroHeight = if (portrait) maxWidth * 1.3f else (maxWidth * 9f / 16f).coerceAtMost(minOf(560.dp, maxHeight * 0.7f))
        val density = LocalDensity.current
        val covered by remember(heroHeight) {
            derivedStateOf {
                list.firstVisibleItemIndex > 0 ||
                    list.firstVisibleItemScrollOffset > with(density) { (heroHeight - MochiTitleBarDefaults.Height - 64.dp).toPx() }
            }
        }
        val veil = animateFloatAsState(if (covered) 1f else 0f, label = "veil")
        LazyColumn(
            state = list,
            modifier = Modifier.fillMaxSize().drawBehind { drawRect(background.value) },
            contentPadding = PaddingValues(bottom = pagePadding().calculateBottomPadding() + 32.dp),
        ) {
            item(key = "hero") { Hero(item.title, item.logoPath, artwork, heroHeight, background, signedIn) }
            item(key = "summary") {
                Box(Modifier.fillMaxWidth().padding(start = LocalSideBar.current), contentAlignment = Alignment.TopCenter) {
                    Summary(detail, target, vm, onPlay, onPick)
                }
            }
            if (detail.isSeries && detail.playableSeasons.isNotEmpty()) {
                item(key = "episodes") {
                    Episodes(detail, vm, target, signedIn) { episode ->
                        vm.chosen = episode.id
                        // What the page now says about it is above; bring that back if it was scrolled away.
                        if (list.firstVisibleItemIndex > 0) scope.launch { list.animateScrollToItem(1, -bar) }
                    }
                }
            }
            val people = vm.people.ifEmpty { detail.cast }
            if (people.isNotEmpty()) {
                item(key = "cast") { Cast(people, signedIn, onOpenPerson) }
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
                .height(pagePadding().calculateTopPadding() + MochiTitleBarDefaults.Height + EdgeFade)
                .scrollEdge({ background.value }, { veil.value }),
        )
    }
}

@Composable
private fun Hero(title: String, logo: String?, artwork: String?, height: Dp, background: State<Color>, signedIn: SignedInScope) {
    Box(Modifier.fillMaxWidth().height(height)) {
        AsyncImage(
            model = artwork,
            contentDescription = null,
            imageLoader = signedIn.images,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        Box(Modifier.fillMaxSize().fadeInto(background, clear = 0.5f, nearly = 0.8f))
        Box(Modifier.align(Alignment.BottomCenter).padding(start = LocalSideBar.current).padding(horizontal = 24.dp, vertical = 4.dp)) {
            TitleArt(logo, title, MochiTheme.colorScheme.onSurface, Modifier.widthIn(max = 300.dp).height(minOf(96.dp, height * 0.3f))) {
                Text(
                    title,
                    style = MochiTheme.textStyles.headlineLarge.copy(fontWeight = FontWeight.Bold, textAlign = TextAlign.Center),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Each site's rating, file facts, genres, the play button, watched and favourite, and the overview. */
@Composable
private fun Summary(
    detail: ItemDetail,
    target: PlayTarget?,
    vm: DetailViewModel,
    onPlay: (String, String, String?) -> Unit,
    onPick: (Picking) -> Unit,
) {
    val item = detail.item
    val muted = MochiTheme.colorScheme.onSurfaceVariant
    Column(
        Modifier.widthIn(max = 640.dp).padding(horizontal = 24.dp).padding(top = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val ratings = detail.ratings(vm.tomatoes)
        val age = item.contentRating?.takeIf { it.isNotBlank() }
        if (ratings.isNotEmpty() || age != null) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                ratings.forEach { (site, score) -> Rating(site, score) }
                age?.let {
                    Text(
                        it,
                        style = MochiTheme.textStyles.labelMedium,
                        modifier = Modifier
                            .border(BorderStroke(1.dp, MochiTheme.colorScheme.onSurface), RoundedCornerShape(4.dp))
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                    )
                }
            }
        }
        detail.facts(target).takeIf { it.isNotEmpty() }?.let {
            Text(it.joinToString("   "), style = MochiTheme.textStyles.bodyMedium.copy(textAlign = TextAlign.Center))
        }
        detail.genres.takeIf { it.isNotEmpty() }?.let {
            Text(it.joinToString(" · "), style = MochiTheme.textStyles.bodyMedium.copy(textAlign = TextAlign.Center), color = muted)
        }
        if (target != null) {
            MochiButton(
                onClick = {
                    onPlay(target.mediaFileId, item.title, target.episode?.let { episodeLabel(it.seasonNumber, it.episodeNumber, it.title) })
                },
                colors = MochiButtonDefaults.colors().copy(
                    container = MochiTheme.colorScheme.onSurface,
                    content = MochiTheme.colorScheme.surface,
                ),
                minHeight = 56.dp,
                modifier = Modifier.padding(top = 6.dp).widthIn(max = 420.dp).fillMaxWidth(0.86f),
            ) {
                Icon(painterResource(R.drawable.ic_play), contentDescription = null)
                Text(if (target.resumeMs > 0) "继续播放" else "播放", style = MochiTheme.textStyles.titleMedium)
            }
        }
        Row(Modifier.padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            val colors = veiledButton()
            MochiIconButton(onClick = { vm.setPlayed(if (detail.isSeries) null else detail.primaryFileId, !detail.isPlayed) }, colors = colors) {
                Icon(
                    painterResource(if (detail.isPlayed) R.drawable.ic_check_circle else R.drawable.ic_check_circle_outline),
                    contentDescription = if (detail.isPlayed) "标记为未看" else "标记为已看",
                )
            }
            MochiIconButton(onClick = { vm.toggleFavorite() }, colors = colors) {
                Icon(
                    painterResource(if (detail.isFavorite) R.drawable.ic_favorite_filled else R.drawable.ic_favorite),
                    contentDescription = if (detail.isFavorite) "取消收藏" else "收藏",
                )
            }
            val file = target?.mediaFileId
            val context = LocalContext.current
            if (file != null && (detail.audioTracks(file).size > 1 || remember { context.switchesAudioOutput() })) {
                MochiIconButton(onClick = { onPick(Picking.Audio) }, colors = colors) {
                    Icon(painterResource(R.drawable.ic_headphones), contentDescription = "音轨和播放设备")
                }
            }
            if (detail.subtitleTracks(file).isNotEmpty()) {
                MochiIconButton(onClick = { onPick(Picking.Subtitles) }, colors = colors) {
                    Icon(painterResource(R.drawable.ic_subtitles), contentDescription = "字幕")
                }
            }
        }
        val episode = target?.episode
        val overview = episode?.overview?.takeIf { it.isNotBlank() && episode.id == vm.chosen }
            ?: item.overview?.takeIf { it.isNotBlank() }
        if (overview != null) {
            Overview(
                buildAnnotatedString {
                    if (episode != null) {
                        withStyle(SpanStyle(color = MochiTheme.colorScheme.onSurface)) {
                            append("[${seasonName(detail, episode.seasonNumber)} · 第 ${episode.episodeNumber} 集] ")
                        }
                    }
                    append(overview)
                },
            )
        }
    }
}

/** A site's mark and its score. The marks are drawn here because the sites' logos are not licensed to us. */
@Composable
private fun Rating(site: RatingSite, score: String) {
    Row(
        Modifier.clearAndSetSemantics { contentDescription = "${site.label} $score" },
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when (site) {
            RatingSite.Imdb -> SiteMark(site.label, SolidColor(Color(0xFFF5C518)), Color.Black)
            RatingSite.Tomatoes -> Image(painterResource(R.drawable.ic_tomato), contentDescription = null, Modifier.size(20.dp))
            RatingSite.Tmdb -> SiteMark(site.label, Brush.horizontalGradient(listOf(Color(0xFF90CEA1), Color(0xFF01B4E4))), Color(0xFF0D253F))
        }
        Text(score, style = MochiTheme.textStyles.titleMedium)
    }
}

@Composable
private fun SiteMark(name: String, background: Brush, color: Color) {
    Text(
        name,
        style = MochiTheme.textStyles.labelSmall.copy(fontWeight = FontWeight.Black),
        color = color,
        modifier = Modifier.background(background, RoundedCornerShape(4.dp)).padding(horizontal = 5.dp, vertical = 2.dp),
    )
}

@Composable
private fun Overview(text: AnnotatedString) {
    var expanded by remember(text) { mutableStateOf(false) }
    BasicText(
        text,
        style = MochiTheme.textStyles.bodyMedium.copy(color = MochiTheme.colorScheme.onSurfaceVariant),
        maxLines = if (expanded) Int.MAX_VALUE else 3,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp).tappable(RoundedCornerShape(8.dp)) { expanded = !expanded },
    )
}

/**
 * The season picker, jumps to the first and last episode, ranges of episodes for long seasons and a
 * row of episode cards that starts at the one the play button would play.
 */
@Composable
private fun Episodes(detail: ItemDetail, vm: DetailViewModel, target: PlayTarget?, signedIn: SignedInScope, onChoose: (Episode) -> Unit) {
    val season = vm.season ?: return
    val episodes = remember(detail, season) {
        detail.episodes.filter { it.seasonNumber == season }.sortedBy { it.episodeNumber }
    }
    val start = episodes.indexOfFirst { it.id == target?.episode?.id }.coerceAtLeast(0)
    val row = key(season) { rememberLazyListState(initialFirstVisibleItemIndex = start) }
    val scope = rememberCoroutineScope()
    Column(Modifier.padding(top = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            Modifier.padding(start = LocalSideBar.current).padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val seasons = detail.playableSeasons
            if (seasons.size > 1) {
                TextMenu(
                    label = seasonName(detail, season),
                    options = remember(detail) { seasons.map { seasonName(detail, it) } },
                    selected = seasons.indexOf(season),
                    style = MochiTheme.textStyles.titleLarge,
                ) { vm.season = seasons[it] }
            } else {
                Text(seasonName(detail, season), style = MochiTheme.textStyles.titleLarge)
            }
            Spacer(Modifier.weight(1f))
            MochiIconButton(onClick = { scope.launch { row.animateScrollToItem(0) } }, colors = veiledButton(), size = 40.dp) {
                Icon(painterResource(R.drawable.ic_first_page), contentDescription = "第一集")
            }
            MochiIconButton(
                onClick = { scope.launch { row.animateScrollToItem(episodes.lastIndex.coerceAtLeast(0)) } },
                colors = veiledButton(),
                size = 40.dp,
            ) {
                Icon(painterResource(R.drawable.ic_last_page), contentDescription = "最后一集")
            }
        }
        val size = if (episodes.size <= 100) 10 else 50
        if (episodes.size > size) {
            val ranges = remember(episodes, size) { episodes.chunked(size) }
            // The last few episodes never reach the left edge, so the end of the row counts as theirs.
            val current by remember(row, size) {
                derivedStateOf {
                    if (row.canScrollBackward && !row.canScrollForward) ranges.lastIndex else row.firstVisibleItemIndex / size
                }
            }
            val chips = key(season) { rememberLazyListState() }
            LaunchedEffect(chips, current) { chips.animateScrollToItem((current - 1).coerceAtLeast(0)) }
            LazyRow(state = chips, contentPadding = PaddingValues(start = LocalSideBar.current + 20.dp, end = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(ranges.size) { i ->
                    val chunk = ranges[i]
                    Chip(
                        label = "${chunk.first().episodeNumber}-${chunk.last().episodeNumber}",
                        selected = i == current,
                        onClick = { scope.launch { row.animateScrollToItem(i * size) } },
                    )
                }
            }
        }
        LazyRow(state = row, contentPadding = PaddingValues(start = LocalSideBar.current + 20.dp, end = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(episodes, key = { it.id }) { episode ->
                EpisodeCard(
                    episode,
                    current = episode.id == target?.episode?.id,
                    signedIn = signedIn,
                    onMarkPlayed = { file -> vm.setPlayed(file, !episode.isPlayed) },
                ) { onChoose(episode) }
            }
        }
    }
}

/** Tap makes the page about this episode; a long press offers to mark the episode watched or not. */
@Composable
private fun EpisodeCard(
    episode: Episode,
    current: Boolean,
    signedIn: SignedInScope,
    onMarkPlayed: (fileId: String) -> Unit,
    onClick: () -> Unit,
) {
    val file = episode.primaryFileId
    val shape = RoundedCornerShape(16.dp)
    MochiContextMenu(
        items = listOf(MochiItem(if (episode.isPlayed) "标记为未看" else "标记为已看")),
        onItemClick = { file?.let(onMarkPlayed) },
        enabled = file != null,
    ) {
        Column(
            Modifier.width(EpisodeWidth).semantics { selected = current }.tappable(shape, enabled = file != null, onClick = onClick),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .then(if (current) Modifier.border(2.dp, MochiTheme.colorScheme.onSurface, shape) else Modifier)
                    .padding(if (current) 2.dp else 0.dp)
                    .clip(if (current) RoundedCornerShape(14.dp) else shape)
                    .background(MochiTheme.colorScheme.onSurface.copy(alpha = 0.08f)),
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
                        tint = MochiTheme.colorScheme.primary,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                            .background(MochiTheme.colorScheme.surface, CircleShape)
                            .size(22.dp),
                    )
                } else if (episode.progress > 0f) {
                    MochiProgressBar(episode.progress, Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(8.dp))
                }
            }
            Text(
                listOfNotNull(String.format(Locale.ROOT, "E%02d", episode.episodeNumber), episode.title?.takeIf { it.isNotBlank() })
                    .joinToString(" · "),
                style = MochiTheme.textStyles.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = if (file != null) Color.Unspecified else MochiTheme.colorScheme.outline,
                modifier = Modifier.padding(top = 4.dp, start = 2.dp, end = 2.dp),
            )
            episode.overview?.takeIf { it.isNotBlank() }?.let {
                Text(
                    it,
                    style = MochiTheme.textStyles.bodySmall,
                    color = MochiTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 2.dp),
                )
            }
        }
    }
}

private val EpisodeWidth = 248.dp

@Composable
private fun Section(title: String, onMore: (() -> Unit)? = null, content: LazyListScope.() -> Unit) {
    Column(Modifier.padding(top = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .padding(start = LocalSideBar.current)
                .padding(horizontal = 12.dp)
                .then(if (onMore != null) Modifier.tappable(RoundedCornerShape(12.dp), onClick = onMore) else Modifier)
                .padding(horizontal = 8.dp, vertical = 2.dp),
        ) {
            Text(title, style = MochiTheme.textStyles.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (onMore != null) Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null)
        }
        LazyRow(
            contentPadding = PaddingValues(start = LocalSideBar.current + 20.dp, end = 20.dp),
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
        // One item rather than three: a lazy row does not let cards take the height of the tallest.
        item {
            Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                cards.forEach { (name, icon, lines) -> TrackCard(name, icon, lines) }
            }
        }
    }
}

@Composable
private fun TrackCard(name: String, @DrawableRes icon: Int, lines: List<String>) {
    Column(
        Modifier
            .width(236.dp)
            .fillMaxHeight()
            .clip(RoundedCornerShape(20.dp))
            .background(MochiTheme.colorScheme.onSurface.copy(alpha = 0.07f))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(20.dp))
            Text(name, style = MochiTheme.textStyles.titleSmall)
        }
        lines.take(MAX_TRACK_LINES).forEach {
            Text(it, style = MochiTheme.textStyles.bodySmall, color = MochiTheme.colorScheme.onSurfaceVariant)
        }
        if (lines.size > MAX_TRACK_LINES) {
            Text("+${lines.size - MAX_TRACK_LINES}", style = MochiTheme.textStyles.labelMedium)
        }
    }
}

private const val MAX_TRACK_LINES = 6

@Composable
private fun Cast(people: List<CastMember>, signedIn: SignedInScope, onOpen: (String, String) -> Unit) {
    Section("演职人员") {
        items(people) { member ->
            Column(
                Modifier.width(76.dp).tappable(RoundedCornerShape(12.dp), enabled = member.personId != null) {
                    member.personId?.let { onOpen(it, member.name) }
                },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                AsyncImage(
                    model = signedIn.client.imageUrl(member.avatarSha256, 185),
                    contentDescription = null,
                    imageLoader = signedIn.images,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(68.dp)
                        .clip(CircleShape)
                        .background(MochiTheme.colorScheme.onSurface.copy(alpha = 0.1f)),
                )
                Spacer(Modifier.size(6.dp))
                Text(
                    member.name,
                    style = MochiTheme.textStyles.labelLarge.copy(textAlign = TextAlign.Center),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                member.character?.takeIf { it.isNotBlank() }?.let {
                    Text(
                        it,
                        style = MochiTheme.textStyles.labelSmall.copy(textAlign = TextAlign.Center),
                        color = MochiTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

private enum class Picking { Audio, Subtitles }

/** The audio track of the file the play button starts, picked before playing, and what the sound comes out of. */
@Composable
private fun AudioSheet(detail: ItemDetail, vm: DetailViewModel, onDismiss: () -> Unit) {
    val audio = detail.audioTracks(detail.playTarget(vm.chosen)?.mediaFileId)
    Sheet("音频", onDismiss) {
        MochiSheetContent(verticalArrangement = Arrangement.spacedBy(24.dp)) {
            if (audio.isNotEmpty()) {
                val current = vm.tracks.audio ?: audio.indexOfFirst { it.isDefault }.coerceAtLeast(0)
                MochiListSection(header = "音轨") {
                    audio.forEachIndexed { i, track ->
                        MochiListRow(track.label, onClick = { vm.tracks = vm.tracks.copy(audio = i) }, checked = i == current)
                    }
                }
            }
            AudioOutputSection()
        }
    }
}

/** Subtitles inside that file. Sidecar ones only show up once playback has started, so they are chosen in the player. */
@Composable
private fun SubtitleSheet(detail: ItemDetail, vm: DetailViewModel, onDismiss: () -> Unit) {
    val choices = listOf("自动" to TrackPick.Text.Auto, "关闭" to TrackPick.Text.Off) +
        detail.subtitleTracks(detail.playTarget(vm.chosen)?.mediaFileId)
            .mapIndexed { i, track -> track.label to TrackPick.Text.Embedded(i + 1, track.label) }
    Sheet("字幕", onDismiss) {
        MochiSheetContent {
            MochiListSection {
                choices.forEach { (label, choice) ->
                    MochiListRow(label, onClick = { vm.tracks = vm.tracks.copy(text = choice) }, checked = vm.tracks.text == choice)
                }
            }
        }
    }
}

/** Skip intro / credits for the whole work or one season; only the super admin sees it. */
@Composable
private fun SkipRulesSheet(detail: ItemDetail, vm: DetailViewModel, onDismiss: () -> Unit) {
    var season by rememberSaveable { mutableStateOf<Int?>(null) }
    val rules = vm.skipRules
    val rule = rules?.firstOrNull { it.seasonNumber == season }
    var start by remember(season, rules) { mutableStateOf(formatClock(rule?.introStartMs ?: 0)) }
    var end by remember(season, rules) { mutableStateOf(formatClock(rule?.introEndMs ?: 0)) }
    var credits by remember(season, rules) { mutableStateOf(formatClock(rule?.creditsMs ?: 0)) }
    val save: (close: () -> Unit) -> Unit = { close ->
        val values = listOf(start, end, credits).map(::parseClock)
        when {
            values.any { it == null } -> vm.skipError = "时间格式示例：1:30 或 90"
            values[1]!! > 0 && values[1]!! <= values[0]!! -> vm.skipError = "片头结束需晚于开始"
            else -> vm.saveSkipRule(SkipRule(season, values[0]!!, values[1]!!, values[2]!!), close)
        }
    }
    Sheet(
        "片头片尾",
        onDismiss,
        action = { close -> if (rules != null) MochiBarButton("保存", onClick = { save(close) }, enabled = !vm.skipSaving) },
    ) { close ->
        MochiSheetContent {
            if (rules == null) {
                Spinner(Modifier.align(Alignment.CenterHorizontally))
                return@MochiSheetContent
            }
            val seasons = if (detail.isSeries) detail.playableSeasons else emptyList()
            if (seasons.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { Chip("全剧", selected = season == null, onClick = { season = null }) }
                    items(seasons) { Chip(seasonName(detail, it), selected = season == it, onClick = { season = it }) }
                }
            }
            val keyboard = KeyboardOptions(keyboardType = KeyboardType.Ascii)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Field("片头开始", start, { start = it }, Modifier.weight(1f), "0:00", keyboard = keyboard)
                Field("片头结束", end, { end = it }, Modifier.weight(1f), "1:30", keyboard = keyboard)
            }
            Field("片尾时长", credits, { credits = it }, placeholder = "2:00", keyboard = keyboard)
            vm.skipError?.let { Text(it, color = MochiTheme.colorScheme.error, style = MochiTheme.textStyles.bodyMedium) }
            if (rule != null) {
                MochiButton(
                    onClick = { vm.saveSkipRule(SkipRule(season), close) },
                    enabled = !vm.skipSaving,
                    style = MochiButtonStyle.Text,
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                ) { Text("清除") }
            }
        }
    }
}

private fun seasonName(detail: ItemDetail, number: Int): String =
    detail.seasons.firstOrNull { it.seasonNumber == number }?.title?.takeIf { it.isNotBlank() }
        ?: if (number == 0) "特别篇" else "第 $number 季"
