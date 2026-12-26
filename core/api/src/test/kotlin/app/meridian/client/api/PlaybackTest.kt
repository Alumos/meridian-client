package app.meridian.client.api

import com.google.common.truth.Truth.assertThat
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertThrows
import org.junit.Test

class PlaybackTest {

    private val base = "http://nas.test:8080"
    private val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")

    private fun episode(s: Int, e: Int, pos: Long = 0, played: Boolean = false, file: String? = "f$s$e") =
        Episode("e$s$e", s, e, primaryFileId = file, durationMs = 1000, positionMs = pos, isPlayed = played)

    private fun series(vararg episodes: Episode) =
        ItemDetail(ItemRecord("i", mediaKind = "tv", title = "Show"), episodes = episodes.toList())

    @Test
    fun `detail reads flattened episodes, streams and progress`() {
        val detail = MeridianJson.decodeFromString<ItemDetail>(
            """{"item":{"id":"i1","library_id":"l","media_kind":"tv","title":"侦探已死","extra":1},
            "library_name":"番剧","seasons":[{"id":"s1","media_item_id":"i1","season_number":1,"episode_count":12}],
            "episodes":[{"id":"e1","media_item_id":"i1","season_id":"s1","season_number":1,"episode_number":1,
              "title":"一","still_path":null,"primary_file_id":"f1","duration_ms":1440000,"position_ms":60000,
              "is_played":false,"spec_tags":{}}],
            "files":[{"id":"f1","media_item_id":"i1","size_bytes":5,"spec_tags":{"resolution":"1080p"}}],
            "streams_by_file":{"f1":[{"stream_index":0,"stream_type":"video","codec_name":"hevc","width":1920,"height":1080}]},
            "progress_by_file":{"f1":{"position_ms":60000,"duration_ms":1440000,"is_played":false}},
            "primary_file_id":null,"is_favorite":true}""",
        )
        assertThat(detail.isSeries).isTrue()
        assertThat(detail.episodes.single().progress).isWithin(0.001f).of(60000f / 1440000f)
        assertThat(detail.streamsByFile["f1"]!!.single().height).isEqualTo(1080)
        assertThat(detail.files.single().specTags.resolution).isEqualTo("1080p")
        assertThat(detail.playTarget()).isEqualTo(PlayTarget("f1", detail.episodes.single(), 60000))
    }

    @Test
    fun `series play button resumes the started episode, else the one after the last watched`() {
        val started = series(episode(1, 1, played = true), episode(1, 2, pos = 300), episode(1, 3))
        assertThat(started.playTarget()!!.mediaFileId).isEqualTo("f12")
        assertThat(started.playTarget()!!.resumeMs).isEqualTo(300)

        val next = series(episode(1, 1, played = true), episode(1, 2, played = true), episode(1, 3))
        assertThat(next.playTarget()!!.mediaFileId).isEqualTo("f13")

        val finished = series(episode(1, 1, played = true), episode(0, 1))
        assertThat(finished.playTarget()!!.mediaFileId).isEqualTo("f11")
        assertThat(finished.playTarget()!!.resumeMs).isEqualTo(0)

        val missingFile = series(episode(1, 1, file = null), episode(1, 2))
        assertThat(missingFile.playTarget()!!.mediaFileId).isEqualTo("f12")
        assertThat(missingFile.playableSeasons).containsExactly(1)
    }

    @Test
    fun `an episode picked from the list is what plays, unless it has no file`() {
        val show = series(episode(1, 1, pos = 300), episode(1, 2, pos = 500, played = true), episode(1, 3, file = null), episode(1, 4, pos = 700))
        assertThat(show.playTarget("e14")).isEqualTo(PlayTarget("f14", show.episodes[3], 700))
        assertThat(show.playTarget("e12")).isEqualTo(PlayTarget("f12", show.episodes[1], 0))
        assertThat(show.playTarget("e13")).isEqualTo(show.playTarget())
        assertThat(show.playTarget("gone")).isEqualTo(show.playTarget())
    }

