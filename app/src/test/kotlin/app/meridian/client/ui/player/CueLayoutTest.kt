package app.meridian.client.ui.player

import androidx.media3.common.text.Cue
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class CueLayoutTest {

    private fun cue(
        text: String,
        size: Float,
        line: Float = 0.95f,
        anchor: Int = Cue.ANCHOR_TYPE_END,
        position: Float = 0.5f,
    ) = Cue.Builder()
        .setText(text)
        .setLine(line, Cue.LINE_TYPE_FRACTION)
        .setLineAnchor(anchor)
        .setPosition(position)
        .setTextSize(size, Cue.TEXT_SIZE_TYPE_FRACTIONAL_IGNORE_PADDING)
        .build()

    private fun List<Cue>.lineOf(text: String) = single { it.text.toString() == text }.line

    @Test
    fun `a translation and its original on one spot are put one above the other`() {
        val spread = spreadCues(listOf(cue("原文", 0.042f), cue("译文", 0.064f)))
        assertThat(spread.lineOf("译文")).isEqualTo(0.95f)
        assertThat(spread.lineOf("原文")).isWithin(1e-4f).of(0.95f - 0.064f * 1.2f)
    }

    @Test
    fun `text at the top stacks downwards and longer text takes more room`() {
        val spread = spreadCues(
            listOf(
                cue("上\n两行", 0.05f, line = 0.05f, anchor = Cue.ANCHOR_TYPE_START),
                cue("下", 0.04f, line = 0.05f, anchor = Cue.ANCHOR_TYPE_START),
            ),
        )
        assertThat(spread.lineOf("上\n两行")).isEqualTo(0.05f)
        assertThat(spread.lineOf("下")).isWithin(1e-4f).of(0.05f + 0.05f * 2 * 1.2f)
    }

    @Test
    fun `cues on different spots, alone, or without a line are left alone`() {
        val apart = listOf(cue("左", 0.05f, position = 0.2f), cue("右", 0.05f, position = 0.8f))
        assertThat(spreadCues(apart)).isSameInstanceAs(apart)

        val single = listOf(cue("一", 0.05f))
        assertThat(spreadCues(single)).isSameInstanceAs(single)

        val unplaced = listOf(Cue.Builder().setText("甲").build(), Cue.Builder().setText("乙").build())
        assertThat(spreadCues(unplaced)).isSameInstanceAs(unplaced)
    }

    @Test
    fun `lifting moves the lines at the bottom and leaves the top ones`() {
        val cues = listOf(cue("对白", 0.06f), cue("标注", 0.05f, line = 0.1f, anchor = Cue.ANCHOR_TYPE_START))
        val lifted = liftCues(cues, 0.2f)
        assertThat(lifted.lineOf("对白")).isWithin(1e-4f).of(0.75f)
        assertThat(lifted.lineOf("标注")).isEqualTo(0.1f)
        assertThat(liftCues(cues, 0f)).isSameInstanceAs(cues)
    }
}
