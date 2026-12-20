package app.meridian.client.ui.me

import android.content.Context
import android.text.format.Formatter
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.meridian.client.BuildConfig
import app.meridian.client.R
import app.meridian.client.SignedInScope
import app.meridian.client.ui.player.DanmakuControls
import app.meridian.client.ui.player.DanmakuSettings
import app.meridian.client.ui.player.ExoSettings
import app.meridian.client.ui.player.FitMode
import app.meridian.client.ui.player.PlayerPrefs
import app.meridian.client.ui.player.SubtitleStyle
import app.meridian.client.ui.player.SubtitleStyleControls
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val SOURCE_URL = "https://github.com/Alumos/meridian-client"

@Composable
fun SettingsScreen(signedIn: SignedInScope, page: SettingsPage, onBack: () -> Unit, onOpen: (SettingsPage) -> Unit) {
    val context = LocalContext.current
    val vm = viewModel { SettingsViewModel(context.applicationContext, signedIn) }
    // The player may have changed the same settings, and images keep filling the cache.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refresh() }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(page.title) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "返回") }
                },
            )
        },
    ) { padding ->
        SettingsColumn(padding) {
            when (page) {
                SettingsPage.Playback -> {
                    item { SectionTitle("播放内核") }
                    item {
                        Group(
                            listOf(
                                { Option("ExoPlayer", selected = true) {} },
                                { Option("mpv", selected = false, enabled = false) {} },
                            ),
                        )
                    }
                    item { SectionTitle("内核参数") }
                    item {
                        Group(
                            listOf(
                                { Link("ExoPlayer") { onOpen(SettingsPage.Exo) } },
                                { Link("mpv", onClick = null) },
                            ),
                        )
                    }
                    item { SectionTitle("画面") }
                    item {
                        Group(FitMode.entries.map { mode -> { Option(mode.label, mode == vm.fit) { vm.chooseFit(mode) } } })
                    }
                    item { SectionTitle("快进快退") }
                    item {
                        Group(
                            PlayerPrefs.SEEK_STEPS.map { s ->
                                { Option("$s 秒", s == vm.seekStep) { vm.chooseSeekStep(s) } }
                            },
                        )
                    }
                }
                SettingsPage.Exo -> {
                    val exo = vm.exo
                    item { SectionTitle("解码") }
                    item {
                        val decoders = ExoSettings.Decoder.entries.map<ExoSettings.Decoder, @Composable () -> Unit> { d ->
                            { Option(d.label, d == exo.decoder) { vm.changeExo(exo.copy(decoder = d)) } }
                        }
                        Group(decoders + listOf { Toggle("隧道播放", exo.tunneling) { vm.changeExo(exo.copy(tunneling = it)) } })
                    }
                    item { SectionTitle("起播缓冲") }
                    item {
                        Group(
                            ExoSettings.START_BUFFERS.map { ms ->
                                { Option(seconds(ms), ms == exo.startBufferMs) { vm.changeExo(exo.copy(startBufferMs = ms)) } }
                            },
                        )
                    }
                    item { SectionTitle("预读上限") }
                    item {
                        Group(
                            ExoSettings.MAX_BUFFERS.map { ms ->
                                { Option(seconds(ms), ms == exo.maxBufferMs) { vm.changeExo(exo.copy(maxBufferMs = ms)) } }
                            },
                        )
                    }
                    item { SectionTitle("音频") }
                    item {
                        Group(
                            listOf(
                                { Toggle("音频直通", exo.passthrough) { vm.changeExo(exo.copy(passthrough = it)) } },
                                { Toggle("高精度输出", exo.floatOutput) { vm.changeExo(exo.copy(floatOutput = it)) } },
                            ),
                        )
                    }
                }
                SettingsPage.Subtitles -> {
                    item { SectionTitle("自动开启") }
                    item {
                        Group(
                            PlayerPrefs.LANGUAGES.map { (code, label) ->
                                { Option(label, code == vm.subtitleLanguage) { vm.chooseSubtitleLanguage(code) } }
                            },
                        )
                    }
                    item { SectionTitle("样式") }
                    item { Card { SubtitleStyleControls(vm.subtitleStyle, vm::styleSubtitles) } }
                }
                SettingsPage.Danmaku -> item { Card { DanmakuControls(vm.danmaku, vm::changeDanmaku) } }
                SettingsPage.Cache -> item {
                    Group(
                        listOf {
                            Setting("清除图片缓存", enabled = vm.cacheBytes > 0, onClick = vm::clearCache) {
                                Value(Formatter.formatShortFileSize(context, vm.cacheBytes))
                            }
                        },
                    )
                }
                SettingsPage.About -> item {
                    val uri = LocalUriHandler.current
                    Group(
                        listOf(
                            { Setting("版本") { Value(BuildConfig.VERSION_NAME) } },
                            { Setting("源代码", onClick = { uri.openUri(SOURCE_URL) }) },
                            { Setting("开源许可", enabled = false) },
                        ),
                    )
                }
            }
        }
    }
}