    @Test
    fun `movie play button resumes unless already watched`() {
        val movie = ItemDetail(
            ItemRecord("m", mediaKind = "movie", title = "Film"),
            primaryFileId = "f",
            progressByFile = mapOf("f" to Progress(positionMs = 5000)),
        )
        assertThat(movie.playTarget()).isEqualTo(PlayTarget("f", null, 5000))
        val watched = movie.copy(progressByFile = mapOf("f" to Progress(positionMs = 5000, isPlayed = true)))
        assertThat(watched.playTarget()!!.resumeMs).isEqualTo(0)
    }

    @Test
    fun `quality tiers stop at the source size`() {
        val offer = TranscodeOffer(
            tiers = listOf(2160, 1080, 720, 480).map { Tier(it, listOf(it, it * 2, it * 3)) },
        )
        val wide4k = MediaStream(0, "video", width = 3840, height = 1600)
        assertThat(offer.tiersFor(wide4k).map { it.label }).containsExactly("4K", "1080P", "720P", "480P").inOrder()
        val hd = MediaStream(0, "video", width = 1920, height = 1080)
        assertThat(offer.tiersFor(hd).map { it.height }).containsExactly(1080, 720, 480).inOrder()
        assertThat(offer.tiersFor(null)).hasSize(4)
        assertThat(Tier(1080, listOf(4000, 8000, 12000)).defaultKbps).isEqualTo(8000)
    }

    @Test
    fun `transcode sends the chosen limits and reports the confirm code`() = runTest {
        var body: JsonObject? = null
        val ok = MeridianClient(
            base,
            MockEngine { request ->
                assertThat(request.method).isEqualTo(HttpMethod.Post)
                assertThat(request.url.encodedPath).isEqualTo("/api/v1/playback/f1/transcode")
                body = Json.parseToJsonElement(String(request.body.toByteArray())).jsonObject
                respond(
                    """{"data":{"session_id":"t1","playlist_url":"/api/v1/playback/transcode/t1/index.m3u8",
                    "duration_ms":1000,"mode":"gpu","width":1920,"height":1080,"video_kbps":8000},"request_id":"r"}""",
                    HttpStatusCode.OK,
                    jsonHeaders,
                )
            },
            token = "tok",
        ).transcode("f1", startMs = 61_000, height = 1080, videoKbps = 8000, confirmed = false)
        assertThat(ok.sessionId).isEqualTo("t1")
        val sent = body!!
        assertThat(sent["start_ms"]!!.jsonPrimitive.content).isEqualTo("61000")
        assertThat(sent["height"]!!.jsonPrimitive.content).isEqualTo("1080")
        assertThat(sent["video_kbps"]!!.jsonPrimitive.content).isEqualTo("8000")
        assertThat(sent["confirmed"]!!.jsonPrimitive.content).isEqualTo("false")

        val refused = MeridianClient(
            base,
            MockEngine {
                respond(
                    """{"title":"权限不足","status":403,"code":"TRANSCODE_CONFIRM","detail":"不在家里的局域网，转码前需要确认"}""",
                    HttpStatusCode.Forbidden,
                    headersOf(HttpHeaders.ContentType, "application/problem+json"),
                )
            },
        )
        val error = assertThrows(MeridianException::class.java) {
            kotlinx.coroutines.runBlocking { refused.transcode("f1", 0, 720, 4000, confirmed = false) }
        }
        assertThat(error.code).isEqualTo("TRANSCODE_CONFIRM")
    }

    @Test
    fun `progress reports name this client and mark a stop`() = runTest {
        var body: JsonObject? = null
        MeridianClient(
            base,
            MockEngine { request ->
                assertThat(request.method).isEqualTo(HttpMethod.Put)
                body = Json.parseToJsonElement(String(request.body.toByteArray())).jsonObject
                respond("""{"data":{"position_ms":1},"request_id":"r"}""", HttpStatusCode.OK, jsonHeaders)
            },
            token = "tok",
        ).reportProgress("f1", positionMs = 1234, durationMs = 5000, stopped = true)
        val sent = body!!
        assertThat(sent["last_client"]!!.jsonPrimitive.content).isEqualTo("android")
        assertThat(sent["stopped"]!!.jsonPrimitive.content).isEqualTo("true")
        assertThat(sent["position_ms"]!!.jsonPrimitive.content).isEqualTo("1234")
        assertThat(sent).doesNotContainKey("is_played")
    }

