package app.meridian.client.api

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.URLBuilder
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.http.setCookie
import io.ktor.http.takeFrom
import io.ktor.serialization.kotlinx.json.json

/** A failed call; [message] is the server's explanation, ready to show. */
class MeridianException(
    val status: Int,
    val code: String,
    override val message: String,
) : Exception(message)

/** Result of signing in: the user and the session token for later requests. */
data class SignedIn(val user: SessionUser, val token: String)

/**
 * Client for Meridian's own REST API (`/api/v1`). One instance per server and session: [token]
 * is sent as `Authorization: Bearer`.
 */
class MeridianClient(
    val baseUrl: String,
    engine: HttpClientEngine,
    internal val token: String? = null,
) : AutoCloseable {

    val http: HttpClient = HttpClient(engine) {
        expectSuccess = false
        install(ContentNegotiation) { json(MeridianJson) }
        defaultRequest {
            url("$baseUrl/")
            token?.let { header(HttpHeaders.Authorization, "Bearer $it") }
        }
    }

    /** Signs in; the server hands the session token out as the `meridian_session` cookie. */
    suspend fun login(username: String, password: String, deviceName: String?): SignedIn {
        val response = http.post("api/v1/auth/login") {
            contentType(ContentType.Application.Json)
            setBody(LoginRequest(username, password, deviceName = deviceName))
        }
        val user = unwrap<LoginResponse>(response).user
        val sessionToken = response.setCookie()
            .firstOrNull { it.name == SESSION_COOKIE && it.value.isNotEmpty() }
            ?.value
            ?: throw MeridianException(response.status.value, "NO_SESSION_TOKEN", "服务器没有返回登录凭据")
        return SignedIn(user, sessionToken)
    }

    suspend fun me(): SessionUser = unwrap(http.get("api/v1/auth/me"))

    /** Revokes this token on the server; errors are ignored, the token is dropped locally anyway. */
    suspend fun logout() {
        try {
            http.post("api/v1/auth/logout")
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            // An unreachable server lets the token run out on its own.
        }
    }

    suspend fun home(): CinemaHome = unwrap(http.get("api/v1/cinema/home"))

    /** Works matching every filter given; [query] matches loosely and ranks by match. */
    suspend fun items(
        libraryId: String? = null,
        mediaKind: String? = null,
        query: String? = null,
        sort: ItemSort = ItemSort.Updated,
        favorites: Boolean = false,
        offset: Int = 0,
        limit: Int = PAGE_SIZE,
    ): ItemPage = unwrap(
        http.get("api/v1/cinema/items") {
            libraryId?.let { parameter("library_id", it) }
            mediaKind?.let { parameter("media_kind", it) }
            query?.trim()?.takeIf { it.isNotEmpty() }?.let { parameter("q", it) }
            if (favorites) parameter("favorites", true)
            parameter("sort", sort.wire)
            parameter("offset", offset)
            parameter("limit", limit)
        },
    )

    suspend fun collections(query: String? = null, offset: Int = 0, limit: Int = PAGE_SIZE): CollectionPage = unwrap(
        http.get("api/v1/cinema/collections") {
            query?.trim()?.takeIf { it.isNotEmpty() }?.let { parameter("q", it) }
            parameter("offset", offset)
            parameter("limit", limit)
        },
    )

    suspend fun collection(tmdbId: Long): CollectionDetail = unwrap(http.get("api/v1/cinema/collections/$tmdbId"))

    suspend fun item(id: String): ItemDetail = unwrap(http.get("api/v1/cinema/items/$id"))

    /** Rotten Tomatoes critic score in percent; the server may have to fetch it first, which takes seconds. */
    suspend fun tomatoes(itemId: String): Int? =
        unwrap<ItemRatings>(http.get("api/v1/cinema/items/$itemId/ratings")).tomatoes

    /** A fresh signed play address plus resume point and stream info. */
    /** Returns whether the item is now a favourite. */
    suspend fun setFavorite(itemId: String, favorite: Boolean): Boolean =
        unwrap<FavoriteState>(
            http.put("api/v1/cinema/items/$itemId/favorite") {
                contentType(ContentType.Application.Json)
                setBody(FavoriteBody(favorite))
            },
        ).isFavorite

    /** Marks one file ([mediaFileId]) or, when it is `null`, every file of the item. */
    suspend fun setPlayed(itemId: String, mediaFileId: String?, played: Boolean) {
        unwrap<kotlinx.serialization.json.JsonElement>(
            http.post("api/v1/playback/$itemId/played") {
                contentType(ContentType.Application.Json)
                setBody(PlayedBody(mediaFileId, played))
            },
        )
    }

    suspend fun skipRules(itemId: String): List<SkipRule> = unwrap(http.get("api/v1/cinema/items/$itemId/skip-rules"))

    /** Saves one rule (super admin only) and returns the item's rules. */
    suspend fun saveSkipRule(itemId: String, rule: SkipRule): List<SkipRule> = unwrap(
        http.put("api/v1/cinema/items/$itemId/skip-rules") {
            contentType(ContentType.Application.Json)
            setBody(rule)
        },
    )

    suspend fun playbackSession(mediaFileId: String): PlaybackSession =
        unwrap(http.post("api/v1/playback/$mediaFileId/session"))

    /**
     * Starts a server-side conversion at [startMs] limited to [height] and [videoKbps]. Throws with
     * code `TRANSCODE_CONFIRM` when the viewer is away from home and has not [confirmed].
     * [subtitleStreamIndex] is a picture subtitle to draw into the video.
     */
    suspend fun transcode(
        mediaFileId: String,
        startMs: Long,
        height: Int,
        videoKbps: Int,
        confirmed: Boolean,
        audioStreamIndex: Int? = null,
        subtitleStreamIndex: Int? = null,
    ): TranscodeSession = unwrap(
        http.post("api/v1/playback/$mediaFileId/transcode") {
            contentType(ContentType.Application.Json)
            setBody(
                TranscodeRequest(
                    startMs.coerceAtLeast(0),
                    height,
                    videoKbps,
                    audioStreamIndex = audioStreamIndex,
                    subtitleStreamIndex = subtitleStreamIndex,
                    confirmed = confirmed,
                ),
            )
        },
    )

    /** Frees the server's conversion at once; errors are ignored. */
    suspend fun closeTranscode(sessionId: String) {
        try {
            http.delete("api/v1/playback/transcode/$sessionId")
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            // The session ends on its own once nobody reads it.
        }
    }

    /** Saves the position; [stopped] tells the server the stream no longer counts against the drive. */
    suspend fun reportProgress(
        mediaFileId: String,
        positionMs: Long,
        durationMs: Long,
        stopped: Boolean = false,
        played: Boolean? = null,
    ) {
        unwrap<kotlinx.serialization.json.JsonElement>(
            http.put("api/v1/playback/progress") {
                contentType(ContentType.Application.Json)
                setBody(
                    ProgressReport(
                        mediaFileId,
                        positionMs.coerceAtLeast(0),
                        durationMs.coerceAtLeast(0),
                        stopped,
                        CLIENT_NAME,
                        played,
                    ),
                )
            },
        )
    }

    /** Comments of the window of the track holding [positionMs]. */
    suspend fun danmaku(mediaFileId: String, positionMs: Long): DanmakuWindow =
        unwrap(
            http.get("api/v1/playback/$mediaFileId/danmaku") {
                parameter("start_ms", positionMs.coerceAtLeast(0))
            },
        )

    /** Turns a server-relative path (`/play/...`) into a full address. */
    fun absolute(path: String): String =
        if ("://" in path) path else "$baseUrl/${path.trimStart('/')}"

    /** Address of a cached image; [width] asks the server for a resized copy. */
    fun imageUrl(sha256: String?, width: Int? = null): String? {
        if (sha256.isNullOrBlank()) return null
        return if (width != null) "$baseUrl/api/v1/images/$sha256?w=$width" else "$baseUrl/api/v1/images/$sha256"
    }

    /** A library's cover, still or animated, 16:9 with the name drawn in; 404 when it has none. */
    fun libraryCoverUrl(libraryId: String): String = "$baseUrl/api/v1/libraries/$libraryId/cover"

    override fun close() = http.close()

    internal suspend inline fun <reified T> unwrap(response: HttpResponse): T {
        if (response.status.isSuccess()) return response.body<Envelope<T>>().data
        val problem = runCatching { response.body<Problem>() }.getOrNull()
        val message = problem?.detail?.takeIf { it.isNotBlank() }
            ?: problem?.title?.takeIf { it.isNotBlank() }
            ?: "请求失败（HTTP ${response.status.value}）"
        throw MeridianException(response.status.value, problem?.code.orEmpty(), message)
    }

    companion object {
        const val SESSION_COOKIE = "meridian_session"
        const val CLIENT_NAME = "android"
        const val PAGE_SIZE = 60
    }
}

/**
 * Turns what a user typed (`192.168.1.2:8080`, `https://nas.example.com/`) into a base URL without
 * a trailing slash, or `null` when it is not an address.
 */
fun normalizeServerUrl(input: String): String? {
    val trimmed = input.trim().trimEnd('/')
    if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() }) return null
    val withScheme = if ("://" in trimmed) trimmed else "http://$trimmed"
    val url = runCatching { URLBuilder().takeFrom(withScheme).build() }.getOrNull() ?: return null
    if (url.protocol.name !in setOf("http", "https") || url.host.isBlank()) return null
    return withScheme
}
