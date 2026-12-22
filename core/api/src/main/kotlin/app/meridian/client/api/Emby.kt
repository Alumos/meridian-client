package app.meridian.client.api

import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

// The server's Emby-compatible side takes the same session token, and answers two things its own
// API does not: a longer list of titles in progress, and works like a given one.

private val EmbyJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    coerceInputValues = true
}

@Serializable
private data class EmbyItems(@SerialName("Items") val items: List<EmbyItem> = emptyList())

@Serializable
private data class EmbyItem(
    @SerialName("Id") val id: String,
    @SerialName("Name") val name: String = "",
    @SerialName("Type") val type: String = "",
    @SerialName("SeriesId") val seriesId: String? = null,
    @SerialName("SeriesName") val seriesName: String? = null,
    @SerialName("ParentIndexNumber") val season: Int? = null,
    @SerialName("IndexNumber") val episode: Int? = null,
    @SerialName("ProductionYear") val year: Int? = null,
    @SerialName("CommunityRating") val rating: Float? = null,
    @SerialName("RunTimeTicks") val runTimeTicks: Long? = null,
    @SerialName("ImageTags") val imageTags: Map<String, String> = emptyMap(),
    @SerialName("BackdropImageTags") val backdrops: List<String> = emptyList(),
    @SerialName("ParentBackdropImageTags") val parentBackdrops: List<String> = emptyList(),
    @SerialName("UserData") val userData: EmbyUserData = EmbyUserData(),
    @SerialName("MediaSources") val sources: List<EmbySource> = emptyList(),
)

@Serializable
private data class EmbyUserData(
    @SerialName("PlaybackPositionTicks") val positionTicks: Long = 0,
    @SerialName("UnplayedItemCount") val unplayed: Int? = null,
    @SerialName("Played") val played: Boolean = false,
)

@Serializable
private data class EmbySource(@SerialName("Id") val id: String)

private const val TICKS_PER_MS = 10_000L

private suspend fun MeridianClient.emby(path: String, vararg parameters: Pair<String, Any>): List<EmbyItem> {
    val response = http.get("emby/$path") {
        token?.let { header("X-Emby-Token", it) }
        parameters.forEach { (name, value) -> parameter(name, value) }
    }
    if (!response.status.isSuccess()) {
        throw MeridianException(response.status.value, "", "请求失败（HTTP ${response.status.value}）")
    }
    return EmbyJson.decodeFromString<EmbyItems>(response.bodyAsText()).items
}

/** Everything in progress, latest first, up to the server's limit of 50; the home page has only 12. */
suspend fun MeridianClient.allContinueWatching(): List<ContinueWatching> =
    emby("Users/me/Items/Resume", "Limit" to 50, "Fields" to "MediaSources").mapNotNull { item ->
        val file = item.sources.firstOrNull()?.id ?: return@mapNotNull null
        val episode = item.type == "Episode"
        ContinueWatching(
            mediaItemId = item.seriesId ?: item.id,
            mediaKind = if (episode) "tv" else "movie",
            title = item.seriesName ?: item.name,
            backdropPath = (item.backdrops + item.parentBackdrops).firstOrNull(),
            stillPath = item.imageTags["Primary"].takeIf { episode },
            mediaFileId = file,
            episodeId = item.id.takeIf { episode },
            seasonNumber = item.season,
            episodeNumber = item.episode,
            episodeTitle = item.name.takeIf { episode },
            positionMs = item.userData.positionTicks / TICKS_PER_MS,
            durationMs = (item.runTimeTicks ?: 0) / TICKS_PER_MS,
        )
    }

/** Works in the library sharing genres or cast with [itemId], closest first. */
suspend fun MeridianClient.similar(itemId: String): List<ItemCard> =
    emby("Items/$itemId/Similar", "Limit" to 20).map { item ->
        ItemCard(
            id = item.id,
            libraryId = "",
            mediaKind = if (item.type == "Movie") "movie" else "tv",
            title = item.name,
            releaseYear = item.year,
            posterPath = item.imageTags["Primary"],
            ratingTmdb = item.rating,
            unplayedEpisodeCount = item.userData.unplayed ?: 0,
            isPlayed = item.userData.played,
        )
    }
