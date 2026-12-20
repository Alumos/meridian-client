package app.meridian.client.api

import kotlinx.serialization.Serializable

/** One page of `GET /api/v1/cinema/items`; [total] counts every match. */
@Serializable
data class ItemPage(val items: List<ItemCard> = emptyList(), val total: Long = 0)

/** A film series from TMDb, as grouped by the server. */
@Serializable
data class CollectionSummary(
    val tmdbId: Long,
    val name: String,
    val itemCount: Long = 0,
    val posterPath: String? = null,
    val backdropPath: String? = null,
    val firstYear: Int? = null,
    val lastYear: Int? = null,
    val rating: Float? = null,
) {
    val years: String?
        get() = when {
            firstYear == null -> null
            lastYear == null || lastYear == firstYear -> "$firstYear"
            else -> "$firstYear–$lastYear"
        }
}

@Serializable
data class CollectionPage(val items: List<CollectionSummary> = emptyList(), val total: Long = 0)

@Serializable
data class CollectionDetail(val collection: CollectionSummary, val items: List<ItemCard> = emptyList())

/** Orders the server accepts for works; a search ranks by match instead. */
enum class ItemSort(val wire: String) { Updated("updated"), Rating("rating"), Year("year"), Title("title") }
