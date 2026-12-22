package app.meridian.client.mpv

import android.util.Log

/** Opens the `app://` addresses mpv is given. Called on mpv's own threads. */
interface MpvSource {
    fun open(address: String): MpvStream?
}

/** Media mpv reads through the app; [cancel] may come from any thread and ends a read under way. */
interface MpvStream {
    /** Bytes put at the start of [buffer], 0 at the end, below zero on failure. */
    fun read(buffer: ByteArray, length: Int): Int

    fun seek(position: Long): Long

    /** Below zero when unknown. */
    fun size(): Long

    fun cancel()

    fun close()
}

/**
 * libmpv, as far as [MpvPlayer] needs it; see `native/mpv_jni.c`. A build made without
 * `mise run libmpv` does not have it, which [available] tells.
 */
internal object MpvLib {
    val available: Boolean by lazy {
        try {
            System.loadLibrary("mpv")
            System.loadLibrary("meridian_mpv")
            true
        } catch (e: UnsatisfiedLinkError) {
            Log.w("MeridianMpv", "no libmpv", e)
            false
        }
    }

    const val EVENT_SHUTDOWN = 1
    const val EVENT_LOG = 2
    const val EVENT_COMMAND_REPLY = 5
    const val EVENT_START_FILE = 6
    const val EVENT_END_FILE = 7
    const val EVENT_FILE_LOADED = 8
    const val EVENT_PLAYBACK_RESTART = 21
    const val EVENT_PROPERTY = 22
    const val END_ERROR = 4

    /**
     * For an end-of-file event [error] is the reason's error code and [detail] the reason; for the
     * reply to a command, [detail] is the command's id. [entry] is mpv's number for the file.
     */
    class Event(val kind: Int, val error: Int, val detail: Long, val entry: Long, val name: String?, val value: String?)

    /** Waits for the next event; `null` when [seconds] pass without one. */
    fun nextEvent(handle: Long, seconds: Double): Event? {
        val raw = next(handle, seconds) ?: return null
        return Event(
            (raw[0] as Long).toInt(), (raw[1] as Long).toInt(), raw[2] as Long, raw[3] as Long,
            (raw[4] as ByteArray?)?.decodeToString(), (raw[5] as ByteArray?)?.decodeToString(),
        )
    }

    fun set(handle: Long, name: String, value: String): Int = set(handle, name.encodeToByteArray(), value.encodeToByteArray())
    fun setAsync(handle: Long, name: String, value: String): Int = setAsync(handle, name.encodeToByteArray(), value.encodeToByteArray())
    fun get(handle: Long, name: String): String? = get(handle, name.encodeToByteArray())?.decodeToString()
    fun observe(handle: Long, name: String): Int = observe(handle, name.encodeToByteArray())
    /** The reply to the command comes as an event with [id]; see [Event]. */
    fun command(handle: Long, id: Long, vararg args: String): Int = command(handle, id, Array(args.size) { args[it].encodeToByteArray() })
    fun log(handle: Long, level: String): Int = log(handle, level.encodeToByteArray())

    @JvmStatic external fun create(): Long
    @JvmStatic external fun initialize(handle: Long): Int
    @JvmStatic external fun serve(handle: Long, source: MpvSource): Long
    @JvmStatic external fun terminate(handle: Long)
    @JvmStatic external fun retain(value: Any): Long
    @JvmStatic external fun release(reference: Long)
    @JvmStatic private external fun set(handle: Long, name: ByteArray, value: ByteArray): Int
    @JvmStatic private external fun setAsync(handle: Long, name: ByteArray, value: ByteArray): Int
    @JvmStatic private external fun get(handle: Long, name: ByteArray): ByteArray?
    @JvmStatic private external fun observe(handle: Long, name: ByteArray): Int
    @JvmStatic private external fun command(handle: Long, id: Long, args: Array<ByteArray>): Int
    @JvmStatic private external fun log(handle: Long, level: ByteArray): Int
    @JvmStatic private external fun next(handle: Long, seconds: Double): Array<Any?>?
}
