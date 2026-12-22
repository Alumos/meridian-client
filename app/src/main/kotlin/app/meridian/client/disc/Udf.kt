package app.meridian.client.disc

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Something read at any place, such as a file on the server. */
interface RandomReader {
    /** Fills [into] from [position] on; throws [IOException] when it cannot. */
    fun read(position: Long, into: ByteArray)
}

/** A run of bytes of the image; a hole ([start] below zero) reads as zeros. */
data class Extent(val start: Long, val length: Long)

/** A file of the image and where its bytes are. */
class DiscFile(val name: String, val size: Long, val extents: List<Extent>)

/** Thrown for an image that is not a disc this reader knows. */
class DiscException(message: String) : IOException(message)

/**
 * Reads the UDF file system of a disc image as far as finding files goes: 1.02 as on DVDs up to
 * 2.60 with a metadata partition as on Blu-rays (ECMA-167 and the OSTA UDF specification).
 * Every multi-byte number is little-endian.
 */
class UdfImage(private val reader: RandomReader) {
    private class Entry(val directory: Boolean, val icb: Address)

    /** A block of a partition; [partition] is the place in the volume's partition maps. */
    private data class Address(val block: Long, val partition: Int)

    private class Node(val directory: Boolean, val size: Long, val extents: List<Extent>, val inline: ByteArray?)

    /** Start of each mapped partition, as a function from block to place in the image. */
    private val partitions = ArrayList<(Long) -> Long>()
    private val root: Node

    init {
        val anchor = sector(ANCHOR_SECTOR)
        if (anchor.tag() != TAG_ANCHOR) throw DiscException("不是 UDF 光盘镜像")
        val count = (anchor.u32(16) / SECTOR).coerceAtMost(MAX_DESCRIPTORS)
        val first = anchor.u32(20)
        val starts = HashMap<Int, Long>()
        var volume: ByteBuffer? = null
        for (i in 0 until count) {
            val d = sector(first + i)
            when (d.tag()) {
                TAG_PARTITION -> starts[d.u16(22)] = d.u32(188) * SECTOR
                TAG_VOLUME -> volume = d
                TAG_END -> break
            }
        }
        val logical = volume ?: throw DiscException("光盘镜像缺少卷信息")
        if (logical.u32(212) != SECTOR) throw DiscException("不支持的光盘块大小")
        var at = 440
        val metadata = ArrayList<Pair<Int, Pair<Int, Long>>>()
        repeat(logical.u32(268).toInt().coerceAtMost(MAX_PARTITIONS)) {
            val type = logical.u8(at)
            val length = logical.u8(at + 1)
            if (length < 6 || at + length > SECTOR) throw DiscException("光盘分区信息有误")
            if (type == 1) {
                val start = starts[logical.u16(at + 4)] ?: throw DiscException("光盘分区信息有误")
                partitions += { block -> start + block * SECTOR }
            } else {
                val name = String(ByteArray(23) { logical.get(at + 5 + it) }, Charsets.US_ASCII)
                if (!name.startsWith("*UDF Metadata Partition")) throw DiscException("不支持的光盘分区")
                metadata += partitions.size to (logical.u16(at + 38) to logical.u32(at + 40))
                partitions += { throw DiscException("光盘分区信息有误") }
            }
            at += length
        }
        // The metadata partition is itself a file, kept in the partition it is laid over.
        for ((index, where) in metadata) {
            val (number, location) = where
            val start = starts[number] ?: throw DiscException("光盘分区信息有误")
            val file = parseNode(sector((start / SECTOR) + location)) { address -> start + address.block * SECTOR }
            partitions[index] = { block -> file.extents.placeOf(block * SECTOR) }
        }
        val set = sector(place(address(logical, 248)) / SECTOR)
        if (set.tag() != TAG_FILE_SET) throw DiscException("光盘镜像缺少文件表")
        root = node(address(set, 400))
        if (!root.directory) throw DiscException("光盘镜像缺少文件表")
    }

