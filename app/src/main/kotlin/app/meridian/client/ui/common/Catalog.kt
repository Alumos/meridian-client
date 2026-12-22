package app.meridian.client.ui.common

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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.meridian.client.api.CollectionSummary
import app.meridian.client.api.ItemCard
import app.meridian.client.api.MeridianException
import app.meridian.client.ui.LocalBottomBar
import app.meridian.client.ui.LocalSignedIn
import coil3.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Loads a list one page at a time. A [reset] drops whatever is in flight, so answers to an
 * older filter never land in the new list.
 */
class Pager<T>(
    private val scope: CoroutineScope,
    private val onSessionExpired: () -> Unit,
    private val load: suspend (offset: Int) -> Pair<List<T>, Long>,
) {
    var items by mutableStateOf<List<T>>(emptyList())
        private set
    /** Matches on the server; -1 until the first page arrives. */
    var total by mutableLongStateOf(-1L)
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    private var generation = 0

    val done: Boolean
        get() = total >= 0 && items.size >= total

    fun reset() {
        generation++
        items = emptyList()
        total = -1
        error = null
        loading = false
        more()
    }

    fun clear() {
        generation++
        items = emptyList()
        total = -1
        error = null
        loading = false
    }

    fun more() {
        if (!loading && !done) fetch(items)
    }

    /** Changes items in place, after an action on one of them. */
    fun update(change: (T) -> T) {
        items = items.map(change)
    }

    /** Reads the first page again, keeping the list on screen until it arrives. */
    fun refresh() = fetch(emptyList())

    /** Loads the page after [kept] and shows both. */
    private fun fetch(kept: List<T>) {
        val mine = ++generation
        loading = true
        error = null
        scope.launch {
            try {
                val (page, count) = load(kept.size)
                if (mine != generation) return@launch
                items = kept + page
                // A short page means the server has no more, whatever the count said.
                total = if (page.isEmpty()) items.size.toLong() else count
            } catch (e: CancellationException) {
                throw e
            } catch (e: MeridianException) {
                if (mine == generation) {
                    if (e.status == 401) onSessionExpired() else error = e.message
                }
            } catch (e: Exception) {
                if (mine == generation) error = "连不上服务器：${e.message ?: e::class.simpleName}"
            } finally {
                if (mine == generation) loading = false
            }
        }
    }
}

/** Poster grid that asks for the next page near the end; [header] goes above at full width. */
@Composable
fun <T> PagedGrid(
    pager: Pager<T>,
    key: (T) -> Any,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    empty: String? = null,
    state: LazyGridState = rememberLazyGridState(),
    columns: GridCells = GridCells.Adaptive(112.dp),
    header: LazyGridScope.() -> Unit = {},
    tile: @Composable (T) -> Unit,
) {
    val nearEnd by remember {
        derivedStateOf {
            val last = state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= state.layoutInfo.totalItemsCount - 12
        }
    }
    LaunchedEffect(nearEnd, pager.items.size) { if (nearEnd && pager.items.isNotEmpty()) pager.more() }
    Box(modifier.fillMaxSize()) {
        LazyVerticalGrid(
            columns = columns,
            state = state,
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = contentPadding.calculateTopPadding() + 8.dp,
                bottom = contentPadding.calculateBottomPadding() + LocalBottomBar.current + 24.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            header()
            items(pager.items, key = key) { tile(it) }
            if (pager.loading && pager.items.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Box(Modifier.fillMaxWidth().padding(16.dp), Alignment.Center) { LoadingIndicator() }
                }
            }
        }
        val error = pager.error
        when {
            pager.items.isNotEmpty() -> Unit
            error != null -> Column(
                Modifier.align(Alignment.Center).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(error, style = MaterialTheme.typography.bodyLarge)
                Button(onClick = { pager.reset() }) { Text("重试") }
            }
            pager.loading -> LoadingIndicator(Modifier.align(Alignment.Center))
            pager.total == 0L && empty != null -> Text(
                empty,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.Center).padding(24.dp),
            )
        }
    }
}

/** Fills its cell: poster with episodes left and rating on it, then title and year. */
@Composable
fun PosterTile(item: ItemCard, onOpen: (String) -> Unit, modifier: Modifier = Modifier) {
    Tile(
        image = item.posterPath,
        title = item.title,
        subtitle = item.releaseYear?.toString(),
        topEnd = item.unplayedEpisodeCount.takeIf { it > 0 }?.toString(),
        bottomEnd = (item.ratingTmdb ?: item.ratingDouban)?.takeIf { it > 0 }?.let { "★ " + String.format(Locale.ROOT, "%.1f", it) },
        onClick = { onOpen(item.id) },
        modifier = modifier,
    )
}

@Composable
fun CollectionTile(collection: CollectionSummary, onOpen: (CollectionSummary) -> Unit, modifier: Modifier = Modifier) {
    Tile(
        image = collection.posterPath,
        title = collection.name,
        subtitle = listOfNotNull(collection.years, "${collection.itemCount} 部").joinToString(" · "),
        topEnd = null,
        bottomEnd = null,
        onClick = { onOpen(collection) },
        modifier = modifier,
    )
}

internal val TileShape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp, bottomStart = 4.dp, bottomEnd = 4.dp)

@Composable
private fun Tile(
    image: String?,
    title: String,
    subtitle: String?,
    topEnd: String?,
    bottomEnd: String?,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    val signedIn = LocalSignedIn.current
    Column(modifier.clip(TileShape).clickable(onClick = onClick), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box {
            AsyncImage(
                model = signedIn.client.imageUrl(image, 342),
                contentDescription = null,
                imageLoader = signedIn.images,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(2f / 3f)
                    .clip(MaterialTheme.shapes.large)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            )
            topEnd?.let { Badge(it, Modifier.align(Alignment.TopEnd).padding(6.dp), round = true) }
            bottomEnd?.let { Badge(it, Modifier.align(Alignment.BottomEnd).padding(6.dp), round = false) }
        }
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
}

/** Light text on a dark scrim, readable over any artwork. */
@Composable
internal fun Badge(text: String, modifier: Modifier, round: Boolean) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = Color.White,
        modifier = modifier
            .clip(if (round) RoundedCornerShape(50) else RoundedCornerShape(8.dp))
            .background(Color.Black.copy(alpha = 0.55f))
            .padding(horizontal = 7.dp, vertical = 2.dp),
    )
}
