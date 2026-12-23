package app.meridian.client.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.meridian.client.api.LibraryShelf
import app.meridian.client.ui.LocalSignedIn
import coil3.compose.AsyncImage
import ui.feice.mochi.basic.Text
import ui.feice.mochi.theme.MochiTheme

/** A library as a 16:9 card: its cover when it has one, else its posters fanned out, with its name if [named]. */
@Composable
fun LibraryCover(shelf: LibraryShelf, modifier: Modifier = Modifier, named: Boolean = true) {
    val signedIn = LocalSignedIn.current
    var covered by remember(shelf.libraryId) { mutableStateOf(false) }
    Box(
        modifier
            .aspectRatio(16f / 9f)
            .clip(LibraryCoverShape)
            // A veil of the text colour, so the card takes on the page's tint instead of sitting on it in grey.
            .background(MochiTheme.colorScheme.onSurface.copy(alpha = 0.07f)),
    ) {
        if (!covered) PosterFan(shelf, named)
        AsyncImage(
            model = signedIn.client.libraryCoverUrl(shelf.libraryId),
            contentDescription = shelf.name,
            imageLoader = signedIn.images,
            contentScale = ContentScale.Crop,
            onSuccess = { covered = true },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
private fun BoxScope.PosterFan(shelf: LibraryShelf, named: Boolean) {
    val signedIn = LocalSignedIn.current
    if (named) {
        Column(Modifier.align(Alignment.CenterStart).padding(start = 18.dp).width(100.dp)) {
            Text(
                shelf.name,
                style = MochiTheme.textStyles.titleLarge.copy(fontWeight = FontWeight.Bold),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                "${shelf.totalItems} 部",
                style = MochiTheme.textStyles.labelMedium,
                color = MochiTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    val posters = shelf.items.mapNotNull { it.posterPath }.take(3)
    Box(
        Modifier
            .align(if (named) Alignment.CenterEnd else Alignment.Center)
            .padding(end = if (named) 12.dp else 0.dp)
            .size(width = 118.dp, height = 112.dp),
    ) {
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
                    .background(MochiTheme.colorScheme.surfaceContainerHighest),
            )
        }
    }
}

internal val LibraryCoverShape = RoundedCornerShape(20.dp)
private val FanAngles = listOf(-10f, -3f, 6f)
