package app.meridian.client.ui.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import app.meridian.client.R
import app.meridian.client.SignedInScope
import app.meridian.client.api.Episode
import app.meridian.client.api.ItemDetail
import app.meridian.client.ui.LocalBottomBar
import app.meridian.client.ui.home.Artwork
import app.meridian.client.ui.home.episodeLabel
import coil3.compose.AsyncImage

@Composable
fun DetailScreen(
    signedIn: SignedInScope,
    itemId: String,
    onBack: () -> Unit,
    onSessionExpired: () -> Unit,
    onPlay: (fileId: String, title: String, subtitle: String?) -> Unit,
) {
    val vm = viewModel(key = itemId) { DetailViewModel(signedIn.client, itemId, onSessionExpired) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refreshQuietly() }
    Box(Modifier.fillMaxSize()) {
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
            is DetailState.Ready -> DetailContent(state.detail, vm, signedIn, onPlay)
        }
        FilledTonalIconButton(
            onClick = onBack,
            modifier = Modifier.statusBarsPadding().padding(8.dp),
        ) {
            Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "返回")
        }
    }
}

@Composable
private fun DetailContent(
    detail: ItemDetail,
    vm: DetailViewModel,
    signedIn: SignedInScope,
    onPlay: (String, String, String?) -> Unit,
) {
    val item = detail.item
    val target = detail.playTarget()
    val episodes = remember(detail, vm.season) {
        detail.episodes.filter { it.seasonNumber == vm.season }.sortedBy { it.episodeNumber }
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + LocalBottomBar.current + 32.dp,
        ),
    ) {
        item(key = "header") {
            Header(detail, signedIn)
        }
        item(key = "actions") {
            Column(
                Modifier.padding(horizontal = 20.dp).widthIn(max = 720.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (target != null) {
                    val label = target.episode?.let { "S${it.seasonNumber}E${it.episodeNumber}" }
                    Button(
                        onClick = {
                            onPlay(
                                target.mediaFileId,
                                item.title,
                                target.episode?.let { episodeLabel(it.seasonNumber, it.episodeNumber, it.title) },
                            )
                        },
                        contentPadding = ButtonDefaults.contentPaddingFor(ButtonDefaults.MediumContainerHeight),
                        modifier = Modifier.fillMaxWidth().widthIn(max = 420.dp),
                    ) {
                        Icon(painterResource(R.drawable.ic_play), contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            listOfNotNull(if (target.resumeMs > 0) "继续播放" else "播放", label).joinToString(" "),
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                }
                item.overview?.takeIf { it.isNotBlank() }?.let { Overview(it) }
            }
        }
        if (detail.isSeries && detail.playableSeasons.isNotEmpty()) {
            item(key = "seasons") {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(detail.playableSeasons) { number ->
                        FilterChip(
                            selected = number == vm.season,
                            onClick = { vm.season = number },
                            label = { Text(seasonName(detail, number)) },
                        )
                    }
                }
            }
            items(episodes, key = { it.id }) { episode ->
                EpisodeRow(episode, signedIn) {
                    episode.primaryFileId?.let { file ->
                        onPlay(file, item.title, episodeLabel(episode.seasonNumber, episode.episodeNumber, episode.title))
                    }
                }
            }
        }
    }
}

@Composable
private fun Header(detail: ItemDetail, signedIn: SignedInScope) {
    val item = detail.item
    val background = MaterialTheme.colorScheme.surface
    Box(Modifier.fillMaxWidth().aspectRatio(16f / 10f)) {
        AsyncImage(
            model = signedIn.client.imageUrl(item.backdropPath ?: item.posterPath, 1280),
            contentDescription = null,
            imageLoader = signedIn.images,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerHigh),
        )
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(0.45f to Color.Transparent, 1f to background),
            ),
        )
        Column(
            Modifier.align(Alignment.BottomStart).padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(item.title, style = MaterialTheme.typography.headlineMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val meta = listOfNotNull(
                item.releaseYear?.toString(),
                item.ratingTmdb?.takeIf { it > 0 }?.let { "%.1f".format(it) },
                detail.genres.take(3).joinToString(" / ").ifBlank { null },
            ).joinToString("  ·  ")
            if (meta.isNotBlank()) {
                Text(meta, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun Overview(text: String) {
    var expanded by remember { mutableStateOf(false) }
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = if (expanded) Int.MAX_VALUE else 4,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.clickable { expanded = !expanded },
    )
}

@Composable
private fun EpisodeRow(episode: Episode, signedIn: SignedInScope, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = episode.primaryFileId != null, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(EpisodeStillWidth)) {
            Artwork(signedIn.client.imageUrl(episode.stillPath, 400), ratio = 16f / 9f, width = EpisodeStillWidth)
            if (episode.progress > 0f) {
                LinearProgressIndicator(
                    progress = { episode.progress },
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(6.dp),
                )
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                listOfNotNull("${episode.episodeNumber}", episode.title?.takeIf { it.isNotBlank() }).joinToString(". "),
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                color = if (episode.primaryFileId != null) Color.Unspecified else MaterialTheme.colorScheme.outline,
            )
            episode.overview?.takeIf { it.isNotBlank() }?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private val EpisodeStillWidth = 152.dp

private fun seasonName(detail: ItemDetail, number: Int): String =
    detail.seasons.firstOrNull { it.seasonNumber == number }?.title?.takeIf { it.isNotBlank() }
        ?: if (number == 0) "特别篇" else "第 $number 季"
