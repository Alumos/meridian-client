package app.meridian.client.api

import com.google.common.truth.Truth.assertThat
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertThrows
import org.junit.Test

class DiscoverTest {
    private val base = "http://192.168.1.2:8080"
    private val film = DiscoverItem(tmdbId = 7, title = "示例", originalTitle = "Example", releaseYear = 2026)

    private fun MockRequestHandleScope.json(body: String, status: HttpStatusCode = HttpStatusCode.OK) =
        respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))

    private fun release(json: String) = Release(Json.parseToJsonElement(json).jsonObject)

    @Test
    fun `releases tell how they arrive and what they cost`() {
        val rapid = release("""{"id":"1","title":"A","extra":{"delivery":"p115_rapid","file_count":12,"unlock_points":null}}""")
        assertThat(rapid.delivery).isEqualTo(Release.Delivery.Rapid)
        assertThat(rapid.expandable).isTrue()
        assertThat(rapid.cost).isNull()
        val share = release("""{"id":"2","title":"B","link":"https://115cdn.com/s/abc","extra":{"unlock_points":5,"unlocked":true}}""")
        assertThat(share.delivery).isEqualTo(Release.Delivery.Share)
        assertThat(share.cost).isEqualTo(0)
        val magnet = release("""{"id":"3","title":"C","link":"magnet:?x","seeders":9,"extra":{"unlock_points":5}}""")
        assertThat(magnet.delivery).isEqualTo(Release.Delivery.Download)
        assertThat(magnet.cost).isEqualTo(5)
        assertThat(release("""{"id":"4","title":"D"}""").cost).isEqualTo(0)
    }

    @Test
    fun `a pasted share finds the drives that open it`() = runTest {
        val client = MeridianClient(base, MockEngine { request ->
            json(
                if (request.url.encodedPath.endsWith("/accounts")) {
                    """{"data":[{"id":"a","driver_type":"p115","display_name":""},{"id":"b","driver_type":"plugin:q1","display_name":"我的夸克"},
                    {"id":"c","driver_type":"plugin:q2","display_name":"C"},{"id":"d","driver_type":"local"}],"request_id":"r"}"""
                } else {
                    """{"data":{"instances":[{"id":"s","plugin_id":"org.meridian.share-direct","enabled":true},
                    {"id":"q1","plugin_id":"p","enabled":true,"manifest":{"drive":{"share_hosts":["pan.quark.cn"]}}},
                    {"id":"q2","plugin_id":"p","enabled":false,"manifest":{"drive":{"share_hosts":["pan.quark.cn"]}}}]},"request_id":"r"}"""
                },
            )
        })
        val drives = client.shareDrives()
        assertThat(drives.map { it.name }).containsExactly("115 网盘", "我的夸克", "C").inOrder()
        assertThat(drives.map { it.enabled }).containsExactly(true, true, false).inOrder()
        assertThat(drives.map { it.direct }).containsExactly(true, false, false).inOrder()
        val (p115, quark) = drives
        // The way the Quark app copies it, text and code around the link included.
        val copied = "我用夸克网盘给你分享了「示例」，链接：https://pan.quark.cn/s/abc123 提取码：ab12"
        assertThat(quark.shareIn(copied)).isEqualTo(copied)
        assertThat(p115.shareIn(copied)).isNull()
        assertThat(quark.shareIn("pan.quark.cn/s/abc123")).isEqualTo("https://pan.quark.cn/s/abc123")
        assertThat(p115.shareIn("https://115CDN.com/s/x?password=1234")).isNotNull()
        assertThat(p115.shareIn("https://www.115.com/s/x")).isEqualTo("https://www.115.com/s/x")
        assertThat(p115.shareIn("https://x115.com/s/x")).isNull()
        assertThat(p115.shareIn("115 号房间")).isNull()
    }

    @Test
    fun `without the plugin list 115 still opens shares`() = runTest {
        val client = MeridianClient(base, MockEngine { request ->
            if (request.url.encodedPath.endsWith("/accounts")) {
                json("""{"data":[{"id":"a","driver_type":"p115","display_name":"115"}],"request_id":"r"}""")
            } else {
                json("""{"title":"x","status":403}""", HttpStatusCode.Forbidden)
            }
        })
        assertThat(client.shareDrives().single().direct).isFalse()
    }

    @Test
    fun `a release goes back whole, without the match mark`() = runTest {
        var sent = ""
        val client = MeridianClient(base, MockEngine { request ->
            sent = String(request.body.toByteArray())
            json("""{"data":{"kind":"rapid","job_id":"j","file_count":1},"request_id":"r"}""")
        })
        val outcome = client.takeRelease("i1", release("""{"id":"1","title":"A","matched":true,"extra":{"token":"t","odd":[1]}}"""), film, listOf("s1"))
        assertThat(sent).isEqualTo(
            """{"instance_id":"i1","candidate":{"id":"1","title":"A","extra":{"token":"t","odd":[1]}},"media":{"kind":"movie","tmdb_id":7},"selected_files":["s1"]}""",
        )
        assertThat(outcome.fileCount).isEqualTo(1)
    }

    @Test
    fun `a search leaves the chart out and filters narrow only the chart`() = runTest {
        val queries = ArrayList<String>()
        val client = MeridianClient(base, MockEngine { request ->
            queries += request.url.encodedQuery
            json("""{"data":{"tmdb_configured":true,"chart":"x","page":1,"items":[{"tmdb_id":7,"media_kind":"tv","title":"T","genre_ids":null}]},"request_id":"r"}""")
        })
        client.discover("trending_all", query = " abc ", filters = mapOf("kind" to "tv"))
        val page = client.discover("discover", page = 2, filters = mapOf("kind" to "tv"))
        assertThat(queries).containsExactly("q=abc&page=1", "chart=discover&kind=tv&page=2").inOrder()
        assertThat(page.items.single().mediaKind).isEqualTo("tv")
    }

    @Test
    fun `titles in progress and similar works come from the compatible side with the same token`() = runTest {
        val client = MeridianClient(base, MockEngine { request ->
            assertThat(request.headers["X-Emby-Token"]).isEqualTo("t")
            if (request.url.encodedPath.endsWith("/Similar")) {
                json("""{"Items":[{"Id":"b2","Name":"Like","Type":"Series","ImageTags":{"Primary":"p"},"UserData":{"UnplayedItemCount":3}}]}""")
            } else {
                json(
                    """{"Items":[{"Id":"e1","Name":"第一集","Type":"Episode","SeriesId":"s1","SeriesName":"剧","ParentIndexNumber":1,"IndexNumber":2,
                    "RunTimeTicks":600000000,"ImageTags":{"Primary":"still"},"UserData":{"PlaybackPositionTicks":300000000},"MediaSources":[{"Id":"f1"}]},
                    {"Id":"m1","Name":"没有文件","Type":"Movie"}]}""",
                )
            }
        }, token = "t")
        val resume = client.allContinueWatching().single()
        assertThat(resume.title).isEqualTo("剧")
        assertThat(resume.mediaFileId).isEqualTo("f1")
        assertThat(resume.progress).isWithin(0.001f).of(0.5f)
        assertThat(client.similar("a").single().unplayedEpisodeCount).isEqualTo(3)
    }

    @Test
    fun `a person is listed once with everything they did, and leads to their works`() = runTest {
        val client = MeridianClient(base, MockEngine { request ->
            if (request.url.encodedPath.endsWith("/Items/a")) {
                json(
                    """{"Id":"a","People":[{"Id":"p1","Name":"甲","Role":"角色","Type":"Actor","PrimaryImageTag":"sha"},
                    {"Id":"p2","Name":"乙","Type":"Director"},{"Id":"p2","Name":"乙","Type":"Writer"},{"Id":"p1","Name":"甲","Type":"Director"}]}""",
                )
            } else {
                assertThat(request.url.parameters["PersonIds"]).isEqualTo("p2")
                assertThat(request.url.parameters["StartIndex"]).isEqualTo("60")
                json("""{"Items":[{"Id":"m","Name":"片","Type":"Movie","ProductionYear":2020}],"TotalRecordCount":61}""")
            }
        }, token = "t")
        val people = client.people("a")
        assertThat(people.map { it.name to it.character }).containsExactly("甲" to "角色 / 导演", "乙" to "导演 / 编剧").inOrder()
        assertThat(people.first().avatarSha256).isEqualTo("sha")
        val works = client.worksOf(people.last().personId!!, offset = 60)
        assertThat(works.total).isEqualTo(61)
        assertThat(works.items.single().mediaKind).isEqualTo("movie")
    }

    private fun reply(vararg lines: String): String {
        val array = lines.joinToString(",", "[", "]") { "\"$it\"" }
        return """{"choices":[{"message":{"content":${kotlinx.serialization.json.JsonPrimitive("```json\n$array\n```")}}}]}"""
    }

    @Test
    fun `translations keep their count, asking again in halves when lines went missing`() = runTest {
        var calls = 0
        val translator = SubtitleTranslator(MockEngine { request ->
            calls++
            assertThat(request.url.toString()).isEqualTo("https://ai.example.com/v1/chat/completions")
            assertThat(request.headers[HttpHeaders.Authorization]).isEqualTo("Bearer k")
            val body = String(request.body.toByteArray())
            val asked = body.substringAfterLast("lines")
            json(if ("one" in asked && "two" in asked) reply("合并") else if ("one" in asked) reply("一") else reply("二"))
        }, "https://ai.example.com/v1/", "k", "m")
        assertThat(translator.translate(listOf("one", "two"), "简体中文", "")).containsExactly("一", "二").inOrder()
        assertThat(calls).isEqualTo(3)
    }

    @Test
    fun `a refused key is explained`() {
        val translator = SubtitleTranslator(MockEngine { json("""{"error":{"message":"bad key"}}""", HttpStatusCode.Unauthorized) }, base, "k", "m")
        val error = assertThrows(TranslationException::class.java) { runBlocking { translator.translate(listOf("a"), "x", "") } }
        assertThat(error.status).isEqualTo(401)
        assertThat(error.message).contains("bad key")
    }

    @Test
    fun `replies are read through thinking and code fences`() {
        assertThat(parseLines("<think>[1]</think> 好的：\n[\"a\\nb\", \"c\"]")).containsExactly("a\nb", "c").inOrder()
        assertThat(parseLines("没有数组")).isNull()
    }
}
