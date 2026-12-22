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
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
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
import app.meridian.client.api.SubtitleTranslator
import app.meridian.client.api.TranslationException
import app.meridian.client.container
import app.meridian.client.ui.player.AiSettings
import app.meridian.client.ui.player.ApiKey
import app.meridian.client.ui.player.DanmakuControls
import app.meridian.client.ui.player.DanmakuSettings
import app.meridian.client.ui.player.ExoSettings
import app.meridian.client.ui.player.FitMode
import app.meridian.client.ui.player.GestureSettings
import app.meridian.client.ui.player.PlayerOptions
import app.meridian.client.ui.player.Kernel
import app.meridian.client.ui.player.PlayerPrefs
import app.meridian.client.ui.player.SubtitleStyle
import app.meridian.client.ui.player.SubtitleStyleControls
import app.meridian.client.ui.player.speedLabel
import app.meridian.client.ui.theme.AppLook
import app.meridian.client.ui.theme.ThemeMode
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val SOURCE_URL = "https://github.com/Alumos/meridian-client"

@Composable
fun SettingsScreen(signedIn: SignedInScope, page: SettingsPage, onOpen: (SettingsPage) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val vm = viewModel { SettingsViewModel(context.applicationContext, signedIn) }
    // The player may have changed the same settings, and images keep filling the cache.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refresh() }
    var license by rememberSaveable { mutableStateOf<String?>(null) }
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
                SettingsPage.App -> item {
                    val look = context.container.look
                    Group(
                        listOfNotNull(
                            { Choice("外观", ThemeMode.entries.map { it to it.label }, look.theme, onPick = look::chooseTheme) },
                            if (AppLook.hasDynamicColor) {
                                { Toggle("跟随壁纸配色", look.dynamicColor, look::useDynamicColor) }
                            } else {
                                null
                            },
                        ),
                    )
                }
                SettingsPage.Ai -> aiSettings(vm)
                SettingsPage.Playback -> {
                    val options = vm.options
                    item {
                        Group(
                            listOf(
                                { Toggle("继续上次的进度", options.resume) { vm.changeOptions(options.copy(resume = it)) } },
                                { Toggle("自动播放下一集", options.autoNext) { vm.changeOptions(options.copy(autoNext = it)) } },
                                { Toggle("自动跳过片头", options.skipIntro) { vm.changeOptions(options.copy(skipIntro = it)) } },
                                { Toggle("自动跳过片尾", options.skipCredits) { vm.changeOptions(options.copy(skipCredits = it)) } },
                            ),
                        )
                    }
                    item { SectionTitle("离开播放器") }
                    item {
                        Group(
                            listOf(
                                { Toggle("自动画中画", options.autoPip) { vm.changeOptions(options.copy(autoPip = it)) } },
                                { Toggle("回来后接着播放", options.playOnReturn) { vm.changeOptions(options.copy(playOnReturn = it)) } },
                            ),
                        )
                    }
                    item { SectionTitle("进度") }
                    item {
                        val steps = PlayerOptions.STEPS.map { it to "$it 秒" }
                        Group(
                            listOf(
                                { Choice("快退", steps, options.rewindSeconds) { vm.changeOptions(options.copy(rewindSeconds = it)) } },
                                { Choice("快进", steps, options.forwardSeconds) { vm.changeOptions(options.copy(forwardSeconds = it)) } },
                                { Toggle("精准定位", options.exactSeek) { vm.changeOptions(options.copy(exactSeek = it)) } },
                            ),
                        )
                    }
                }
                SettingsPage.Interface -> item {
                    val options = vm.options
                    Group(
                        listOf(
                            { Choice("画面比例", FitMode.entries.map { it to it.label }, vm.fit, onPick = vm::chooseFit) },
                            {
                                Choice("屏幕方向", listOf(false to "横屏", true to "跟随手机"), options.rotate) {
                                    vm.changeOptions(options.copy(rotate = it))
                                }
                            },
                            {
                                Choice(
                                    "自动隐藏控制栏",
                                    PlayerOptions.HIDE_AFTER.map { it to if (it == 0) "不隐藏" else "$it 秒" },
                                    options.hideSeconds,
                                ) { vm.changeOptions(options.copy(hideSeconds = it)) }
                            },
                            {
                                Choice("进度条时间", listOf(false to "总时长", true to "剩余时间"), options.showRemaining) {
                                    vm.changeOptions(options.copy(showRemaining = it))
                                }
                            },
                        ),
                    )
                }
                SettingsPage.Gestures -> {
                    val gestures = vm.gestures
                    item { SectionTitle("滑动") }
                    item {
                        Group(
                            listOf(
                                { Toggle("左右滑动调进度", gestures.seek) { vm.changeGestures(gestures.copy(seek = it)) } },
                                { Toggle("左侧上下滑动调亮度", gestures.brightness) { vm.changeGestures(gestures.copy(brightness = it)) } },
                                { Toggle("右侧上下滑动调音量", gestures.volume) { vm.changeGestures(gestures.copy(volume = it)) } },
                            ),
                        )
                    }
                    item { SectionTitle("点按") }
                    item {
                        val speeds = GestureSettings.HOLD_SPEEDS.map { it to if (it == 0f) "关闭" else speedLabel(it) }
                        Group(
                            listOf(
                                { Toggle("双击两侧快退快进", gestures.doubleTapSeek) { vm.changeGestures(gestures.copy(doubleTapSeek = it)) } },
                                { Choice("长按倍速", speeds, gestures.holdSpeed) { vm.changeGestures(gestures.copy(holdSpeed = it)) } },
                                { Toggle("震动反馈", gestures.haptics) { vm.changeGestures(gestures.copy(haptics = it)) } },
                            ),
                        )
                    }
                }
                SettingsPage.Kernel -> {
                    val exo = vm.exo
                    item {
                        Group(
                            listOf(
                                {
                                    val kernels = listOf<Pair<Kernel?, String>>(null to "自动") + Kernel.entries.map { it to it.label }
                                    Choice("首选内核", kernels, vm.kernel, closed = Kernel.entries.filterNot(Kernel::has).toSet(), onPick = vm::chooseKernel)
                                },
                                {
                                    Choice("解码方式", ExoSettings.Decoder.entries.map { it to it.label }, exo.decoder) {
                                        vm.changeExo(exo.copy(decoder = it))
                                    }
                                },
                                {
                                    Choice("预读上限", ExoSettings.MAX_BUFFERS.map { it to seconds(it) }, exo.maxBufferMs) {
                                        vm.changeExo(exo.copy(maxBufferMs = it))
                                    }
                                },
                            ),
                        )
                    }
                    item { SectionTitle(Kernel.Exo.label) }
                    item {
                        Group(
                            listOf(
                                {
                                    Choice("起播缓冲", ExoSettings.START_BUFFERS.map { it to seconds(it) }, exo.startBufferMs) {
                                        vm.changeExo(exo.copy(startBufferMs = it))
                                    }
                                },
                                { Toggle("音频直通", exo.passthrough) { vm.changeExo(exo.copy(passthrough = it)) } },
                                { Toggle("高精度输出", exo.floatOutput) { vm.changeExo(exo.copy(floatOutput = it)) } },
                                { Toggle("隧道播放", exo.tunneling) { vm.changeExo(exo.copy(tunneling = it)) } },
                            ),
                        )
                    }
                }
                SettingsPage.Subtitles -> {
                    item {
                        Group(listOf { Choice("自动开启", PlayerPrefs.LANGUAGES, vm.subtitleLanguage, onPick = vm::chooseSubtitleLanguage) })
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
                            { Setting("开源许可", onClick = { onOpen(SettingsPage.Licenses) }) },
                        ),
                    )
                }
                SettingsPage.Licenses -> licenses(license) { license = it }
            }
        }
    }
}

