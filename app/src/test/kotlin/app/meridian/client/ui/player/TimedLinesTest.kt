package app.meridian.client.ui.player

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class TimedLinesTest {

    @Test
    fun `lines show between their start and end, in the order they started`() {
        val lines = TimedLines()
        lines.add(listOf(TimedLine(1000, 3000, "一"), TimedLine(2000, 4000, "二"), TimedLine(5000, 6000, "三")))
        assertThat(lines.at(500)).isEmpty()
        assertThat(lines.at(1000)).containsExactly("一")
        assertThat(lines.at(2500)).containsExactly("一", "二").inOrder()
        assertThat(lines.at(3000)).containsExactly("二")
        assertThat(lines.at(4500)).isEmpty()
        assertThat(lines.at(5500)).containsExactly("三")
    }

    @Test
    fun `lines read again after a seek are kept once, and late ones fall into place`() {
        val lines = TimedLines()
        lines.add(listOf(TimedLine(5000, 6000, "后")))
        lines.add(listOf(TimedLine(1000, 2000, "前"), TimedLine(5000, 6000, "后"), TimedLine(7000, 8000, " ")))
        assertThat(lines.size).isEqualTo(2)
        assertThat(lines.at(1500)).containsExactly("前")
        assertThat(lines.at(5500)).containsExactly("后")
    }
}