    /** Files in the folder at [path], by upper-case name; empty when there is no such folder. */
    fun files(vararg path: String): Map<String, DiscFile> = folder(path)?.let(::list).orEmpty()
        .filterValues { !it.directory }
        .mapValues { (name, entry) -> node(entry.icb).let { DiscFile(name, it.size, it.extents) } }

    /** Names in the folder at [path], upper-case. */
    fun names(vararg path: String): Set<String> = folder(path)?.let(::list).orEmpty().keys

    fun file(vararg path: String): DiscFile? {
        val entry = folder(path.copyOf(path.size - 1).requireNoNulls())?.let(::list)?.get(path.last()) ?: return null
        return if (entry.directory) null else node(entry.icb).let { DiscFile(path.last(), it.size, it.extents) }
    }

    fun read(file: DiscFile): ByteArray {
        if (file.size > MAX_SMALL_FILE) throw DiscException("光盘索引文件过大")
        return bytes(file.extents, file.size)
    }

    private fun folder(path: Array<out String>): Node? = path.fold(root as Node?) { at, name ->
        at?.let(::list)?.get(name)?.takeIf { it.directory }?.let { node(it.icb) }
    }

    private fun list(folder: Node): Map<String, Entry> {
        if (folder.size > MAX_SMALL_FILE) throw DiscException("光盘目录过大")
        val data = ByteBuffer.wrap(folder.inline ?: bytes(folder.extents, folder.size)).order(ByteOrder.LITTLE_ENDIAN)
        val entries = LinkedHashMap<String, Entry>()
        var at = 0
        while (at + 38 <= data.limit()) {
            if (data.tag(at) != TAG_FILE_IDENTIFIER) break
            val traits = data.u8(at + 18)
            val nameLength = data.u8(at + 19)
            val nameAt = at + 38 + data.u16(at + 36)
            if (nameAt + nameLength > data.limit()) break
            if (traits and (TRAIT_DELETED or TRAIT_PARENT) == 0 && nameLength > 1) {
                val wide = data.u8(nameAt) == 16
                val name = String(
                    ByteArray(nameLength - 1) { data.get(nameAt + 1 + it) },
                    if (wide) Charsets.UTF_16BE else Charsets.ISO_8859_1,
                )
                entries[name.uppercase()] = Entry(traits and TRAIT_DIRECTORY != 0, address(data, at + 20))
            }
            at = (nameAt + nameLength + 3) and 3.inv()
        }
        return entries
    }

    private fun node(address: Address): Node =
        parseNode(sector(place(address) / SECTOR), address.partition) { place(it) }

    private fun parseNode(entry: ByteBuffer, partition: Int = 0, place: (Address) -> Long): Node {
        val header = when (entry.tag()) {
            TAG_FILE_ENTRY -> 176
            TAG_EXTENDED_FILE_ENTRY -> 216
            else -> throw DiscException("光盘文件信息有误")
        }
        val size = entry.getLong(56)
        val at = header + entry.u32(header - 8).toInt()
        val length = entry.u32(header - 4).toInt()
        if (size < 0 || length < 0 || at < header || at + length > SECTOR) throw DiscException("光盘文件信息有误")
        val directory = entry.u8(27) == TYPE_DIRECTORY
        return when (val kind = entry.u16(34) and 7) {
            0, 1 -> Node(directory, size, extents(entry, at, length, wide = kind == 1, partition, size, place), null)
            3 -> Node(directory, size, emptyList(), ByteArray(length) { entry.get(at + it) })
            else -> throw DiscException("不支持的光盘文件格式")
        }
    }

