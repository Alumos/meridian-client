package app.meridian.client.disc

import java.nio.ByteBuffer

/** A stretch of the film: one stream file of the disc, or the part of it that belongs to the title. */
class DiscClip(val file: DiscFile, val startMs: Long, val durationMs: Long)

/**
 * The main film of a disc.
 *
 * @property transportStream Blu-ray's stream files, whose 188-byte packets each have four bytes in front.
 * @property languages Of the tracks, by the number that marks their packets; the streams themselves do not say.
 * @property chapters Where each chapter starts, in milliseconds.
 */
class DiscTitle(
    val clips: List<DiscClip>,
    val transportStream: Boolean,
    val languages: Map<Int, String> = emptyMap(),
    val chapters: List<Long> = emptyList(),
) {
    val durationMs: Long get() = clips.sumOf { it.durationMs }

    companion object {
        /** Finds the film on the disc [image]; throws [DiscException] when there is none to play. */
        fun of(image: UdfImage): DiscTitle {
            val top = image.names()
            return when {
                "BDMV" in top -> bluray(image)
                "VIDEO_TS" in top -> dvd(image)
                else -> throw DiscException("镜像里没有可以播放的影片")
            }
        }

        private fun bluray(image: UdfImage): DiscTitle {
            val streams = image.files("BDMV", "STREAM")
            val playlist = image.files("BDMV", "PLAYLIST")
                .filterKeys { it.endsWith(".MPLS") }
                .toSortedMap().values
                .mapNotNull { file -> runCatching { Playlist.parse(image.read(file)) }.getOrNull() }
                .filter { list -> list.items.isNotEmpty() && list.items.all { "${it.clip}.M2TS" in streams } }
                .let(::mainOf)
            if (playlist == null) {
                // Without a readable playlist the largest stream is the film on all but a few discs.
                val largest = streams.values.filter { it.name.endsWith(".M2TS") }.maxByOrNull { it.size }
                    ?: throw DiscException("镜像里没有可以播放的影片")
                return DiscTitle(listOf(DiscClip(largest, 0, 0)), transportStream = true)
            }
            return DiscTitle(
                clips = playlist.items.map { DiscClip(streams.getValue("${it.clip}.M2TS"), it.startMs, it.durationMs) },
                transportStream = true,
                languages = playlist.languages,
                chapters = playlist.chapters,
            )
        }

        /**
         * The longest playlist, counting a clip once: menus loop one short clip for hours. Among
         * equals the one with more chapters, then the first.
         */
        internal fun mainOf(playlists: List<Playlist>): Playlist? = playlists.maxWithOrNull(
            compareBy<Playlist> { list -> list.items.distinctBy { it.clip to it.startMs }.sumOf { it.durationMs } }
                .thenBy { -(it.items.size - it.items.distinctBy { item -> item.clip }.size) }
                .thenBy { it.chapters.size },
        )

        /** The title set with the most video; its files are one stream cut into pieces of 1 GB. */
        private fun dvd(image: UdfImage): DiscTitle {
            val sets = image.files("VIDEO_TS")
                .filterKeys { TITLE_VIDEO.matches(it) }
                .toSortedMap().values
                .groupBy { it.name.substring(4, 6) }
            val film = sets.values.maxByOrNull { set -> set.sumOf { it.size } } ?: throw DiscException("镜像里没有可以播放的影片")
            val whole = DiscFile("VIDEO.VOB", film.sumOf { it.size }, film.flatMap { it.extents })
            return DiscTitle(listOf(DiscClip(whole, 0, 0)), transportStream = false)
        }

        private val TITLE_VIDEO = Regex("VTS_\\d\\d_[1-9]\\.VOB")
    }
}

/** A Blu-ray playlist (`BDMV/PLAYLIST/xxxxx.mpls`). Every number is big-endian; times count 45 000 a second. */
internal class Playlist(val items: List<Item>, val languages: Map<Int, String>, val chapters: List<Long>) {
    class Item(val clip: String, val startMs: Long, val durationMs: Long)

    companion object {
        fun parse(bytes: ByteArray): Playlist {
            val data = ByteBuffer.wrap(bytes)
            if (data.text(0, 4) != "MPLS") throw DiscException("播放列表有误")
            val list = data.getInt(8)
            val marks = data.getInt(12)
            val count = data.u16(list + 6)
            val items = ArrayList<Item>(count)
            val starts = ArrayList<Pair<Long, Long>>(count)
            var languages = emptyMap<Int, String>()
            var at = list + 10
            var total = 0L
            repeat(count) { i ->
                val length = data.u16(at)
                val from = data.u32(at + 14)
                val until = data.u32(at + 18)
                if (until < from) throw DiscException("播放列表有误")
                items += Item(data.text(at + 2, 5), from / TICKS_PER_MS, (until - from) / TICKS_PER_MS)
                starts += from to total
                if (i == 0) languages = streams(data, at)
                total += until - from
                at += 2 + length
            }
            return Playlist(items, languages, if (marks > 0) chapters(data, marks, starts) else emptyList())
        }

        /** Languages of the sound and subtitle tracks of the play item at [item], by packet number. */
        private fun streams(data: ByteBuffer, item: Int): Map<Int, String> {
            var at = item + 34
            if (data.u8(item + 12) and 0x10 != 0) at += 2 + (data.u8(at) - 1).coerceAtLeast(0) * 10
            // Length and two reserved bytes, then how many of each kind there are.
            val video = data.u8(at + 4)
            val audio = data.u8(at + 5)
            val subtitles = data.u8(at + 6)
            at += 16
            val languages = HashMap<Int, String>()
            repeat(video + audio + subtitles) {
                val entry = data.u8(at)
                val pid = if (data.u8(at + 1) == 1) data.u16(at + 2) else null
                val traits = at + 1 + entry
                val size = data.u8(traits)
                val language = when (data.u8(traits + 1)) {
                    0x80, 0x81, 0x82, 0x83, 0x84, 0x85, 0x86, 0xA1, 0xA2 -> data.text(traits + 3, 3)
                    0x90 -> data.text(traits + 2, 3)
                    0x92 -> data.text(traits + 3, 3)
                    else -> null
                }
                if (pid != null && language != null && language.all { it in 'a'..'z' }) languages[pid] = language
                at = traits + 1 + size
            }
            return languages
        }

        private fun chapters(data: ByteBuffer, marks: Int, starts: List<Pair<Long, Long>>): List<Long> =
            (0 until data.u16(marks + 4)).mapNotNull { i ->
                val at = marks + 6 + i * 14
                val (from, before) = starts.getOrNull(data.u16(at + 2)) ?: return@mapNotNull null
                if (data.u8(at + 1) != 1) null else (before + data.u32(at + 4) - from).coerceAtLeast(0) / TICKS_PER_MS
            }

        private const val TICKS_PER_MS = 45

        private fun ByteBuffer.u8(at: Int) = get(at).toInt() and 0xFF
        private fun ByteBuffer.u16(at: Int) = getShort(at).toInt() and 0xFFFF
        private fun ByteBuffer.u32(at: Int) = getInt(at).toLong() and 0xFFFFFFFFL
        private fun ByteBuffer.text(at: Int, length: Int) = String(ByteArray(length) { get(at + it) }, Charsets.US_ASCII)
    }
}
