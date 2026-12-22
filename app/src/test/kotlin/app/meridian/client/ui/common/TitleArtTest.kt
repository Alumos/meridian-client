package app.meridian.client.ui.common

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class TitleArtTest {
    private val clear = 0x00FFFFFF
    private val white = 0xFFFFFFFF.toInt()
    private val black = 0xFF000000.toInt()
    private val red = 0xFFE01020.toInt()

    private fun pixels(vararg parts: Pair<Int, Int>) = parts.flatMap { (color, n) -> List(n) { color } }.toIntArray()

    @Test
    fun `one grey shade can be recoloured`() {
        assertThat(isPlain(pixels(clear to 500, white to 100))).isTrue()
        assertThat(isPlain(pixels(clear to 500, black to 100))).isTrue()
    }

    @Test
    fun `colour or outlined letters are left alone`() {
        assertThat(isPlain(pixels(clear to 500, white to 80, red to 20))).isFalse()
        assertThat(isPlain(pixels(clear to 500, white to 60, black to 40))).isFalse()
    }

    @Test
    fun `an empty image is left alone`() {
        assertThat(isPlain(pixels(clear to 10))).isFalse()
    }
}
