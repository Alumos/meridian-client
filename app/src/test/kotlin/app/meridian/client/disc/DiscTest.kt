package app.meridian.client.disc

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertThrows

class DiscTest {
    @Test
    fun `finds the film on a Blu-ray image with a metadata partition`() {
        val image = FakeUdf()
        val menu = playlist(listOf(item("00001", 0, 5_000)).let { one -> List(50) { one.single() } })
        val film = playlist(
            listOf(item("00800", 600_000, 4_200_000), item("00801", 600_000, 1_800_000)),
            chapters = listOf(Triple(0, 600_000L, 1), Triple(0, 900_000L, 1), Triple(1, 660_000L, 1), Triple(1, 700_000L, 2)),
        )
        image.write(
            "BDMV" to mapOf(
                "PLAYLIST" to mapOf("00000.mpls" to menu, "00800.mpls" to film, "00900.mpls" to ByteArray(20)),
                "STREAM" to mapOf(
                    "00001.m2ts" to ByteArray(2_048) { 1 },
                    "00800.m2ts" to ByteArray(5_000) { 2 },
                    "00801.m2ts" to ByteArray(3_000) { 3 },
                ),
            ),
        )
        val title = DiscTitle.of(UdfImage(image))
        assertThat(title.transportStream).isTrue()
        assertThat(title.clips.map { it.file.name }).containsExactly("00800.M2TS", "00801.M2TS").inOrder()
        assertThat(title.clips.map { it.file.size }).containsExactly(5_000L, 3_000L).inOrder()
        assertThat(title.durationMs).isEqualTo(6_000_000)
        assertThat(title.languages).containsExactly(0x1100, "jpn", 0x1200, "zho")
        assertThat(title.chapters).containsExactly(0L, 300_000L, 4_260_000L).inOrder()

        val second = title.clips[1].file
        val bytes = ByteArray(1)
        image.read(second.extents.placeOf(2_999), bytes)
        assertThat(bytes[0]).isEqualTo(3)
    }

    @Test
    fun `joins the pieces of a DVD's main title`() {
        val image = FakeUdf()
        image.write(
            "VIDEO_TS" to mapOf(
                "VIDEO_TS.VOB" to ByteArray(9_000),
                "VTS_01_1.VOB" to ByteArray(100),
                "VTS_02_0.VOB" to ByteArray(9_000),
                "VTS_02_1.VOB" to ByteArray(4_096) { 4 },
                "VTS_02_2.VOB" to ByteArray(10) { 5 },
            ),
        )
        val title = DiscTitle.of(UdfImage(image))
        assertThat(title.transportStream).isFalse()
        val film = title.clips.single().file
        assertThat(film.size).isEqualTo(4_106)
        val bytes = ByteArray(1)
        image.read(film.extents.placeOf(4_100), bytes)
        assertThat(bytes[0]).isEqualTo(5)
    }

    @Test
    fun `an image without a film or without UDF is refused`() {
        val image = FakeUdf()
        image.write("STUFF" to mapOf("a.txt" to ByteArray(3)))
        assertThat(assertThrows(DiscException::class.java) { DiscTitle.of(UdfImage(image)) }).hasMessageThat().contains("没有可以播放")
        assertThrows(DiscException::class.java) { UdfImage(FakeUdf()) }
    }

    @Test
    fun `positions leave out the bytes before each packet`() {
        val title = DiscTitle(emptyList(), transportStream = true)
        assertThat(title.playable(192 * 10 + 50)).isEqualTo(1_880)
        assertThat(title.inFile(0)).isEqualTo(0)
        assertThat(title.inFile(187)).isEqualTo(191)
        assertThat(title.inFile(188)).isEqualTo(192)
        assertThat(title.inFile(189)).isEqualTo(197)
        assertThat(DiscTitle(emptyList(), transportStream = false).inFile(189)).isEqualTo(189)
    }

    private fun item(clip: String, startMs: Long, durationMs: Long) = Triple(clip, startMs, durationMs)

    /** A playlist whose items each have a video, a Japanese audio and a Chinese subtitle track. */
    private fun playlist(items: List<Triple<String, Long, Long>>, chapters: List<Triple<Int, Long, Int>> = emptyList()): ByteArray {
        val out = ByteBuffer.allocate(20_000)
        out.put("MPLS0300".toByteArray()).putInt(40)
        out.position(40)
        out.putInt(0).putShort(0).putShort(items.size.toShort()).putShort(0)
        for ((clip, start, duration) in items) {
            val at = out.position()
            out.putShort(0).put(clip.toByteArray()).put("M2TS".toByteArray()).putShort(1).put(0)
            out.putInt((start * 45).toInt()).putInt(((start + duration) * 45).toInt())
            out.position(at + 34)
            out.putShort(0).putShort(0).put(1).put(1).put(1).position(at + 34 + 16)
            stream(out, 0x1011, byteArrayOf(0x24, 0x61))
            stream(out, 0x1100, byteArrayOf(0x83.toByte(), 0x61) + "jpn".toByteArray())
            stream(out, 0x1200, byteArrayOf(0x90.toByte()) + "zho".toByteArray())
            out.putShort(at, (out.position() - at - 2).toShort())
        }
        val marks = out.position()
        out.putInt(12, marks).putInt(0).putShort(chapters.size.toShort())
        for ((index, time, type) in chapters) {
            out.put(0).put(type.toByte()).putShort(index.toShort()).putInt((time * 45).toInt()).putShort(-1).putInt(0)
        }
        return out.array().copyOf(out.position())
    }

