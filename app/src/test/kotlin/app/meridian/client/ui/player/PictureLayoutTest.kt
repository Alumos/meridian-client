package app.meridian.client.ui.player

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class PictureLayoutTest {

    // A 20:9 phone in landscape and a 16:9 film.
    private val w = 2400f
    private val h = 1080f
    private val film = 16f / 9f

    @Test
    fun `fit, crop and stretch size the picture`() {
        assertThat(pictureFrame(w, h, film, FitMode.Fit)).isEqualTo(Frame(240f, 0f, 1920f, 1080f))
        assertThat(pictureFrame(w, h, film, FitMode.Crop)).isEqualTo(Frame(0f, -135f, 2400f, 1350f))
        assertThat(pictureFrame(w, h, film, FitMode.Stretch)).isEqualTo(Frame(0f, 0f, 2400f, 1080f))
    }

    @Test
    fun `a zoomed picture moves only as far as its edges allow`() {
        val zoomed = pictureFrame(w, h, film, FitMode.Fit, zoom = 2f, panX = 5000f, panY = -5000f)!!
        assertThat(zoomed.width).isEqualTo(3840f)
        assertThat(zoomed.left).isEqualTo(0f)
        assertThat(zoomed.bottom).isEqualTo(h)

        // At its own size a fitted picture cannot move at all.
        assertThat(pictureFrame(w, h, film, FitMode.Fit, panX = 300f)).isEqualTo(Frame(240f, 0f, 1920f, 1080f))
    }

    @Test
    fun `subtitles go on the part of the picture that is on screen`() {
        val cropped = pictureFrame(w, h, film, FitMode.Crop)!!
        assertThat(cropped.visibleOn(w, h)).isEqualTo(Frame(0f, 0f, 2400f, 1080f))
        val fitted = pictureFrame(w, h, film, FitMode.Fit)!!
        assertThat(fitted.visibleOn(w, h)).isEqualTo(fitted)
        assertThat(cropped.hiddenBelow(h)).isEqualTo(0.1f)
        assertThat(fitted.hiddenBelow(h)).isEqualTo(0f)
    }

    @Test
    fun `dialogue clears the controls, and stays when it already does`() {
        val full = Frame(0f, 0f, 2400f, 1080f)
        assertThat(full.raisedAbove(828f)).isWithin(0.001f).of(0.153f)
        assertThat(full.raisedAbove(1080f)).isEqualTo(0f)
        // Upright, the picture ends far above the controls.
        assertThat(Frame(0f, 900f, 1080f, 600f).raisedAbove(2100f)).isEqualTo(0f)
    }

    @Test
    fun `nothing to place before the screen or the picture is known`() {
        assertThat(pictureFrame(0f, 0f, film, FitMode.Fit)).isNull()
        assertThat(pictureFrame(w, h, null, FitMode.Crop)).isEqualTo(Frame(0f, 0f, w, h))
    }

    @Test
    fun `a shrunk picture stays in the middle`() {
        val shrunk = pictureFrame(w, h, film, FitMode.Fit, zoom = MIN_ZOOM, panX = 300f, panY = 300f)!!
        assertThat(shrunk).isEqualTo(Frame(720f, 270f, 960f, 540f))
    }
}
