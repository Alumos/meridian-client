package app.meridian.client.ui.player

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class SubtitleTranslationTest {
    /** A line every three seconds. */
    private val lines = List(100) { TimedLine(it * 3_000L, it * 3_000L + 2_000, "line $it") }

    @Test
    fun `lines due soon go first, a few at a time`() {
        val batch = nextBatch(lines, 30_000) { false }
        assertThat(batch).hasSize(8)
        assertThat(batch.first()).isEqualTo("line 10")
    }

    @Test
    fun `with the near lines done, more go at once`() {
        val done = (0..40).map { "line $it" }.toSet()
        val batch = nextBatch(lines, 30_000) { it in done }
        assertThat(batch).hasSize(24)
        assertThat(batch.first()).isEqualTo("line 41")
    }

    @Test
    fun `a buffer growing line by line waits until enough have gathered, unless one is due`() {
        val few = lines.subList(40, 43)
        assertThat(nextBatch(few, 30_000) { false }).isEmpty()
        assertThat(nextBatch(few, 110_000) { false }).hasSize(3)
    }

    @Test
    fun `repeats go once, and lines without words not at all`() {
        val some = listOf(TimedLine(0, 1_000, "No."), TimedLine(2_000, 3_000, "♪ ♪"), TimedLine(4_000, 5_000, "No."), TimedLine(6_000, 7_000, "..."))
        assertThat(nextBatch(some, 0) { false }).containsExactly("No.")
    }

    @Test
    fun `lines between two moments include one still showing`() {
        val timed = TimedLines().apply { add(lines) }
        assertThat(timed.between(4_000, 9_000).map { it.text }).containsExactly("line 1", "line 2", "line 3").inOrder()
    }

    @Test
    fun `a track in the viewer's language needs no translation`() {
        val ai = AiSettings(language = "简体中文")
        assertThat(ai.speaks("zh-Hans")).isTrue()
        assertThat(ai.speaks("en")).isFalse()
        assertThat(ai.speaks(null)).isFalse()
        assertThat(AiSettings(baseUrl = "api.example.com", model = "m").ready).isFalse()
    }
}
