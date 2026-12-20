package app.meridian.client.api

import com.google.common.truth.Truth.assertThat
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertThrows
import org.junit.Test

class MeridianClientTest {

    private val base = "http://nas.test:8080"

    private fun engine(handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData) =
        MockEngine { request -> handler(request) }

    private fun MockRequestHandleScope.json(
        body: String,
        status: HttpStatusCode = HttpStatusCode.OK,
        vararg extra: Pair<String, String>,
    ) = respond(
        body,
        status,
        headersOf(
            *(listOf(HttpHeaders.ContentType to listOf("application/json")) +
                extra.map { (k, v) -> k to listOf(v) }).toTypedArray(),
        ),
    )

    @Test
    fun `login takes the session cookie and later calls send it as a bearer token`() = runTest {
        val login = MeridianClient(
            base,
            engine { request ->
                assertThat(request.url.encodedPath).isEqualTo("/api/v1/auth/login")
                json(
                    """{"data":{"user":{"id":"u1","username":"alice","role":"admin","role_label":"管理员",
                    "allowed_library_ids":[]},"expires_at":"2027-01-18T00:00:00Z"},"request_id":"req_1"}""",
                    HttpStatusCode.OK,
                    HttpHeaders.SetCookie to "meridian_session=tok123; HttpOnly; Path=/; Max-Age=2592000; SameSite=Lax",
                )
            },
        ).login("alice", "pw", "Pixel")
        assertThat(login.token).isEqualTo("tok123")
        assertThat(login.user.roleLabel).isEqualTo("管理员")

        var auth: String? = null
        MeridianClient(
            base,
            engine { request ->
                auth = request.headers[HttpHeaders.Authorization]
                json("""{"data":{"id":"u1","username":"alice"},"request_id":"req_2"}""")
            },
            token = login.token,
        ).me()
        assertThat(auth).isEqualTo("Bearer tok123")
    }

    @Test
    fun `a login without the cookie is reported instead of storing an empty session`() = runTest {
        val client = MeridianClient(
            base,
            engine { json("""{"data":{"user":{"id":"u1","username":"alice"}},"request_id":"r"}""") },
        )
        val error = assertThrows(MeridianException::class.java) {
            kotlinx.coroutines.runBlocking { client.login("alice", "pw", null) }
        }
        assertThat(error.code).isEqualTo("NO_SESSION_TOKEN")
    }

    @Test
    fun `home tolerates unknown fields and nulls`() = runTest {
        val home = MeridianClient(
            base,
            engine {
                json(
                    """{"data":{
                      "hero_items":[],
                      "continue_watching":[{"media_item_id":"m1","library_id":"l1","media_kind":"tv",
                        "title":"示例剧","media_file_id":"f1","season_number":1,"episode_number":3,
                        "episode_title":null,"still_path":"abc","position_ms":600000,"duration_ms":2400000,
                        "is_played":false,"last_client":"web","updated_at":"2026-12-19T00:00:00Z"}],
                      "next_up":[],
                      "recently_added":[{"id":"m2","library_id":"l1","media_kind":"movie","title":"示例电影",
                        "release_year":2026,"poster_path":"def","metadata_json":{"x":1},"genre_ids":[18],
                        "library_name":"电影","resume_position_ms":0,"is_favorite":true}],
                      "favorites":[],
                      "libraries":[{"library_id":"l1","name":"电影","media_kind":"movie","total_items":1,"items":[]}],
                      "stats":{"total_items":1,"movies":1,"series":0,"anime":0}
                    },"request_id":"r"}""",
                )
            },
            token = "t",
        ).home()
        assertThat(home.continueWatching.single().progress).isWithin(0.001f).of(0.25f)
        assertThat(home.recentlyAdded.single().isFavorite).isTrue()
        assertThat(home.libraries.single().name).isEqualTo("电影")
    }

    @Test
    fun `errors carry the server explanation`() = runTest {
        val client = MeridianClient(
            base,
            engine {
                respond(
                    """{"type":"about:blank","title":"未登录","status":401,"code":"UNAUTHORIZED",
                    "detail":"会话已过期，请重新登录","request_id":"r"}""",
                    HttpStatusCode.Unauthorized,
                    headersOf(HttpHeaders.ContentType, "application/problem+json"),
                )
            },
        )
        val error = assertThrows(MeridianException::class.java) {
            kotlinx.coroutines.runBlocking { client.home() }
        }
        assertThat(error.status).isEqualTo(401)
        assertThat(error.code).isEqualTo("UNAUTHORIZED")
        assertThat(error.message).isEqualTo("会话已过期，请重新登录")
    }

