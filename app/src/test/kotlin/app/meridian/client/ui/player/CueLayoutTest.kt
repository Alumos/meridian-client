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

    private fun List<Cue>.of(text: String) = single { it.text.toString() == text }

    @Test
    fun `a translation and its original on one spot are put one above the other`() {
        val laid = arrangeCues(listOf(cue("原文", 0.042f), cue("译文", 0.064f)))
        assertThat(laid.of("译文").line).isEqualTo(0.95f)
        assertThat(laid.of("原文").line).isWithin(1e-4f).of(0.95f - 0.064f * 1.2f)
    }

    @Test
    fun `text at the top stacks downwards, keeps its size, and longer text takes more room`() {
        val laid = arrangeCues(
            listOf(
                cue("上\n两行", 0.05f, line = 0.05f, anchor = Cue.ANCHOR_TYPE_START),
                cue("下", 0.04f, line = 0.05f, anchor = Cue.ANCHOR_TYPE_START),
            ),
            style = SubtitleStyle(scale = 2f, secondaryScale = 2f, lift = 0.1f, shift = 0.1f),
        )
        assertThat(laid.of("上\n两行").line).isEqualTo(0.05f)
        assertThat(laid.of("下").line).isWithin(1e-4f).of(0.05f + 0.05f * 2 * 1.2f)
        assertThat(laid.of("下").textSize).isEqualTo(0.04f)
        assertThat(laid.of("下").position).isEqualTo(0.5f)
    }

    @Test
    fun `the main and the secondary line of a pair are sized apart`() {
        val laid = arrangeCues(
            listOf(cue("原文", 0.04f), cue("译文", 0.06f)),
            style = SubtitleStyle(scale = 1.5f, secondaryScale = 0.5f),
        )
        assertThat(laid.of("译文").textSize).isWithin(1e-5f).of(0.09f)
        assertThat(laid.of("原文").textSize).isWithin(1e-5f).of(0.02f)
        // Stacked by the new size of the main line.
        assertThat(laid.of("原文").line).isWithin(1e-4f).of(0.95f - 0.09f * 1.2f)
    }

    @Test
    fun `lines without a place go to the bottom and take the size they are given`() {
        val laid = arrangeCues(listOf(Cue.Builder().setText("甲").build()), style = SubtitleStyle(scale = 2f), baseSize = 0.05f)
        val only = laid.single()
        assertThat(only.line).isEqualTo(0.92f)
        assertThat(only.lineAnchor).isEqualTo(Cue.ANCHOR_TYPE_END)
        assertThat(only.textSize).isWithin(1e-5f).of(0.1f)
    }

    @Test
    fun `WebVTT dialogue, numbered from the bottom, is sized and moved like any other`() {
        fun row(text: String, line: Float) = Cue.Builder().setText(text).setPosition(0.5f).setLine(line, Cue.LINE_TYPE_NUMBER).build()
        val laid = arrangeCues(listOf(row("甲", -1f), row("乙", -2f)), style = SubtitleStyle(scale = 2f, lift = 0.1f), baseSize = 0.05f)
        assertThat(laid.of("甲").textSize).isWithin(1e-5f).of(0.1f)
        assertThat(laid.of("甲").line).isWithin(1e-4f).of(0.82f)
        assertThat(laid.of("乙").line).isLessThan(0.82f)
        // Rows counted from the top are signs, and stay.
        assertThat(arrangeCues(listOf(row("丙", 0f)), style = SubtitleStyle(lift = 0.1f)).single().line).isEqualTo(0f)
    }

    @Test
    fun `a second track goes above the dialogue at the bottom, or at the bottom alone`() {
        val laid = arrangeCues(
            listOf(cue("原文", 0.04f), cue("译文", 0.06f), cue("标注", 0.05f, line = 0.1f, anchor = Cue.ANCHOR_TYPE_START)),
            secondary = listOf("second"),
            style = SubtitleStyle(secondaryScale = 0.5f),
            baseSize = 0.05f,
        )
        val second = laid.of("second")
        // The original is a secondary line too, so it shrinks with the second track.
        assertThat(second.line).isWithin(1e-4f).of(0.95f - 0.06f * 1.2f - 0.02f * 1.2f)
        assertThat(second.textSize).isWithin(1e-5f).of(0.025f)

        val alone = arrangeCues(emptyList(), secondary = listOf("only", " "))
        assertThat(alone).hasSize(1)
        assertThat(alone.single().line).isEqualTo(0.92f)
    }

    @Test
    fun `lift and shift move the dialogue and leave the top`() {
        val laid = arrangeCues(
            listOf(cue("对白", 0.06f), cue("标注", 0.05f, line = 0.1f, anchor = Cue.ANCHOR_TYPE_START), Cue.Builder().setText("无位").build()),
            secondary = listOf("副"),
            style = SubtitleStyle(lift = 0.2f, shift = -0.1f),
        )
        assertThat(laid.of("对白").line).isWithin(1e-4f).of(0.75f)
        assertThat(laid.of("对白").position).isWithin(1e-5f).of(0.4f)
        assertThat(laid.of("无位").line).isWithin(1e-4f).of(0.72f)
        assertThat(laid.of("无位").position).isWithin(1e-5f).of(0.4f)
        assertThat(laid.of("副").position).isWithin(1e-5f).of(0.4f)
        assertThat(laid.of("标注").line).isEqualTo(0.1f)
        assertThat(laid.of("标注").position).isEqualTo(0.5f)
    }

    @Test
    fun `nothing to show stays nothing`() {
        val none = emptyList<Cue>()
        assertThat(arrangeCues(none)).isSameInstanceAs(none)
    }

    @Test
    fun `a long line moved sideways stops at the edge instead of wrapping`() {
        val long = "这是一句很长很长的对白，长到几乎占满画面的宽度了吧"
        val laid = arrangeCues(
            listOf(cue(long, 0.06f), cue("短", 0.06f, line = 0.8f)),
            style = SubtitleStyle(shift = 0.3f),
            aspect = 16f / 9f,
        )
        val width = (long.length + 0.25f) * 0.06f / (16f / 9f)
        assertThat(laid.of(long).position).isWithin(1e-4f).of(1f - width / 2 - 0.02f)
        assertThat(laid.of("短").position).isWithin(1e-5f).of(0.8f)
    }

    @Test
    fun `a line that wraps pushes the one above it further up`() {
        val long = "这是一句很长很长的对白，放大以后一行肯定放不下了"
        val laid = arrangeCues(listOf(cue("原文", 0.04f), cue(long, 0.06f)), style = SubtitleStyle(scale = 2f), aspect = 16f / 9f)
        // 24.25 em at 0.12 of the height is 1.64 of the width: two rows of the usable 0.9.
        assertThat(laid.of("原文").line).isWithin(1e-4f).of(0.95f - 0.12f * 2 * 1.2f)
    }
}
