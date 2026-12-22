package app.meridian.client.ui.player

import app.meridian.client.api.MediaStream
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class KernelTest {
    private val plain = Screen(hdr = false, decodesDolbyVision = false)
    private val hdr = Screen(hdr = true, decodesDolbyVision = false)
    private val dolby = Screen(hdr = true, decodesDolbyVision = true)

    private fun video(range: String?, dv: Int? = null) =
        MediaStream(streamIndex = 0, streamType = "video", dynamicRange = range, dvProfile = dv)

    @Test
    fun `ordinary films go to ExoPlayer on any screen`() {
        for (screen in listOf(plain, hdr, dolby)) {
            assertThat(suitedKernel(disc = false, video("SDR"), screen)).isEqualTo(Kernel.Exo)
            assertThat(suitedKernel(disc = false, video = null, screen)).isEqualTo(Kernel.Exo)
        }
    }

    @Test
    fun `HDR is mapped by mpv only where the screen has none`() {
        for (range in listOf("HDR10", "HDR10+", "HLG")) {
            assertThat(suitedKernel(disc = false, video(range), plain)).isEqualTo(Kernel.Mpv)
            assertThat(suitedKernel(disc = false, video(range), hdr)).isEqualTo(Kernel.Exo)
        }
    }

    @Test
    fun `Dolby Vision without a picture underneath needs its decoder`() {
        assertThat(suitedKernel(disc = false, video("DV", dv = 5), hdr)).isEqualTo(Kernel.Mpv)
        assertThat(suitedKernel(disc = false, video("DV", dv = 5), dolby)).isEqualTo(Kernel.Exo)
        assertThat(suitedKernel(disc = false, video("DV HDR10", dv = 8), hdr)).isEqualTo(Kernel.Exo)
        assertThat(suitedKernel(disc = false, video("DV HDR10", dv = 7), plain)).isEqualTo(Kernel.Mpv)
    }

    @Test
    fun `discs go to mpv`() {
        assertThat(suitedKernel(disc = true, video("SDR"), dolby)).isEqualTo(Kernel.Mpv)
    }
}
