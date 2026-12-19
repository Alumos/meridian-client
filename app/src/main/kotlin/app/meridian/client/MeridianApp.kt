package app.meridian.client

import android.app.Application
import android.content.Context
import app.meridian.client.api.MeridianClient
import app.meridian.client.data.Session
import app.meridian.client.data.SessionStore
import coil3.ImageLoader
import coil3.annotation.ExperimentalCoilApi
import coil3.network.ktor3.KtorNetworkFetcherFactory
import coil3.request.crossfade
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class MeridianApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}

/** App-wide objects, created once. */
class AppContainer(private val context: Context) {
    val sessions = SessionStore(context)

    /** Outlives screens: last progress reports and closing conversions after the player is gone. */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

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
    val client = MeridianClient(session.serverUrl, OkHttp.create(), session.token)

    @OptIn(ExperimentalCoilApi::class)
    val images: ImageLoader = ImageLoader.Builder(context)
        .components { add(KtorNetworkFetcherFactory(client.http)) }
        .crossfade(true)
        .build()

    /**
     * For the player. The token goes only to this server's `/api/` paths (converted playlists and
     * segments); `/play/...` is signed on its own and redirects to drive CDNs that must not see it.
     */
    val playerHttp: OkHttpClient = run {
        val server = session.serverUrl.toHttpUrl()
        OkHttpClient.Builder()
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
        images.shutdown()
        client.close()
        playerHttp.dispatcher.executorService.shutdown()
        playerHttp.connectionPool.evictAll()
    }
}

val Context.container: AppContainer
    get() = (applicationContext as MeridianApp).container
