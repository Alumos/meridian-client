package app.meridian.client.api

import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

// The server's Emby-compatible side takes the same session token, and answers what its own API does
// not: a longer list of titles in progress, works like a given one, and the works of a person.

private val EmbyJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    coerceInputValues = true
}

@Serializable
private data class EmbyItems(
    @SerialName("Items") val items: List<EmbyItem> = emptyList(),
    @SerialName("TotalRecordCount") val total: Long = 0,
)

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
    @SerialName("People") val people: List<EmbyPerson> = emptyList(),
)

@Serializable
private data class EmbyPerson(
    @SerialName("Id") val id: String,
    @SerialName("Name") val name: String = "",
    @SerialName("Role") val role: String? = null,
    @SerialName("Type") val type: String = "",
    @SerialName("PrimaryImageTag") val image: String? = null,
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

private suspend inline fun <reified T> MeridianClient.emby(path: String, vararg parameters: Pair<String, Any>): T {
    val response = http.get("emby/$path") {
        token?.let { header("X-Emby-Token", it) }
        parameters.forEach { (name, value) -> parameter(name, value) }
    }
    if (!response.status.isSuccess()) {
        throw MeridianException(response.status.value, "", "请求失败（HTTP ${response.status.value}）")
    }
    return EmbyJson.decodeFromString<T>(response.bodyAsText())
}

/** Everything in progress, latest first, up to the server's limit of 50; the home page has only 12. */
suspend fun MeridianClient.allContinueWatching(): List<ContinueWatching> =
    emby<EmbyItems>("Users/me/Items/Resume", "Limit" to 50, "Fields" to "MediaSources").items.mapNotNull { item ->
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
    emby<EmbyItems>("Items/$itemId/Similar", "Limit" to 20).items.map { it.toCard() }

/** The cast of [itemId], then its directors and writers; each person once, whatever they did. */
suspend fun MeridianClient.people(itemId: String): List<CastMember> =
    emby<EmbyItem>("Users/me/Items/$itemId").people.groupBy { it.id }.map { (id, credits) ->
        CastMember(
            name = credits.first().name,
            character = credits.mapNotNull { it.part }.distinct().joinToString(" / ").ifEmpty { null },
            avatarSha256 = credits.firstNotNullOfOrNull { it.image },
            personId = id,
        )
    }

/** Works in the library that the person of [CastMember.personId] took part in, newest first. */
suspend fun MeridianClient.worksOf(personId: String, offset: Int = 0, limit: Int = MeridianClient.PAGE_SIZE): ItemPage =
    emby<EmbyItems>(
        "Users/me/Items",
        "PersonIds" to personId,
        "Recursive" to true,
        "IncludeItemTypes" to "Movie,Series",
        "SortBy" to "PremiereDate",
        "SortOrder" to "Descending",
        "StartIndex" to offset,
        "Limit" to limit,
    ).let { page -> ItemPage(page.items.map { it.toCard() }, page.total) }

private val EmbyPerson.part: String?
    get() = when (type) {
        "Director" -> "导演"
        "Writer" -> "编剧"
        else -> role?.takeIf { it.isNotBlank() }
    }

private fun EmbyItem.toCard() = ItemCard(
    id = id,
    libraryId = "",
    mediaKind = if (type == "Movie") "movie" else "tv",
    title = name,
    releaseYear = year,
    posterPath = imageTags["Primary"],
    ratingTmdb = rating,
    unplayedEpisodeCount = userData.unplayed ?: 0,
    isPlayed = userData.played,
)