/** Reads and saves the player's settings; the player picks them up when it next opens. */
class SettingsViewModel(context: Context, private val signedIn: SignedInScope) : ViewModel() {
    private val prefs = PlayerPrefs.of(context)

    var fit by mutableStateOf(PlayerPrefs.fit(prefs))
        private set
    var seekStep by mutableIntStateOf(PlayerPrefs.seekStepSeconds(prefs))
        private set
    var subtitleLanguage by mutableStateOf(PlayerPrefs.subtitleLanguage(prefs))
        private set
    var subtitleStyle by mutableStateOf(PlayerPrefs.subtitleStyle(prefs))
        private set
    var danmaku by mutableStateOf(DanmakuSettings.read(prefs))
        private set
    var exo by mutableStateOf(ExoSettings.read(prefs))
        private set
    var cacheBytes by mutableLongStateOf(0L)
        private set

    fun refresh() {
        fit = PlayerPrefs.fit(prefs)
        seekStep = PlayerPrefs.seekStepSeconds(prefs)
        subtitleLanguage = PlayerPrefs.subtitleLanguage(prefs)
        subtitleStyle = PlayerPrefs.subtitleStyle(prefs)
        danmaku = DanmakuSettings.read(prefs)
        exo = ExoSettings.read(prefs)
        measureCache()
    }

    fun chooseFit(mode: FitMode) {
        PlayerPrefs.setFit(prefs, mode)
        fit = mode
    }

    fun chooseSeekStep(seconds: Int) {
        PlayerPrefs.setSeekStepSeconds(prefs, seconds)
        seekStep = seconds
    }

    fun chooseSubtitleLanguage(code: String) {
        PlayerPrefs.setSubtitleLanguage(prefs, code)
        subtitleLanguage = code
    }

    fun styleSubtitles(style: SubtitleStyle) {
        subtitleStyle = PlayerPrefs.setSubtitleStyle(prefs, style)
    }

    fun changeDanmaku(settings: DanmakuSettings) {
        danmaku = settings.normalized()
        danmaku.save(prefs)
    }

    fun changeExo(settings: ExoSettings) {
        settings.save(prefs)
        exo = settings
    }

    fun clearCache() {
        signedIn.images.memoryCache?.clear()
        viewModelScope.launch {
            withContext(Dispatchers.IO) { signedIn.images.diskCache?.clear() }
            measureCache()
        }
    }

    private fun measureCache() {
        viewModelScope.launch {
            cacheBytes = withContext(Dispatchers.IO) { signedIn.images.diskCache?.size ?: 0L }
        }
    }
}

private fun seconds(ms: Int): String = when {
    ms % 60_000 == 0 -> "${ms / 60_000} 分钟"
    ms % 1_000 == 0 -> "${ms / 1_000} 秒"
    else -> "${ms / 1_000.0} 秒"
}
