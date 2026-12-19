package app.meridian.client.ui.player

import app.meridian.client.api.DanmakuComment
import app.meridian.client.api.DanmakuPlacement
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class DanmakuFieldTest {

    // 1000 px wide, rows of 27 px: ten rows above the bottom margin and the two bottom rows.
    private fun geometry(settings: DanmakuSettings = DanmakuSettings(area = 0.3f)) =
        DanmakuGeometry(1000f, 1000f, 20f, settings, scrollMs = 10_000)

    private fun field(settings: DanmakuSettings = DanmakuSettings(area = 0.3f)) =
        DanmakuField { c: DanmakuComment -> c.text.length * 100f to Unit }.apply { layout(geometry(settings)) }

    private fun comments(vararg list: DanmakuComment) = { from: Long, to: Long ->
        list.asSequence().filter { it.timeMs in from..to }
    }

    @Test
    fun `scrolling comments share a row only once the first is fully in`() {
        val source = comments(
            DanmakuComment(0, 1, text = "一"),
            DanmakuComment(10, 1, text = "二"),
            DanmakuComment(2000, 1, text = "三"),
        )
        val f = field()
        f.advance(0, source)
        f.advance(10, source)
        val placed = f.advance(2000, source)
        val row = placed.associate { it.shown.comment.text to it.shown.row }
        assertThat(row["一"]).isEqualTo(0)
        // The first is barely in at 10 ms: the second takes the next row.
        assertThat(row["二"]).isEqualTo(1)
        // By 2 s the first has moved 220 px in, past its width and the gap.
        assertThat(row["三"]).isEqualTo(0)
        val first = placed.single { it.shown.comment.text == "一" }
        assertThat(first.x).isWithin(0.5f).of(1000f - 2000 * 1100f / 10_000)
    }

    @Test
    fun `a full field drops comments unless overlap is allowed`() {
        val many = (0 until 30).map { DanmakuComment(it.toLong(), 1, text = "满$it") }.toTypedArray()
        val dropped = field().advance(29, comments(*many))
        val rows = geometry().rows
        assertThat(dropped).hasSize(rows)

        val overlapping = field(DanmakuSettings(area = 0.3f, antiOverlap = false)).advance(29, comments(*many))
        assertThat(overlapping).hasSize(30)
    }

    @Test
    fun `top and bottom comments stay four seconds in the middle`() {
        val source = comments(DanmakuComment(0, 5, text = "顶"), DanmakuComment(0, 4, text = "底"))
        val f = field()
        val placed = f.advance(0, source)
        val top = placed.single { it.shown.placement == DanmakuPlacement.Top }
        val bottom = placed.single { it.shown.placement == DanmakuPlacement.Bottom }
        assertThat(top.x).isEqualTo(450f)
        assertThat(top.y).isEqualTo(0f)
        assertThat(bottom.y).isGreaterThan(top.y)
        assertThat(f.advance(1000, source)).hasSize(2)
        assertThat(f.advance(2000, source)).hasSize(2)
        assertThat(f.advance(3000, source)).hasSize(2)
        assertThat(f.advance(4001, source)).isEmpty()
    }

    @Test
    fun `a seek fills the screen with what should be there, and hidden kinds stay hidden`() {
        val source = comments(DanmakuComment(50_000, 1, text = "早"), DanmakuComment(55_000, 5, text = "顶"))
        val f = field()
        f.advance(0, source)
        val after = f.advance(56_000, source).map { it.shown.comment.text }
        assertThat(after).containsExactly("早", "顶")

        val noTop = field(DanmakuSettings(area = 0.3f, atTop = false))
        assertThat(noTop.advance(56_000, source).map { it.shown.comment.text }).containsExactly("早")
    }
}
