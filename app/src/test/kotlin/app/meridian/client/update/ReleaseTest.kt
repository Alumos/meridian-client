package app.meridian.client.update

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ReleaseTest {
    private val release = Release.parse(
        """{"code":12,"tag":"build-12","new_field":1,"apks":{
            "arm64-v8a":{"file":"meridian-build-12-arm64-v8a.apk","size":29,"sha256":"aa"},
            "armeabi-v7a":{"file":"meridian-build-12-armeabi-v7a.apk","size":27,"sha256":"bb"},
            "universal":{"file":"meridian-build-12-universal.apk","size":52,"sha256":"cc"}}}""",
    )

    @Test
    fun `takes the package of the device's best ABI, else the universal one`() {
        assertThat(release.apkFor(listOf("arm64-v8a", "armeabi-v7a", "armeabi"))?.sha256).isEqualTo("aa")
        assertThat(release.apkFor(listOf("armeabi-v7a", "armeabi"))?.sha256).isEqualTo("bb")
        assertThat(release.apkFor(listOf("x86_64"))?.sha256).isEqualTo("cc")
    }

    @Test
    fun `asks the mirror first and GitHub itself after it`() {
        val files = ReleaseFiles("https://github.com/a/b", "https://mirror.example.com/")
        assertThat(files.manifest()).containsExactly(
            "https://mirror.example.com/https://github.com/a/b/releases/latest/download/latest.json",
            "https://github.com/a/b/releases/latest/download/latest.json",
        ).inOrder()
        assertThat(files.apk(release, release.apks.getValue("universal")).last())
            .isEqualTo("https://github.com/a/b/releases/download/build-12/meridian-build-12-universal.apk")
    }
}
