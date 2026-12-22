package app.meridian.client.mpv

import android.net.Uri
import android.util.Log
import androidx.media3.common.C
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import app.meridian.client.BuildConfig
import okhttp3.Call
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Gives mpv the app's own data sources, so that what ExoPlayer may read, and with which
 * credentials, holds for mpv too. [factory] makes a source out of the calls it is to use.
 */
internal class MpvSources(private val calls: Call.Factory, private val factory: (Call.Factory) -> DataSource.Factory) : MpvSource {
    private val addresses = ConcurrentHashMap<String, Uri>()
    private val count = AtomicInteger()

    /** Why reading last failed; mpv itself takes a failed read for the end of the file. */
    @Volatile var trouble: IOException? = null

    /** The address to give mpv for [uri], never used before. */
    fun addressOf(uri: Uri): String = "app://${count.incrementAndGet()}".also { addresses[it] = uri }

    fun clear() {
        addresses.clear()
        trouble = null
    }

    override fun open(address: String): MpvStream? {
        val uri = addresses[address] ?: return null
        val current = CancellableCalls(calls)
        val stream = SourceStream(uri, factory(current).createDataSource(), current) { trouble = it }
        return if (stream.start()) stream else null
    }
}

/** Remembers the call under way, which unlike a data source may be cancelled from any thread. */
private class CancellableCalls(private val calls: Call.Factory) : Call.Factory {
    @Volatile private var call: Call? = null
    @Volatile var cancelled = false
        private set

    override fun newCall(request: okhttp3.Request): Call = calls.newCall(request).also {
        call = it
        if (cancelled) it.cancel()
    }

    fun cancel() {
        cancelled = true
        call?.cancel()
    }
}

private class SourceStream(
    private val uri: Uri,
    private val source: DataSource,
    private val calls: CancellableCalls,
    private val onTrouble: (IOException) -> Unit,
) : MpvStream {
    private var position = 0L
    private var size = -1L
    private var open = false

    fun start(): Boolean = try {
        reopen()
        true
    } catch (e: IOException) {
        fail(e)
        false
    }

    private fun reopen() {
        source.close()
        open = false
        val length = source.open(DataSpec.Builder().setUri(uri).setPosition(position).build())
        open = true
        if (length != C.LENGTH_UNSET.toLong()) size = position + length
    }

    override fun read(buffer: ByteArray, length: Int): Int {
        if (size in 0..position) return 0
        var attempts = 0
        while (true) {
            try {
                if (!open) reopen()
                val n = source.read(buffer, 0, length)
                if (n == C.RESULT_END_OF_INPUT) return 0
                position += n
                return n
            } catch (e: IOException) {
                open = false
                // A dropped connection picks up where it was; what does not come back is for the player.
                if (calls.cancelled || ++attempts > RETRIES) {
                    fail(e)
                    return -1
                }
            }
        }
    }

    override fun seek(position: Long): Long {
        if (size in 0 until position) return -1
        if (position != this.position) {
            this.position = position
            open = false
        }
        return position
    }

    override fun size(): Long = size

    override fun cancel() = calls.cancel()

    override fun close() = source.close()

    private fun fail(e: IOException) {
        if (calls.cancelled) return
        if (BuildConfig.DEBUG) Log.d("MeridianMpv", "read", e)
        onTrouble(e)
    }

    private companion object {
        const val RETRIES = 2
    }
}