    @Test
    fun `moving on marks the episode played and a conversion can pick the audio`() = runTest {
        val bodies = mutableListOf<JsonObject>()
        val client = MeridianClient(
            base,
            MockEngine { request ->
                bodies += Json.parseToJsonElement(String(request.body.toByteArray())).jsonObject
                val data = if (request.method == HttpMethod.Put) """{"position_ms":1}"""
                else """{"session_id":"t","playlist_url":"/p.m3u8"}"""
                respond("""{"data":$data,"request_id":"r"}""", HttpStatusCode.OK, jsonHeaders)
            },
            token = "tok",
        )
        client.reportProgress("f1", 1, 2, stopped = true, played = true)
        client.transcode("f1", 0, 720, 4000, confirmed = false, audioStreamIndex = 2)
        client.transcode("f1", 0, 720, 4000, confirmed = false)
        client.transcode("f1", 0, 720, 4000, confirmed = false, subtitleStreamIndex = 5)
        assertThat(bodies[0]["is_played"]!!.jsonPrimitive.content).isEqualTo("true")
        assertThat(bodies[1]["audio_stream_index"]!!.jsonPrimitive.content).isEqualTo("2")
        assertThat(bodies[2]).doesNotContainKey("audio_stream_index")
        assertThat(bodies[2]).doesNotContainKey("subtitle_stream_index")
        assertThat(bodies[3]["subtitle_stream_index"]!!.jsonPrimitive.content).isEqualTo("5")
    }

    @Test
    fun `picture subtitles keep their place among all subtitle tracks`() {
        val session = MeridianJson.decodeFromString<PlaybackSession>(
            """{"media_file_id":"f1","media_item_id":"i1","play_url":"/play/t/x.mkv",
            "streams":[{"id":"v","stream_index":0,"stream_type":"video","codec_name":"hevc"},
              {"id":"c","stream_index":5,"stream_type":"subtitle","codec_name":"hdmv_pgs_subtitle"},
              {"id":"a","stream_index":3,"stream_type":"subtitle","codec_name":"hdmv_pgs_subtitle"},
              {"id":"b","stream_index":4,"stream_type":"subtitle","codec_name":"subrip"}],
            "transcode":{"burns_subtitles":true,"tiers":[]}}""",
        )
        assertThat(session.pictureSubtitles.mapValues { it.value.streamIndex }).containsExactly(1, 3, 3, 5)
        assertThat(session.transcode!!.burnsSubtitles).isTrue()
        assertThat(MeridianJson.decodeFromString<TranscodeOffer>("{}").burnsSubtitles).isFalse()
    }

    @Test
    fun `a subtitle the server reads out of the file is told apart from a file next to it`() {
        val session = MeridianJson.decodeFromString<PlaybackSession>(
            """{"media_file_id":"f1","media_item_id":"i1","play_url":"/play/t/x.mkv",
            "streams":[{"id":"v","stream_index":0,"stream_type":"video"},
              {"id":"zh","stream_index":4,"stream_type":"subtitle"},{"id":"en","stream_index":3,"stream_type":"subtitle"}],
            "subtitles":[{"id":"file","url":"/a"},{"id":"zh","url":"/b"},{"id":"en","url":"/c"}]}""",
        )
        assertThat(session.subtitles.map(session::embeddedOrdinal)).containsExactly(null, 2, 1).inOrder()
    }

