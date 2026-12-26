package app.meridian.client

import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.Response

/**
 * Remembers where [server] sent a `/play/` address. A player opens a film several times before the
 * first picture (its header, its index, the place to resume) and again for every seek; without this
 * each one waits for the server to look the drive's link up. A link that no longer works is asked
 * for again within the same request.
 */
internal class PlayLinks(private val server: HttpUrl, private val now: () -> Long = System::nanoTime) : Interceptor {
    private class Link(val url: HttpUrl, val at: Long)

    private val links = ConcurrentHashMap<HttpUrl, Link>()

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val address = request.url
        if (!address.isOn(server) || !address.encodedPath.startsWith("/play/")) return chain.proceed(request)

        val known = links[address]
        if (known != null && now() - known.at < KEEP_NS) {
            val response = try {
                chain.proceed(request.newBuilder().url(known.url).build())
            } catch (e: IOException) {
                if (chain.call().isCanceled()) throw e
                null
            }
            // 416 is an answer about the place asked for, not about the link.
            if (response != null && (response.isSuccessful || response.code == 416)) return response
            response?.close()
        }
        links.remove(address)

        val response = chain.proceed(request)
        val landed = response.request.url
        if (response.isSuccessful && !landed.isOn(server)) {
            links.values.removeAll { now() - it.at >= KEEP_NS }
            links[address] = Link(landed, now())
        }
        return response
    }

    private fun HttpUrl.isOn(other: HttpUrl) = host == other.host && port == other.port

    private companion object {
        /** Drive links live for hours; this only bounds how long one is used unseen by the server. */
        const val KEEP_NS = 10 * 60 * 1_000_000_000L
    }
}
