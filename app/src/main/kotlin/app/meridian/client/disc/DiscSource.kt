package app.meridian.client.disc

import android.net.Uri
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import java.io.IOException

/**
 * The film of a disc image on the server, opened once and then read clip by clip from the addresses
 * in [clips]. Nothing is unpacked or stored: every read is a range of the image.
 */
class Disc private constructor(val title: DiscTitle) {

    val clips: List<Uri> = title.clips.indices.map { "$SCHEME://clip/$it".toUri() }

    /** Reads `disc:` addresses out of the image at [image] and hands everything else to [upstream]. */
    fun source(image: Uri, upstream: DataSource.Factory): DataSource.Factory =
        DataSource.Factory { DiscDataSource(title, image, upstream.createDataSource()) }

    companion object {
        const val SCHEME = "disc"

        /** Looks through the image at [image]; blocks while it reads. */
        fun open(image: Uri, upstream: DataSource.Factory): Disc {
            val title = ImageReader(image, upstream.createDataSource()).use { DiscTitle.of(UdfImage(it)).also { t -> checkReadable(t, it) } }
            return Disc(title)
        }

        /** Copy-protected discs keep all but the first packet of every 6 KB encrypted. */
        private fun checkReadable(title: DiscTitle, reader: RandomReader) {
            if (!title.transportStream) return
            val clip = title.clips.first().file
            val unit = ByteArray(PACKET * 32)
            if (clip.size < unit.size * 2L) return
            reader.read(clip.extents.placeOf(clip.size / 2 / unit.size * unit.size), unit)
            val intact = (0 until 32).count { unit[it * PACKET + PREFIX] == SYNC }
            if (intact < 16) throw DiscException("原盘有版权加密，无法播放")
        }

        internal const val PACKET = 192
        internal const val PREFIX = 4
        private const val SYNC = 0x47.toByte()
    }
}

/** Reads single places of the image, a stretch at a time as they tend to lie close together. */
private class ImageReader(private val image: Uri, private val upstream: DataSource) : RandomReader, AutoCloseable {
    private val blocks = object : LinkedHashMap<Long, ByteArray>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<Long, ByteArray>) = size > 32
    }

    override fun read(position: Long, into: ByteArray) {
        var done = 0
        while (done < into.size) {
            val at = position + done
            val block = blocks.getOrPut(at / BLOCK) { load(at / BLOCK) }
            val from = (at % BLOCK).toInt()
            val count = minOf(into.size - done, block.size - from)
            if (count <= 0) throw DiscException("光盘镜像不完整")
            block.copyInto(into, done, from, from + count)
            done += count
        }
    }

    private fun load(number: Long): ByteArray {
        val out = ByteArray(BLOCK)
        var size = 0
        try {
            upstream.open(DataSpec.Builder().setUri(image).setPosition(number * BLOCK).setLength(BLOCK.toLong()).build())
            while (size < BLOCK) {
                val n = upstream.read(out, size, BLOCK - size)
                if (n == C.RESULT_END_OF_INPUT) break
                size += n
            }
        } finally {
            upstream.close()
        }
        return if (size == BLOCK) out else out.copyOf(size)
    }

    override fun close() = upstream.close()

    private companion object {
        const val BLOCK = 128 * 1024
    }
}

/**
 * One clip as a plain stream. The four bytes Blu-ray puts before each transport packet are left
 * out, as players expect the packets alone.
 */
private class DiscDataSource(
    private val title: DiscTitle,
    private val image: Uri,
    private val upstream: DataSource,
) : BaseDataSource(true) {
    private var spec: DataSpec? = null
    private var other = false
    private var clip: DiscFile? = null

    /** Next byte of the clip's file, and how many bytes the reader still wants. */
    private var at = 0L
    private var left = 0L

    /** Bytes until the open upstream range ends; a hole is a range without an upstream. */
    private var range = 0L
    private var hole = false
    private var streaming = false
    private val skipped = ByteArray(Disc.PREFIX)

    override fun open(dataSpec: DataSpec): Long {
        spec = dataSpec
        other = dataSpec.uri.scheme != Disc.SCHEME
        if (other) return upstream.open(dataSpec)
        transferInitializing(dataSpec)
        val file = title.clips.getOrNull(dataSpec.uri.lastPathSegment?.toIntOrNull() ?: -1)?.file
            ?: throw IOException("unknown clip ${dataSpec.uri}")
        val size = title.playable(file.size)
        if (dataSpec.position > size) throw DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
        clip = file
        at = title.inFile(dataSpec.position)
        left = size - dataSpec.position
        if (dataSpec.length != C.LENGTH_UNSET.toLong()) left = minOf(left, dataSpec.length)
        range = 0
        streaming = true
        transferStarted(dataSpec)
        return left
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (other) return upstream.read(buffer, offset, length)
        if (length == 0) return 0
        if (left == 0L) return C.RESULT_END_OF_INPUT
        var wanted = minOf(length.toLong(), left).toInt()
        if (title.transportStream) {
            val inPacket = (at % Disc.PACKET).toInt()
            if (inPacket < Disc.PREFIX) {
                var toSkip = Disc.PREFIX - inPacket
                while (toSkip > 0) toSkip -= take(skipped, 0, toSkip)
                return read(buffer, offset, length)
            }
            wanted = minOf(wanted, Disc.PACKET - inPacket)
        }
        val n = take(buffer, offset, wanted)
        left -= n
        bytesTransferred(n)
        return n
    }

    /** Reads bytes of the file as it lies in the image. */
    private fun take(buffer: ByteArray, offset: Int, length: Int): Int {
        if (range == 0L) openRange()
        val wanted = minOf(length.toLong(), range).toInt()
        val n = if (hole) {
            buffer.fill(0, offset, offset + wanted)
            wanted
        } else {
            upstream.read(buffer, offset, wanted)
        }
        if (n == C.RESULT_END_OF_INPUT) throw IOException("image ended early")
        at += n
        range -= n
        return n
    }

    private fun openRange() {
        upstream.close()
        var before = 0L
        val extent = clip!!.extents.first { extent -> (at < before + extent.length).also { if (!it) before += extent.length } }
        range = before + extent.length - at
        hole = extent.start < 0
        if (hole) return
        upstream.open(
            DataSpec.Builder().setUri(image).setPosition(extent.start + at - before).setLength(range).build(),
        )
    }

    override fun getUri(): Uri? = if (other) upstream.uri else spec?.uri

    override fun close() {
        try {
            upstream.close()
        } finally {
            if (streaming) {
                streaming = false
                transferEnded()
            }
            spec = null
            clip = null
        }
    }
}

/** Bytes of a clip's file that reach the player. */
internal fun DiscTitle.playable(fileSize: Long): Long =
    if (transportStream) fileSize / Disc.PACKET * (Disc.PACKET - Disc.PREFIX) else fileSize

/** Where byte [position] of what the player reads is in the clip's file. */
internal fun DiscTitle.inFile(position: Long): Long {
    if (!transportStream) return position
    val packet = Disc.PACKET - Disc.PREFIX
    return position / packet * Disc.PACKET + if (position % packet == 0L) 0 else Disc.PREFIX + position % packet
}
