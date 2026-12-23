package app.meridian.client.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import androidx.core.content.edit
import androidx.core.content.pm.PackageInfoCompat
import app.meridian.client.BuildConfig
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/** Looks for a newer release on GitHub, downloads it and hands it to the system's installer. */
class Updater(private val context: Context, private val scope: CoroutineScope) {
    enum class Check { Idle, Running, UpToDate, Failed }

    sealed interface Step {
        data object Offer : Step
        data class Downloading(val progress: Float) : Step
        data class Failed(val reason: String) : Step
    }

    var check by mutableStateOf(Check.Idle)
        private set

    /** The newer release, once one is found. */
    var release by mutableStateOf<Release?>(null)
        private set

    /** Whether the viewer is being asked about [release]. */
    var asking by mutableStateOf(false)
        private set
    var step by mutableStateOf<Step>(Step.Offer)
        private set

    val apk: Apk? get() = release?.apkFor(Build.SUPPORTED_ABIS.asList())

    private val prefs = context.getSharedPreferences("app", Context.MODE_PRIVATE)
    private val files = ReleaseFiles(REPOSITORY, MIRROR)
    private val folder = File(context.cacheDir, "updates")
    private val http by lazy {
        OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()
    }
    private var download: Job? = null

    /** At most twice a day, and never again about a release that was turned down; builds without a number are left alone. */
    fun checkQuietly() {
        val now = System.currentTimeMillis()
        if (BuildConfig.VERSION_CODE == 1 || now - prefs.getLong(CHECKED_AT, 0) < TWELVE_HOURS) return
        look { found -> asking = found.code != prefs.getInt(TURNED_DOWN, 0) }
    }

    fun checkNow() = if (release != null) ask() else look { ask() }

    private fun ask() {
        step = Step.Offer
        asking = true
    }

    private fun look(onNewer: (Release) -> Unit) {
        if (check == Check.Running) return
        check = Check.Running
        scope.launch(Dispatchers.Main) {
            // Both at once and the newer answer counts: the mirror may keep an old copy for a while.
            val quick = http.newBuilder().callTimeout(10, TimeUnit.SECONDS).build()
            val newest = files.manifest()
                .map { url -> async(Dispatchers.IO) { runCatching { quick.get(url).use { Release.parse(it.body.string()) } }.getOrNull() } }
                .awaitAll()
                .filterNotNull()
                .maxByOrNull { it.code }
            if (newest == null) {
                check = Check.Failed
                return@launch
            }
            prefs.edit { putLong(CHECKED_AT, System.currentTimeMillis()) }
            check = Check.UpToDate
            if (newest.code > BuildConfig.VERSION_CODE) {
                release = newest
                onNewer(newest)
            } else {
                withContext(Dispatchers.IO) { folder.deleteRecursively() }
            }
        }
    }

    /** Later, or not at all; it stays on offer in the settings. */
    fun turnDown() {
        download?.cancel()
        asking = false
        release?.let { prefs.edit { putInt(TURNED_DOWN, it.code) } }
    }

    fun update() {
        val wanted = release ?: return
        val apk = apk ?: return
        if (download?.isActive == true) return
        step = Step.Downloading(0f)
        download = scope.launch(Dispatchers.Main) {
            val file = File(folder, apk.file)
            val problem = withContext(Dispatchers.IO) {
                if (file.isFile && file.length() == apk.size && file.sha256() == apk.sha256) return@withContext problemWith(file)
                folder.deleteRecursively()
                folder.mkdirs()
                val fetched = files.apk(wanted, apk).any { url ->
                    ensureActive()
                    try {
                        fetch(url, file, apk.size) { step = Step.Downloading(it) }
                        file.sha256() == apk.sha256
                    } catch (_: IOException) {
                        false
                    }
                }
                ensureActive()
                if (fetched) problemWith(file) else "下载失败，请稍后再试"
            }
            if (problem == null) {
                step = Step.Offer
                install(file)
            } else {
                withContext(Dispatchers.IO) { file.delete() }
                step = Step.Failed(problem)
            }
        }
    }

    private suspend fun fetch(url: String, into: File, size: Long, onProgress: (Float) -> Unit) = runInterruptible {
        http.get(url).use { response ->
            into.outputStream().use { out ->
                val from = response.body.byteStream()
                val buffer = ByteArray(64 * 1024)
                var done = 0L
                var shown = 0
                while (true) {
                    if (Thread.interrupted()) throw InterruptedException()
                    val n = from.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                    done += n
                    // A mirror's error page or the wrong file must not fill the device.
                    if (done > size) throw IOException("longer than announced")
                    val percent = (done * 100 / size).toInt()
                    if (percent != shown) {
                        shown = percent
                        onProgress(percent / 100f)
                    }
                }
            }
        }
    }

    /**
     * What is wrong with the package, if anything. The system refuses foreign signatures as well, but
     * only after its own dialog; the file came through a third party, so it is not even shown.
     */
    private fun problemWith(file: File): String? {
        val packages = context.packageManager
        val theirs = packages.getPackageArchiveInfo(file.path, SIGNERS) ?: return "安装包已损坏"
        val ours = packages.getPackageInfo(context.packageName, SIGNERS)
        return when {
            theirs.packageName != ours.packageName || theirs.signers().isEmpty() || theirs.signers() != ours.signers() ->
                "安装包签名不一致，已停止更新"
            PackageInfoCompat.getLongVersionCode(theirs) <= PackageInfoCompat.getLongVersionCode(ours) -> "已经是最新版本"
            else -> null
        }
    }

    private fun install(file: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        context.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    private companion object {
        const val REPOSITORY = "https://github.com/Alumos/meridian-client"
        const val MIRROR = "https://gh-proxy.com/"
        const val CHECKED_AT = "update_checked_at"
        const val TURNED_DOWN = "update_turned_down"
        const val TWELVE_HOURS = 12 * 3_600_000L

        @Suppress("DEPRECATION")
        val SIGNERS = if (Build.VERSION.SDK_INT >= 30) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES

        // Before Android 11 the new flag gives nothing for a package file.
        @Suppress("DEPRECATION")
        fun PackageInfo.signers(): Set<Signature> =
            (if (Build.VERSION.SDK_INT >= 30) signingInfo?.apkContentsSigners else signatures).orEmpty().toSet()

        fun OkHttpClient.get(url: String): Response {
            val response = newCall(Request.Builder().url(url).build()).execute()
            if (!response.isSuccessful) response.use { throw IOException("HTTP ${it.code}") }
            return response
        }

        fun File.sha256(): String {
            val digest = MessageDigest.getInstance("SHA-256")
            inputStream().use { from ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val n = from.read(buffer)
                    if (n < 0) break
                    digest.update(buffer, 0, n)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
