package app.meridian.client.api

import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.request.put
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/** A title found outside the library, on a chart or by searching. [posterUrl] is on another host. */
@Serializable
data class DiscoverItem(
    val tmdbId: Long = 0,
    val mediaKind: String = "movie",
    val title: String,
    val originalTitle: String? = null,
    val releaseYear: Int? = null,
    val overview: String? = null,
    val posterPath: String? = null,
    val posterUrl: String? = null,
    val backdropUrl: String? = null,
    val ratingTmdb: Float? = null,
    val ratingBangumi: Float? = null,
    val genreIds: List<Int> = emptyList(),
    val bangumiId: Long? = null,
    val inLibrary: Boolean = false,
    val mediaItemId: String? = null,
    val subscribed: Boolean = false,
    val requested: Boolean = false,
) {
    val key: String get() = "$mediaKind:$tmdbId:${bangumiId ?: 0}:$title"
    val rating: Float? get() = (ratingTmdb ?: ratingBangumi)?.takeIf { it > 0 }
}

@Serializable
data class DiscoverPage(val items: List<DiscoverItem> = emptyList(), val message: String? = null, val nextCursor: String? = null)

@Serializable
data class BrowseCategory(val id: String, val name: String)

@Serializable
data class BrowseSource(val instanceId: String, val name: String, val categories: List<BrowseCategory> = emptyList())

@Serializable
internal data class BrowseSources(val sources: List<BrowseSource> = emptyList())

@Serializable
data class Subscription(
    val id: String,
    val mediaExternalId: String = "",
    val mediaKind: String,
    val title: String,
    val originalTitle: String? = null,
    val releaseYear: Int? = null,
    val posterPath: String? = null,
    val overview: String? = null,
    val state: String = "",
    val targetSeason: Int? = null,
    val missingEpisodes: List<Int> = emptyList(),
    val lastSearchNote: String? = null,
) {
    val done: Boolean get() = state == "fulfilled" || state == "completed"

    fun toItem() = DiscoverItem(
        tmdbId = mediaExternalId.toLongOrNull() ?: 0,
        mediaKind = mediaKind,
        title = title,
        originalTitle = originalTitle,
        releaseYear = releaseYear,
        posterPath = posterPath,
        overview = overview,
        subscribed = true,
    )
}

@Serializable
data class SubscriptionPage(val items: List<Subscription> = emptyList(), val total: Long = 0)

@Serializable
data class SubscriptionCreated(val created: Boolean = false, val subscription: Subscription)

@Serializable
data class AcquireReport(val submitted: Int = 0, val failed: Int = 0, val skipped: String? = null, val note: String? = null)

/** A download the server handed to a downloader; [progress] is in percent. */
@Serializable
data class Acquisition(
    val id: String,
    val subscriptionTitle: String? = null,
    val releaseName: String,
    val status: String,
    val progress: Double = 0.0,
    val error: String? = null,
)

@Serializable
data class CalendarEntry(
    val date: String,
    val title: String,
    val posterPath: String? = null,
    val seasonNumber: Int,
    val episodeNumber: Int,
    val episodeName: String? = null,
    val status: String,
)

@Serializable
data class SubscriptionCalendar(val today: String = "", val entries: List<CalendarEntry> = emptyList())

@Serializable
data class MediaRequest(
    val id: String,
    val requesterUsername: String = "",
    val mediaKind: String,
    val title: String,
    val releaseYear: Int? = null,
    val posterPath: String? = null,
    val status: String,
)

@Serializable
data class MediaRequestPage(val items: List<MediaRequest> = emptyList(), val total: Long = 0, val pending: Int = 0)

/** What automatic downloads may spend on paid releases; 0 takes only free ones. */
@Serializable
data class PointsLimits(val perRelease: Int = 0, val perDay: Int = 0, val spent: Int = 0)

@Serializable
data class ReleaseSource(
    val instanceId: String,
    val name: String,
    val releases: List<JsonObject> = emptyList(),
    val error: String? = null,
) {
    val found: List<Release> get() = releases.map(::Release)
}

/**
 * One release a source offers. [raw] goes back to the server exactly as it came, with fields this
 * client does not know about.
 */