    private fun stream(out: ByteBuffer, pid: Int, traits: ByteArray) {
        out.put(9).put(1).putShort(pid.toShort()).put(ByteArray(6)).put(traits.size.toByte()).put(traits)
    }
}

/** Writes just enough of a UDF 2.50 image, with its folders in a metadata partition. */
private class FakeUdf : RandomReader {
    private val sectors = HashMap<Long, ByteArray>()
    private var nextMeta = 2L
    private var nextData = 1_000L

    override fun read(position: Long, into: ByteArray) {
        for (i in into.indices) {
            val at = position + i
            into[i] = sectors[at / 2048]?.get((at % 2048).toInt()) ?: 0
        }
    }

    @Suppress("UNCHECKED_CAST")
    fun write(vararg top: Pair<String, Map<String, Any>>) {
        sector(256) { tag(2).putInt(16, 3 * 2048).putInt(20, 32) }
        sector(32) { tag(5).putShort(22, 0).putInt(188, PARTITION.toInt()) }
        sector(33) {
            tag(6).putInt(212, 2048).putInt(248, 2048).putInt(252, 0).putShort(256, 1).putInt(264, 70).putInt(268, 2)
            put(440, 1).put(441, 6).putShort(444, 0)
            put(446, 2).put(447, 64)
            "*UDF Metadata Partition".toByteArray().forEachIndexed { i, b -> put(446 + 5 + i, b) }
            putShort(446 + 38, 0).putInt(446 + 40, 0)
        }
        sector(34) { tag(8) }
        // The metadata file, in two pieces that are not next to each other.
        sector(PARTITION) {
            tag(266).put(27, 0xFA.toByte()).putShort(34, 0).putLong(56, 600 * 2048L).putInt(212, 16)
            putInt(216, 4 * 2048).putInt(220, 10).putInt(224, 596 * 2048).putInt(228, 100)
        }
        meta(0) { tag(256).putInt(400, 2048).putInt(404, 1).putShort(408, 1) }
        folder(1, top.toMap())
    }

    private fun meta(block: Long, fill: ByteBuffer.() -> Unit) = sector(PARTITION + if (block < 4) 10 + block else 100 + block - 4, fill)

    @Suppress("UNCHECKED_CAST")
    private fun folder(block: Long, content: Map<String, Any>) {
        val list = ByteBuffer.allocate(2048).order(ByteOrder.LITTLE_ENDIAN)
        identifier(list, "", 1, 0x0A)
        for ((name, what) in content) {
            val at = nextMeta++
            identifier(list, name, at, if (what is Map<*, *>) 2 else 0)
            if (what is Map<*, *>) folder(at, what as Map<String, Any>) else file(at, what as ByteArray)
        }
        val size = list.position()
        val data = nextMeta++
        meta(data) { put(list.array(), 0, size) }
        meta(block) {
            tag(261).put(27, 4).putShort(34, 0).putLong(56, size.toLong()).putInt(172, 8)
            putInt(176, size).putInt(180, data.toInt())
        }
    }

    /** Content in the plain partition, its first two sectors apart from the rest. */
    private fun file(block: Long, bytes: ByteArray) {
        val pieces = bytes.toList().chunked(4096).map { it.toByteArray() }
        meta(block) {
            tag(266).put(27, 5).putShort(34, 1).putLong(56, bytes.size.toLong()).putInt(212, pieces.size * 16)
            pieces.forEachIndexed { i, piece ->
                val at = nextData
                nextData += 5
                piece.toList().chunked(2048).forEachIndexed { k, part -> sector(PARTITION + at + k) { put(part.toByteArray()) } }
                putInt(216 + i * 16, piece.size).putInt(220 + i * 16, at.toInt()).putShort(224 + i * 16, 0)
            }
        }
    }

    private fun identifier(out: ByteBuffer, name: String, block: Long, traits: Int) {
        val at = out.position()
        val encoded = if (name.isEmpty()) ByteArray(0) else byteArrayOf(8) + name.toByteArray(Charsets.ISO_8859_1)
        out.putShort(at, 257).put(at + 18, traits.toByte()).put(at + 19, encoded.size.toByte())
        out.putInt(at + 20, 2048).putInt(at + 24, block.toInt()).putShort(at + 28, 1)
        out.position(at + 38)
        out.put(encoded)
        out.position((out.position() + 3) and 3.inv())
    }

    private fun sector(number: Long, fill: ByteBuffer.() -> Unit) {
        sectors[number] = ByteArray(2048).also { ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).fill() }
    }

    private fun ByteBuffer.tag(id: Int): ByteBuffer = putShort(0, id.toShort())

    private companion object {
        const val PARTITION = 300L
    }
}
