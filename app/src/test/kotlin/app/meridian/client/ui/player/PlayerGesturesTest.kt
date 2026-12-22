package app.meridian.client.ui.player

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class PlayerGesturesTest {
    private val all = GestureSettings()

    @Test
    fun `direction and side pick what a drag does`() {
        assertThat(dragKind(100f, 1000f, 30f, 10f, false, all)).isEqualTo(DragKind.Seek)
        assertThat(dragKind(100f, 1000f, 10f, -30f, false, all)).isEqualTo(DragKind.Brightness)
        assertThat(dragKind(900f, 1000f, 10f, 30f, false, all)).isEqualTo(DragKind.Volume)
    }

    @Test
    fun `an enlarged picture moves instead`() {
        assertThat(dragKind(100f, 1000f, 30f, 10f, true, all)).isEqualTo(DragKind.Pan)
    }

    @Test
    fun `a gesture turned off does nothing`() {
        assertThat(dragKind(100f, 1000f, 30f, 10f, false, all.copy(seek = false))).isNull()
        assertThat(dragKind(100f, 1000f, 0f, 30f, false, all.copy(brightness = false))).isNull()
        assertThat(dragKind(900f, 1000f, 0f, 30f, false, all.copy(volume = false))).isNull()
    }

    @Test
    fun `a swipe stays inside the film`() {
        assertThat(swipeTarget(600_000L, 3_600_000L, 500f, 1000f)).isEqualTo(660_000L)
        assertThat(swipeTarget(10_000L, 3_600_000L, -1000f, 1000f)).isEqualTo(0L)
        assertThat(swipeTarget(3_590_000L, 3_600_000L, 1000f, 1000f)).isEqualTo(3_600_000L)
    }
}
