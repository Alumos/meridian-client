package app.meridian.client.update

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** `latest.json`, attached to every release by the workflow. */
@Serializable
data class Release(
    /** The packages' version code: the number of the build, so it only grows. */
    val code: Int,
    val tag: String,
    /** By ABI, and `universal`. */
    val apks: Map<String, Apk>,
) {
    /** The package for a device that runs [abis], best first. */
    fun apkFor(abis: List<String>): Apk? = abis.firstNotNullOfOrNull { apks[it] } ?: apks["universal"]

    companion object {
        private val Lenient = Json { ignoreUnknownKeys = true }

        fun parse(text: String): Release = Lenient.decodeFromString(text)
    }
}

@Serializable
data class Apk(val file: String, val size: Long, val sha256: String)

/** Where files of the releases are; the addresses are made here, so a manifest cannot point elsewhere. */
class ReleaseFiles(private val repository: String, private val mirror: String) {
    /** The mirror first: from China it is many times faster than GitHub. */
    fun manifest(): List<String> = both("$repository/releases/latest/download/latest.json")

    fun apk(release: Release, apk: Apk): List<String> = both("$repository/releases/download/${release.tag}/${apk.file}")

    private fun both(address: String) = listOf(mirror + address, address)
}