    private fun extents(
        entry: ByteBuffer, from: Int, length: Int, wide: Boolean, partition: Int, size: Long, place: (Address) -> Long,
    ): List<Extent> {
        val out = ArrayList<Extent>()
        val step = if (wide) 16 else 8
        var data = entry
        var at = from
        var end = from + length
        var left = size
        var hops = 0
        while (at + step <= end && left > 0) {
            val raw = data.u32(at)
            val bytes = raw and 0x3FFFFFFF
            if (bytes == 0L) break
            val address = if (wide) address(data, at) else Address(data.u32(at + 4), partition)
            at += step
            when ((raw ushr 30).toInt()) {
                // More of the list is elsewhere.
                3 -> {
                    if (++hops > MAX_DESCRIPTORS) throw DiscException("光盘文件信息有误")
                    data = sector(place(address) / SECTOR)
                    if (data.tag() != TAG_MORE_EXTENTS) throw DiscException("光盘文件信息有误")
                    at = 24
                    end = 24 + data.u32(20).toInt()
                    if (end > SECTOR) throw DiscException("光盘文件信息有误")
                }
                0 -> {
                    out.append(Extent(place(address), minOf(bytes, left)))
                    left -= bytes
                }
                else -> {
                    out.append(Extent(-1, minOf(bytes, left)))
                    left -= bytes
                }
            }
        }
        return out
    }

    /** A file is written in pieces of at most 1 GB, most often one after the other. */
    private fun ArrayList<Extent>.append(next: Extent) {
        val last = lastOrNull()
        val joins = last != null && if (next.start < 0) last.start < 0 else last.start >= 0 && last.start + last.length == next.start
        if (joins) this[lastIndex] = last!!.copy(length = last.length + next.length) else add(next)
    }

    private fun bytes(extents: List<Extent>, size: Long): ByteArray {
        val out = ByteArray(size.toInt())
        var at = 0
        for (extent in extents) {
            val part = ByteArray(minOf(extent.length, size - at).toInt())
            if (extent.start >= 0) reader.read(extent.start, part)
            part.copyInto(out, at)
            at += part.size
        }
        return out
    }

    private fun place(address: Address): Long =
        partitions.getOrNull(address.partition)?.invoke(address.block) ?: throw DiscException("光盘分区信息有误")

    private fun address(data: ByteBuffer, at: Int) = Address(data.u32(at + 4), data.u16(at + 8))

    private fun sector(number: Long): ByteBuffer {
        val data = ByteArray(SECTOR.toInt())
        reader.read(number * SECTOR, data)
        return ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
    }

    private companion object {
        const val SECTOR = 2048L
        const val ANCHOR_SECTOR = 256L
        const val MAX_DESCRIPTORS = 64L
        const val MAX_PARTITIONS = 8
        const val MAX_SMALL_FILE = 8L * 1024 * 1024
        const val TAG_ANCHOR = 2
        const val TAG_PARTITION = 5
        const val TAG_VOLUME = 6
        const val TAG_END = 8
        const val TAG_FILE_SET = 256
        const val TAG_FILE_IDENTIFIER = 257
        const val TAG_MORE_EXTENTS = 258
        const val TAG_FILE_ENTRY = 261
        const val TAG_EXTENDED_FILE_ENTRY = 266
        const val TYPE_DIRECTORY = 4
        const val TRAIT_DIRECTORY = 2
        const val TRAIT_DELETED = 4
        const val TRAIT_PARENT = 8
    }
}

/** The place in the image of byte [offset] of a file made of these extents. */
internal fun List<Extent>.placeOf(offset: Long): Long {
    var left = offset
    for (extent in this) {
        if (left < extent.length) return if (extent.start < 0) -1 else extent.start + left
        left -= extent.length
    }
    throw DiscException("光盘文件信息有误")
}

private fun ByteBuffer.tag(at: Int = 0) = u16(at)
private fun ByteBuffer.u8(at: Int) = get(at).toInt() and 0xFF
private fun ByteBuffer.u16(at: Int) = getShort(at).toInt() and 0xFFFF
private fun ByteBuffer.u32(at: Int) = getInt(at).toLong() and 0xFFFFFFFFL