data class Release(val raw: JsonObject) {
    private val extra = raw["extra"] as? JsonObject
    private fun text(name: String) = (raw[name] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
    private fun extra(name: String) = extra?.get(name) as? JsonPrimitive

    val id: String get() = text("id").orEmpty()
    val title: String get() = text("title").orEmpty()
    val sizeBytes: Long? get() = (raw["size_bytes"] as? JsonPrimitive)?.longOrNull
    val resolution: String? get() = text("resolution")
    val subtitle: String? get() = text("subtitle")
    val seeders: Int? get() = (raw["seeders"] as? JsonPrimitive)?.intOrNull
    val matched: Boolean get() = (raw["matched"] as? JsonPrimitive)?.booleanOrNull ?: true
    val fileCount: Int? get() = extra("file_count")?.intOrNull

    val delivery: Delivery
        get() = when {
            extra("delivery")?.contentOrNull == "p115_rapid" -> Delivery.Rapid
            text("share_code") != null || extra("pan")?.contentOrNull == "115" || isShareLink(text("link").orEmpty()) -> Delivery.Share
            else -> Delivery.Download
        }

    /** Several files behind one release, to pick from before taking it. */
    val expandable: Boolean
        get() = delivery == Delivery.Rapid && (extra("expandable")?.booleanOrNull == true || (fileCount ?: 0) > 1)

    /** Points taking it costs: 0 for free, `null` when it costs points but the source does not say how many. */
    val cost: Int?
        get() {
            val points = extra?.get("unlock_points")
            return if (points == null || extra("unlocked")?.booleanOrNull == true) 0 else (points as? JsonPrimitive)?.intOrNull
        }

    enum class Delivery { Rapid, Share, Download }
}

/** Whether [text] is a link to a share on the drive. */
fun isShareLink(text: String): Boolean = Regex("""(?:115|115cdn|anxia)\.com/s/""", RegexOption.IGNORE_CASE).containsMatchIn(text)

@Serializable
data class RapidFile(
    val fileName: String,
    val sha1: String,
    val sizeBytes: Long = 0,
    val episodeNumber: Int? = null,
    val points: Int? = null,
)

@Serializable
data class RapidPreview(val kind: String, val url: String? = null, val folderName: String? = null, val files: List<RapidFile> = emptyList())

/** What became of a release: `share` still has to be imported from [link], `download` and `rapid` are under way. */
@Serializable
data class TakeOutcome(
    val kind: String,
    val accountId: String? = null,
    val link: String? = null,
    val receiveCode: String? = null,
    val downloader: String? = null,
    val fileCount: Int = 0,
)

@Serializable
data class ShareEntry(val id: String, val name: String, val isDir: Boolean = false, val sizeBytes: Long = 0)

@Serializable
data class ShareListing(
    val receiveCode: String? = null,
    val title: String? = null,
    val cid: String = "0",
    val page: Int = 1,
    val total: Long = 0,
    val entries: List<ShareEntry> = emptyList(),
)

@Serializable
data class DriveAccount(val id: String, val driverType: String = "", val displayName: String = "", val enabled: Boolean = true)

/** The folder new files wait in to be sorted into the library. */
@Serializable
data class CloudWorkspace(val accountId: String? = null, val pendingCid: String? = null, val pendingPath: String? = null)

/** A poster on TMDB's image host, for records that keep only its path. */
fun tmdbImageUrl(path: String?): String? = path?.takeIf { it.startsWith("/") }?.let { "https://image.tmdb.org/t/p/w342$it" }

@Serializable
private data class PluginInstance(val pluginId: String = "", val enabled: Boolean = false)

@Serializable
private data class PluginList(val instances: List<PluginInstance> = emptyList())

/** Whether shares can be added without copying them to the drive first. */
suspend fun MeridianClient.canIngestShares(): Boolean =
    unwrap<PluginList>(http.get("api/v1/plugins")).instances.any { it.pluginId == "org.meridian.share-direct" && it.enabled }

private suspend inline fun <reified T> MeridianClient.send(path: String, body: JsonElement? = null): T = unwrap(
    http.post("api/v1/$path") {
        if (body != null) {
            contentType(ContentType.Application.Json)
            setBody(body)
        }
    },
)

/** A chart, or a search when [query] is set; [filters] narrow the `discover` chart. */
suspend fun MeridianClient.discover(
    chart: String,
    query: String? = null,
    page: Int = 1,
    cursor: String? = null,
    filters: Map<String, String> = emptyMap(),
): DiscoverPage = unwrap(
    http.get("api/v1/discover/charts") {
        if (query.isNullOrBlank()) {
            parameter("chart", chart)
            filters.forEach { (name, value) -> parameter(name, value) }
        } else {
            parameter("q", query.trim())
        }
        parameter("page", page)
        cursor?.let { parameter("cursor", it) }
    },
)

suspend fun MeridianClient.browseSources(): List<BrowseSource> =
    unwrap<BrowseSources>(http.get("api/v1/discover/browse-sources")).sources

suspend fun MeridianClient.searchReleases(item: DiscoverItem): List<ReleaseSource> = send(
    "discover/resources/search",
    buildJsonObject {
        put("kind", item.mediaKind)
        put("tmdb_id", item.tmdbId.takeIf { it > 0 }?.let(::JsonPrimitive) ?: JsonNull)
        put("title", item.title)
        put("original_title", item.originalTitle)
        put("year", item.releaseYear)
    },
)

suspend fun MeridianClient.previewRapid(instanceId: String, release: Release, item: DiscoverItem): RapidPreview =
    send("discover/resources/rapid-preview", takeBody(instanceId, release, item, null))

/** Takes [release]; [files] picks files out of one with several, by SHA-1. */
suspend fun MeridianClient.takeRelease(
    instanceId: String,
    release: Release,
    item: DiscoverItem,
    files: List<String>? = null,
): TakeOutcome = send("discover/resources/take", takeBody(instanceId, release, item, files))

private fun takeBody(instanceId: String, release: Release, item: DiscoverItem, files: List<String>?) = buildJsonObject {
    put("instance_id", instanceId)
    put("candidate", JsonObject(release.raw - "matched"))
    if (item.tmdbId > 0) {
        put("media", buildJsonObject {
            put("kind", item.mediaKind)
            put("tmdb_id", item.tmdbId)
        })
    }
    if (files != null) putJsonArray("selected_files") { files.forEach { add(it) } }
}

suspend fun MeridianClient.subscriptions(page: Int = 1, pageSize: Int = 60): SubscriptionPage = unwrap(
    http.get("api/v1/subscriptions") {
        parameter("page", page)
        parameter("page_size", pageSize)
    },
)

suspend fun MeridianClient.subscribe(item: DiscoverItem): SubscriptionCreated = send(
    "subscriptions",
    buildJsonObject {
        put("tmdb_id", item.tmdbId)
        put("media_kind", item.mediaKind)
        put("title", item.title)
        put("original_title", item.originalTitle)
        put("release_year", item.releaseYear)
        put("poster_path", item.posterPath)
        put("overview", item.overview)
    },
)

/** Recounts what a subscription still misses. */
suspend fun MeridianClient.refreshSubscription(id: String): Subscription = send("subscriptions/$id/refresh")

/** Looks for the missing episodes now. */
suspend fun MeridianClient.acquire(subscriptionId: String): AcquireReport = send("subscriptions/$subscriptionId/acquire")

suspend fun MeridianClient.unsubscribe(id: String) {
    unwrap<JsonElement>(http.delete("api/v1/subscriptions/$id"))
}

/** Episodes airing between two ISO dates, at most 62 days apart. */
suspend fun MeridianClient.calendar(from: String, to: String): SubscriptionCalendar = unwrap(
    http.get("api/v1/subscriptions/calendar") {
        parameter("from", from)
        parameter("to", to)
    },
)

suspend fun MeridianClient.acquisitions(): List<Acquisition> =
    unwrap(http.get("api/v1/acquisitions") { parameter("limit", 50) })

suspend fun MeridianClient.pointsLimits(): PointsLimits = unwrap(http.get("api/v1/acquisitions/points"))

suspend fun MeridianClient.setPointsLimits(perRelease: Int, perDay: Int): PointsLimits = unwrap(
    http.put("api/v1/acquisitions/points") {
        contentType(ContentType.Application.Json)
        setBody(buildJsonObject {
            put("per_release", perRelease)
            put("per_day", perDay)
        })
    },
)

suspend fun MeridianClient.mediaRequests(page: Int = 1): MediaRequestPage = unwrap(
    http.get("api/v1/requests") {
        parameter("page", page)
        parameter("page_size", 60)
    },
)

suspend fun MeridianClient.requestMedia(item: DiscoverItem): MediaRequest = send(
    "requests",
    buildJsonObject {
        put("tmdb_id", item.tmdbId)
        put("media_kind", item.mediaKind)
        put("title", item.title)
        put("release_year", item.releaseYear)
        put("poster_path", item.posterPath)
    },
)

suspend fun MeridianClient.reviewRequest(id: String, approve: Boolean): MediaRequest =
    send("requests/$id/review", buildJsonObject { put("decision", if (approve) "approve" else "reject") })

suspend fun MeridianClient.driveAccounts(): List<DriveAccount> = unwrap(http.get("api/v1/accounts"))

suspend fun MeridianClient.cloudWorkspace(accountId: String): CloudWorkspace =
    unwrap(http.get("api/v1/settings/cloud-workspace") { parameter("account_id", accountId) })

suspend fun MeridianClient.listShare(accountId: String, link: String, code: String?, cid: String, page: Int = 1): ShareListing =
    send("shares/list", shareBody(accountId, link, code) {
        put("cid", cid)
        put("page", page)
        put("page_size", 200)
    })

/** Copies [files] of a share into the folder [targetCid]; [organize] then sorts them into the library. */
suspend fun MeridianClient.receiveShare(
    accountId: String,
    link: String,
    code: String?,
    files: List<String>,
    targetCid: String,
    organize: Boolean,
) {
    send<JsonElement>("shares/receive", shareBody(accountId, link, code) {
        putJsonArray("file_ids") { files.forEach { add(it) } }
        put("target_cid", targetCid)
        put("organize_after", organize)
    })
}

/** Adds a share to the library without copying it; no [files] takes the whole folder [cid]. */
suspend fun MeridianClient.ingestShare(
    accountId: String,
    link: String,
    code: String?,
    cid: String,
    folder: String?,
    files: List<String>,
) {
    send<JsonElement>("shares/ingest", shareBody(accountId, link, code) {
        put("cid", cid)
        folder?.let { put("dir_name", it) }
        putJsonArray("file_ids") { files.forEach { add(it) } }
    })
}

private fun shareBody(accountId: String, link: String, code: String?, more: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit) =
    buildJsonObject {
        put("account_id", accountId)
        put("link", link)
        code?.takeIf { it.isNotBlank() }?.let { put("receive_code", it) }
        more()
    }
