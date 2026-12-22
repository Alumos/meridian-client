package app.meridian.client.api

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNamingStrategy

/** JSON settings matching the server: snake_case keys, unknown fields ignored. */
internal val MeridianJson = Json {
    namingStrategy = JsonNamingStrategy.SnakeCase
    ignoreUnknownKeys = true
    explicitNulls = false
    coerceInputValues = true
}

/** Every successful response is wrapped as `{ data, request_id }`. */
@Serializable
internal data class Envelope<T>(val data: T)

/** Error body (`application/problem+json`). */
@Serializable
internal data class Problem(
    val title: String = "",
    val status: Int = 0,
    val code: String = "",
    val detail: String = "",
)

@Serializable
internal data class LoginRequest(
    val username: String,
    val password: String,
    val rememberMe: Boolean = true,
    val deviceName: String? = null,
)

@Serializable
internal data class LoginResponse(val user: SessionUser)

@Serializable
data class SessionUser(
    val id: String,
    val username: String,
    val roleLabel: String = "",
    val role: String = "",
) {
    /** Only the super admin may change server-wide data such as skip rules. */
    val isAdmin: Boolean get() = role == "super_admin"
}

/** `GET /api/v1/cinema/home`. */
@Serializable
data class CinemaHome(
    val heroItems: List<ItemCard> = emptyList(),
    val continueWatching: List<ContinueWatching> = emptyList(),
    val nextUp: List<NextUp> = emptyList(),
    val recentlyAdded: List<ItemCard> = emptyList(),
    val favorites: List<ItemCard> = emptyList(),
    val libraries: List<LibraryShelf> = emptyList(),
) {
    /** Next-up episodes not already shown under continue watching; the server includes the in-progress one. */
    val upNext: List<NextUp>
        get() {
            val resuming = continueWatching.mapNotNullTo(HashSet()) { it.episodeId }
            return nextUp.filterNot { it.episodeId in resuming }
        }
}

/** A movie or series card. Image fields hold the image's SHA-256, see [MeridianClient.imageUrl]. */
@Serializable
data class ItemCard(
    val id: String,
    val libraryId: String,
    val mediaKind: String,
    val title: String,
    val originalTitle: String? = null,
    val releaseYear: Int? = null,
    val overview: String? = null,
    val posterPath: String? = null,
    val backdropPath: String? = null,
    val ratingTmdb: Float? = null,
    val ratingDouban: Float? = null,
    val libraryName: String = "",
    val primaryFileId: String? = null,
    val primaryDurationMs: Long? = null,
    val resumeFileId: String? = null,
    val resumePositionMs: Long = 0,
    val resumeDurationMs: Long = 0,
    val unplayedEpisodeCount: Int = 0,
    val isPlayed: Boolean = false,
    val isFavorite: Boolean = false,
    val contentRating: String? = null,
    val genreIds: List<Int> = emptyList(),
    val metadataJson: ItemMetadata = ItemMetadata(),
) {
    val logoPath: String? get() = metadataJson.logoSha

    val genres: List<String>
        get() = genreNames(genreIds)
}

@Serializable
data class ContinueWatching(
    val mediaItemId: String,
    val mediaKind: String,
    val title: String,
    val posterPath: String? = null,
    val backdropPath: String? = null,
    val mediaFileId: String,
    val episodeId: String? = null,
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    val episodeTitle: String? = null,
    val stillPath: String? = null,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
) {
    val progress: Float
        get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
}

@Serializable
data class NextUp(
    val mediaItemId: String,
    val seriesTitle: String,
    val posterPath: String? = null,
    val backdropPath: String? = null,
    val episodeId: String,
    val seasonNumber: Int,
    val episodeNumber: Int,
    val episodeTitle: String? = null,
    val stillPath: String? = null,
    val mediaFileId: String,
    val durationMs: Long? = null,
)

@Serializable
data class LibraryShelf(
    val libraryId: String,
    val name: String,
    val mediaKind: String,
    val totalItems: Long = 0,
    val items: List<ItemCard> = emptyList(),
)