    @Test
    fun `logout revokes the token on the server and shrugs off failures`() = runTest {
        var call: String? = null
        MeridianClient(
            base,
            engine { request ->
                call = "${request.method.value} ${request.url.encodedPath} ${request.headers[HttpHeaders.Authorization]}"
                json("""{"data":{"logged_out":true},"request_id":"req_3"}""")
            },
            token = "tok123",
        ).logout()
        assertThat(call).isEqualTo("POST /api/v1/auth/logout Bearer tok123")

        MeridianClient(base, engine { error("offline") }, token = "tok123").logout()
    }

    @Test
    fun `items sends only the filters given`() = runTest {
        var query: String? = null
        val page = MeridianClient(
            base,
            engine { request ->
                query = request.url.encodedQuery
                json(
                    """{"data":{"items":[{"id":"m1","library_id":"l1","media_kind":"movie","title":"Film",
                    "release_year":2024,"poster_path":"abc","library_name":"电影","file_count":1}],"total":61},"request_id":"r"}""",
                )
            },
        ).items(libraryId = "l1", query = "  film ", sort = ItemSort.Rating, offset = 60)
        assertThat(query).isEqualTo("library_id=l1&q=film&sort=rating&offset=60&limit=60")
        assertThat(page.total).isEqualTo(61)
        assertThat(page.items.single().title).isEqualTo("Film")
    }

    @Test
    fun `collections read their year span`() = runTest {
        val client = MeridianClient(
            base,
            engine { request ->
                if (request.url.encodedPath.endsWith("/collections/10")) {
                    json(
                        """{"data":{"collection":{"tmdb_id":10,"name":"系列","item_count":2,"first_year":1979},
                        "items":[]},"request_id":"r"}""",
                    )
                } else {
                    json(
                        """{"data":{"items":[{"tmdb_id":10,"name":"系列","item_count":2,"first_year":1979,
                        "last_year":1986,"rating":7.9}],"total":1},"request_id":"r"}""",
                    )
                }
            },
        )
        assertThat(client.collections().items.single().years).isEqualTo("1979–1986")
        assertThat(client.collection(10).collection.years).isEqualTo("1979")
    }

    @Test
    fun `genre ids read as names and unknown ones are left out`() {
        val card = ItemCard("m", "l", "movie", "Film", genreIds = listOf(27, 878, 1, 10765))
        assertThat(card.genres).containsExactly("恐怖", "科幻", "科幻奇幻").inOrder()
    }

    @Test
    fun `server addresses are normalized`() {
        assertThat(normalizeServerUrl(" 192.168.1.2:8080/ ")).isEqualTo("http://192.168.1.2:8080")
        assertThat(normalizeServerUrl("https://nas.example.com/")).isEqualTo("https://nas.example.com")
        assertThat(normalizeServerUrl("")).isNull()
        assertThat(normalizeServerUrl("ftp://nas")).isNull()
        assertThat(normalizeServerUrl("nas host")).isNull()
    }

    @Test
    fun `image addresses point at the image cache`() {
        val client = MeridianClient(base, MockEngine { respond("") })
        assertThat(client.imageUrl("abc", 300)).isEqualTo("$base/api/v1/images/abc?w=300")
        assertThat(client.imageUrl(null)).isNull()
    }

    @Test
    fun `up next skips the episode already under continue watching`() {
        fun next(ep: String) = NextUp("s", "Show", episodeId = ep, seasonNumber = 1, episodeNumber = 1, mediaFileId = "f$ep")
        val home = CinemaHome(
            continueWatching = listOf(
                ContinueWatching("s", "tv", "Show", mediaFileId = "f1", episodeId = "e1"),
                ContinueWatching("m", "movie", "Film", mediaFileId = "f9"),
            ),
            nextUp = listOf(next("e1"), next("e2")),
        )
        assertThat(home.upNext.map { it.episodeId }).containsExactly("e2")
    }
}
