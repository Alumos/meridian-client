package app.meridian.client

import com.google.common.truth.Truth.assertThat
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Test

class PlayLinksTest {
    private val asked = ArrayList<String>()
    private var linksWork = true
    private var clock = 0L
    private var redirects = true

    /** Stands for the network, with redirects already followed. */
    private val http = OkHttpClient.Builder()
        .addInterceptor(PlayLinks("http://nas.example.com:8080".toHttpUrl()) { clock })
        .addInterceptor { chain ->
            val url = chain.request().url
            asked += url.host + url.encodedPath
            val direct = url.host == "cdn.example.com"
            val landed = if (direct || !redirects || !url.encodedPath.startsWith("/play/")) url else "https://cdn.example.com/f".toHttpUrl()
            Response.Builder()
                .request(chain.request().newBuilder().url(landed).build())
                .protocol(Protocol.HTTP_1_1)
                .code(if (direct && !linksWork) 403 else 206)
                .message("")
                .body("".toResponseBody())
                .build()
        }
        .build()

    private fun get(path: String): Int =
        http.newCall(Request.Builder().url("http://nas.example.com:8080$path").build()).execute().use { it.code }

    @Test
    fun `the link is asked for once`() {
        repeat(3) { get("/play/t/a.mkv") }
        assertThat(asked).containsExactly("nas.example.com/play/t/a.mkv", "cdn.example.com/f", "cdn.example.com/f").inOrder()
    }

    @Test
    fun `a refused link is replaced within the request`() {
        get("/play/t/a.mkv")
        linksWork = false
        assertThat(get("/play/t/a.mkv")).isEqualTo(206)
        assertThat(asked.last()).isEqualTo("nas.example.com/play/t/a.mkv")
    }

    @Test
    fun `an old link is not used`() {
        get("/play/t/a.mkv")
        clock = 11 * 60 * 1_000_000_000L
        get("/play/t/a.mkv")
        assertThat(asked).containsExactly("nas.example.com/play/t/a.mkv", "nas.example.com/play/t/a.mkv")
    }

    @Test
    fun `what the server sends itself, and other paths, go through as they are`() {
        redirects = false
        repeat(2) { get("/play/t/a.mkv") }
        repeat(2) { get("/api/v1/x") }
        assertThat(asked.toSet()).containsExactly("nas.example.com/play/t/a.mkv", "nas.example.com/api/v1/x")
    }
}