/** Reads and saves the player's settings; the player picks them up when it next opens. */
class SettingsViewModel(context: Context, private val signedIn: SignedInScope) : ViewModel() {
    private val prefs = PlayerPrefs.of(context)

    var fit by mutableStateOf(PlayerPrefs.fit(prefs))
        private set
    var options by mutableStateOf(PlayerOptions.read(prefs))
        private set
    var subtitleLanguage by mutableStateOf(PlayerPrefs.subtitleLanguage(prefs))
        private set
    var subtitleStyle by mutableStateOf(PlayerPrefs.subtitleStyle(prefs))
        private set
    var danmaku by mutableStateOf(DanmakuSettings.read(prefs))
        private set
    var kernel by mutableStateOf(Kernel.preferred(prefs))
        private set
    var exo by mutableStateOf(ExoSettings.read(prefs))
        private set
    var gestures by mutableStateOf(GestureSettings.read(prefs))
        private set
    var cacheBytes by mutableLongStateOf(0L)
        private set

    fun refresh() {
        fit = PlayerPrefs.fit(prefs)
        options = PlayerOptions.read(prefs)
        subtitleLanguage = PlayerPrefs.subtitleLanguage(prefs)
        subtitleStyle = PlayerPrefs.subtitleStyle(prefs)
        danmaku = DanmakuSettings.read(prefs)
        exo = ExoSettings.read(prefs)
        gestures = GestureSettings.read(prefs)
        measureCache()
    }

    fun chooseFit(mode: FitMode) {
        PlayerPrefs.setFit(prefs, mode)
        fit = mode
    }

    fun changeOptions(value: PlayerOptions) {
        value.save(prefs)
        options = value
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

    fun chooseKernel(choice: Kernel?) {
        kernel = choice
        Kernel.prefer(prefs, choice)
    }

    fun changeExo(settings: ExoSettings) {
        settings.save(prefs)
        exo = settings
    }

    fun changeGestures(settings: GestureSettings) {
        settings.save(prefs)
        gestures = settings
    }

    var ai by mutableStateOf(AiSettings.read(prefs))
        private set
    var apiKey by mutableStateOf("")
        private set

    /** What the service offers, once asked. */
    var models by mutableStateOf<List<String>>(emptyList())
        private set

    /** How the last request to the service went. */
    var aiResult by mutableStateOf<String?>(null)
        private set
    var aiBusy by mutableStateOf(false)
        private set

    init {
        viewModelScope.launch { apiKey = withContext(Dispatchers.IO) { ApiKey.read(prefs) } }
    }

    fun changeAi(settings: AiSettings) {
        settings.save(prefs)
        if (settings.baseUrl != ai.baseUrl) models = emptyList()
        ai = settings
        aiResult = null
    }

    fun changeApiKey(key: String) {
        apiKey = key.trim()
        ApiKey.save(prefs, apiKey)
        aiResult = null
    }

    fun loadModels() = ask {
        models = it.models()
        if (models.isEmpty()) "这个服务没有返回模型列表" else null
    }

    fun testAi() = ask { it.translate(listOf("Hello, world."), ai.language, "").first() }

    private fun ask(block: suspend (SubtitleTranslator) -> String?) {
        if (aiBusy) return
        aiBusy = true
        aiResult = null
        viewModelScope.launch {
            try {
                aiResult = SubtitleTranslator(OkHttp.create(), ai.baseUrl, apiKey, ai.model).use { block(it) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                aiResult = (e as? TranslationException)?.message ?: "连不上模型服务"
            } finally {
                aiBusy = false
            }
        }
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