    @Test
    fun `session reads sidecar subtitles, skip markers and audio tracks`() {
        val session = MeridianJson.decodeFromString<PlaybackSession>(
            """{"media_file_id":"f","media_item_id":"i","episode_id":"e","play_url":"/play/t/x.mkv",
            "streams":[{"stream_index":2,"stream_type":"audio","codec_name":"flac","language":"jpn","channels":2},
              {"stream_index":0,"stream_type":"video","codec_name":"h264"},
              {"stream_index":1,"stream_type":"audio","codec_name":"aac","title":"导演评论","channels":6}],
            "subtitles":[{"id":"s1","label":"简体中文","language":"chi","format":"ass","is_default":true,
              "url":"/play/t/subtitles/s1.vtt"}],
            "skip":{"intro_start_ms":60000,"intro_end_ms":150000,"credits_start_ms":null,"credits_from_end_ms":90000}}""",
        )
        assertThat(session.subtitles.single().isDefault).isTrue()
        assertThat(session.audio.map { it.streamIndex }).containsExactly(1, 2).inOrder()
        assertThat(session.audio.map { it.label }).containsExactly("导演评论 · AAC · 5.1", "日语 · FLAC · 立体声").inOrder()
        assertThat(MediaStream(3, "audio").label).isEqualTo("音轨 3")

        val skip = session.skip!!
        assertThat(skip.introEnd(59_000)).isNull()
        assertThat(skip.introEnd(60_000)).isEqualTo(150_000)
        assertThat(skip.introEnd(149_500)).isNull()
        assertThat(skip.inCredits(1_400_000, durationMs = 1_500_000)).isFalse()
        assertThat(skip.inCredits(1_410_000, durationMs = 1_500_000)).isTrue()
        assertThat(skip.inCredits(1_410_000, durationMs = null)).isFalse()
    }

    @Test
    fun `next episode crosses seasons, skips missing files and keeps specials apart`() {
        val show = series(
            episode(1, 1), episode(1, 2), episode(1, 3, file = null), episode(1, 4),
            episode(2, 1), episode(0, 1), episode(0, 2),
        )
        assertThat(show.episodeAfter("e11")?.id).isEqualTo("e12")
        assertThat(show.episodeAfter("e12")?.id).isEqualTo("e14")
        assertThat(show.episodeAfter("e14")?.id).isEqualTo("e21")
        assertThat(show.episodeAfter("e21")).isNull()
        assertThat(show.episodeAfter("e01")?.id).isEqualTo("e02")
        assertThat(show.episodeAfter("e02")).isNull()
        assertThat(show.episodeAfter(null)).isNull()
    }

    @Test
    fun `the episode before follows the same rules, and the list holds one season`() {
        val show = series(
            episode(1, 4), episode(1, 1), episode(1, 2), episode(1, 3, file = null),
            episode(2, 1), episode(0, 1),
        )
        assertThat(show.episodeBefore("e14")?.id).isEqualTo("e12")
        assertThat(show.episodeBefore("e21")?.id).isEqualTo("e14")
        assertThat(show.episodeBefore("e11")).isNull()
        assertThat(show.episodeBefore("e01")).isNull()
        assertThat(show.episodesAround("e12").map { it.id }).containsExactly("e11", "e12", "e14").inOrder()
        assertThat(show.episodesAround(null)).isEmpty()
    }

    @Test
    fun `session addresses become absolute`() {
        val client = MeridianClient(base, MockEngine { respond("") })
        assertThat(client.absolute("/play/abc/x.mkv")).isEqualTo("$base/play/abc/x.mkv")
        assertThat(client.absolute("https://cdn/x")).isEqualTo("https://cdn/x")
    }

    @Test
    fun `danmaku asks for the window at a position and reads its comments`() = runTest {
        var query: String? = null
        val window = MeridianClient(
            base,
            MockEngine { request ->
                query = request.url.parameters["start_ms"]
                respond(
                    """{"data":{"status":"ready","start_ms":120000,"end_ms":240000,"sources":["bilibili"],
                    "comments":[{"time_ms":121000,"mode":5,"color":16711680,"text":"上"},
                    {"time_ms":122000,"mode":1,"color":16777215,"text":"过"}]},"request_id":"r"}""",
                    HttpStatusCode.OK,
                    jsonHeaders,
                )
            },
            token = "tok",
        ).danmaku("f1", 130_000)
        assertThat(query).isEqualTo("130000")
        assertThat(window.ready).isTrue()
        assertThat(window.comments.map { it.placement })
            .containsExactly(DanmakuPlacement.Top, DanmakuPlacement.Scroll).inOrder()
        assertThat(window.comments[0].color).isEqualTo(0xFF0000)
        assertThat(DanmakuWindow("unmatched").final).isTrue()
        assertThat(DanmakuWindow("busy").final).isFalse()
    }
}
