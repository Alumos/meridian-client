package app.meridian.client

import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.util.LruCache
import androidx.core.content.getSystemService
import app.meridian.client.api.MeridianClient
import app.meridian.client.api.PlaybackSession
import app.meridian.client.data.Session
import app.meridian.client.data.SessionStore
import app.meridian.client.ui.theme.AppLook
import app.meridian.client.update.Updater
import coil3.ImageLoader
import coil3.annotation.ExperimentalCoilApi
import coil3.gif.AnimatedImageDecoder
import coil3.gif.GifDecoder
import coil3.network.cachecontrol.CacheControlCacheStrategy
import coil3.network.ktor3.KtorNetworkFetcherFactory
import coil3.request.crossfade
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import okhttp3.ConnectionPool
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import ui.feice.mochi.theme.MochiGraphics
import ui.feice.mochi.theme.MochiGraphicsLevel

class MeridianApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        // Refracting glass costs a shader pass per frame, more than TV boxes and entry phones can spare.
        if (packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK) || getSystemService<ActivityManager>()?.isLowRamDevice == true) {
            MochiGraphics.level = MochiGraphicsLevel.Mid
        }
    }
}

/** App-wide objects, created once. */
class AppContainer(private val context: Context) {
    val sessions = SessionStore(context)

    /** Outlives screens: last progress reports and closing conversions after the player is gone. */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val look = AppLook(context)

    val updater = Updater(context, appScope)

    /** Subtitle translations made so far, by language, model and text. */
    val translations = LruCache<String, String>(8_000)

    private var current: SignedInScope? = null

    /** A client for signing in, before there is a session. */
    fun anonymousClient(baseUrl: String) = MeridianClient(baseUrl, OkHttp.create())

    /** The objects for [session], shared by every screen; replaced when the session changes. */
    @Synchronized
    fun signedIn(session: Session): SignedInScope {
        current?.takeIf { it.session == session }?.let { return it }
        current?.close()
        return SignedInScope(context, session).also { current = it }
    }
}

/** What exists while signed in: the API client, an image loader and the player's HTTP client. */
class SignedInScope(context: Context, val session: Session) {
    /** One pool, so that the player starts on a connection the pages have already opened. */
    private val connections = ConnectionPool()

    val client = MeridianClient(session.serverUrl, OkHttp.create { config { connectionPool(connections) } }, session.token)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var ahead: Ahead? = null

    /** Asks for the playback session as a play button is pressed, while the player is still opening. */
    @Synchronized
    fun openAhead(mediaFileId: String) {
        ahead = Ahead(mediaFileId, SystemClock.elapsedRealtime(), scope.async { runCatching { client.playbackSession(mediaFileId) } })
    }

    /** The session asked for by [openAhead] when it is for this file and recent, else a new one. */
    suspend fun playbackSession(mediaFileId: String): PlaybackSession {
        val asked = synchronized(this) { ahead.also { ahead = null } }
            ?.takeIf { it.file == mediaFileId && SystemClock.elapsedRealtime() - it.at < AHEAD_MS }
        return asked?.answer?.await()?.getOrNull() ?: client.playbackSession(mediaFileId)
    }

    private class Ahead(val file: String, val at: Long, val answer: Deferred<Result<PlaybackSession>>)

    @OptIn(ExperimentalCoilApi::class)
    val images: ImageLoader = ImageLoader.Builder(context)
        .components {
            // Posters are immutable, library covers change and say so in max-age and ETag.
            add(KtorNetworkFetcherFactory(httpClient = { client.http }, cacheStrategy = { CacheControlCacheStrategy() }))
            // Library covers may be animated GIFs.
            add(if (Build.VERSION.SDK_INT >= 28) AnimatedImageDecoder.Factory() else GifDecoder.Factory())
        }
        .crossfade(true)
        .build()

    /** For artwork on other hosts, such as TMDB: these requests must not carry the token. */
    val outsideImages: ImageLoader = run {
        val http = HttpClient(OkHttp.create())
        ImageLoader.Builder(context)
            .components { add(KtorNetworkFetcherFactory(httpClient = { http })) }
            .crossfade(true)
            .build()
    }

    /**
     * For the player. The token goes only to this server's `/api/` paths (converted playlists and
     * segments); `/play/...` is signed on its own and redirects to drive CDNs that must not see it.
     */
    val playerHttp: OkHttpClient = run {
        val server = session.serverUrl.toHttpUrl()
        OkHttpClient.Builder()
            .connectionPool(connections)
            .addInterceptor(PlayLinks(server))
            // The server makes converted segments on demand and waits up to 50 s for one.
            .readTimeout(60, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val request = chain.request()
                val url = request.url
                val ours = url.host == server.host && url.port == server.port && url.encodedPath.startsWith("/api/")
                chain.proceed(
                    if (ours) request.newBuilder().header("Authorization", "Bearer ${session.token}").build() else request,
                )
            }
            .build()
    }

    fun close() {
        scope.cancel()
        images.shutdown()
        outsideImages.shutdown()
        client.close()
        playerHttp.dispatcher.executorService.shutdown()
        connections.evictAll()
    }

    private companion object {
        const val AHEAD_MS = 10_000L
    }
}

val Context.container: AppContainer
    get() = (applicationContext as MeridianApp).container
