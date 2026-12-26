# Meridian 客户端：仓库约定

Meridian 的原生客户端，一个 APK 同时跑手机、平板和电视。服务端在独立的私有仓库 `../Meridian`，客户端只通过它的 REST 接口工作。

## 公开仓库

- 本仓库在 GitHub 公开（`Alumos/meridian-client`，Apache-2.0）。代码、测试和文档只用示例地址（`192.168.1.2:8080`、`nas.example.com`），不写真实内网 IP、账号、令牌，也不写私有 Meridian 仓库的内部实现细节。

## 模块

- `:core:api`：纯 Kotlin（JVM）模块，Ktor 客户端和接口模型，不依赖 Android，以后可以改成 KMP 给 iPhone 用；
- `:app`：Android 应用，Compose + [mochi-compose](https://github.com/feice11/mochi-compose)（液态玻璃组件库，Apache-2.0），Android 12 以上用系统动态取色。不用 Material 3，也不要再引入。

## 构建环境（Mac 原生）

宿主机只用 `mise`。JDK、Android SDK、Gradle 缓存和模拟器全部放在 `~/.cache/meridian-client`，路径由 `mise.toml` 的 `[env]` 指定，不碰 `~/.android`、`~/.gradle`。

- 首次：`mise install`（Temurin 17），再 `mise run setup-sdk`（下载并校验 cmdline-tools，安装 platform-tools、android-36、android-37.1、build-tools 36.0.0）；
- 构建：`mise run apk`，产物在 `app/build/outputs/apk/release/`，按 ABI 拆成 `arm64-v8a`、`armeabi-v7a` 和 `universal` 三个包；
- mpv 内核：`mise run libmpv` 从官方源码编译 libmpv（首次会下载 NDK，每个 ABI 约 1 分半），产物在 `~/.cache/meridian-client/libmpv/jniLibs`，由 `app/build.gradle.kts` 打进包里。没跑过也能构建，只是应用里没有 mpv；容器构建目前就是这样；
- 安装包是 `release` 构建：R8 优化但不混淆，仍用 debug 密钥签名，才能覆盖安装以前的版本。Compose 在可调试的包里慢几倍，流畅度只能用 `release` 判断；`assembleDebug` 只用于调试。`proguard-rules.pro` 保留了 mpv 的 JNI 入口，改动 `native/mpv_jni.c` 查找的名字时要同步；
- `app/src/main/baseline-prof.txt` 让系统提前编译应用和 mochi 的代码，否则第一次打开页面会掉帧。侧载安装时要等系统空闲后才会编译；
- 检查：`mise run check`（单元测试 + Lint，Lint 必须零问题）；
- 模拟器：`android --no-metrics emulator create medium_phone` 建机，`android --no-metrics emulator start medium_phone` 启动，`adb install -r` 安装；AVD 放在 `ANDROID_AVD_HOME`；
- 卸载：`rm -rf ~/.cache/meridian-client`，再 `mise uninstall java@temurin-17`。

新版 cmdline-tools 用 `android sdk install` 取代了 `sdkmanager`，不再需要 `--licenses`；调用时都加 `--no-metrics`，不回传使用数据。

## 容器构建

`mise run build-image` 构建 `docker/android-build.Dockerfile`（`linux/amd64`：Linux 版 aapt2 只有 x86_64），`mise run docker-apk` 在容器里跑 Gradle，缓存在 Docker 卷 `meridian-client-gradle`。用于不想在本机装 SDK 的场合。

## GitHub Actions

`.github/workflows/build.yml` 在推送到 `main`、提交 PR 或手动触发时运行：编译 libmpv（按脚本、补丁和 `native/` 的内容缓存），跑单元测试和 Lint，打三个优化过的安装包并作为构建产物上传。Action 固定到提交号，升级时连同后面的版本注释一起改。推送到 `main` 或 `v*` 标签时，构建通过后自动发 Release。签名用仓库 secret `DEBUG_KEYSTORE`（debug.keystore 的 base64）；没有它时每次都是新签名，装之前要先卸载旧包。

每次构建用工作流的运行编号作为 `versionCode`，`versionName` 与发布标签相同（`build-N` 或 `v*`）；本机构建固定是 1 和 `dev`。发布时除三个安装包外还附带 `latest.json`（版本号、各安装包的文件名、大小和 SHA-256），应用靠它检测更新，格式见 `update/Release.kt`，改动时两边要一起改，并保证旧版应用仍能读。

## 版本约束

- Compose 1.13 和 Coil 3.7 要求 compileSdk 37.1，写法是 `compileSdk { version = release(37) { minorApiLevel = 1 } }`；
- AGP 9 自带 Kotlin 支持，不要再加 `org.jetbrains.kotlin.android` 插件；
- 版本统一写在 `gradle/libs.versions.toml`，升级前先查官方发布说明；
- targetSdk 37 起，Android 17 设备默认拦截局域网连接（TCP 直接超时），所以清单声明了 `ACCESS_LOCAL_NETWORK`，`MainActivity` 冷启动时申请。不能删，也不能把 targetSdk 降回 36 来绕过。

## 接口约定

- 登录 `POST /api/v1/auth/login` 只把令牌放在 `meridian_session` Cookie 里。客户端从 `Set-Cookie` 取出令牌，之后用 `Authorization: Bearer` 发送；
- 令牌存在 DataStore，`data_extraction_rules.xml` 排除了云备份和设备迁移；
- 成功响应是 `{data, request_id}`，错误是 problem+json，统一转成 `MeridianException`；
- 图片走 `/api/v1/images/{sha256}?w=`，Coil 复用同一个 Ktor 客户端，自动带上令牌。

## 应用内更新（`update/`）

- 启动时最多 12 小时查一次，「关于」页可以手动查。镜像 `gh-proxy.com` 和 GitHub 直连同时查，取版本号大的，避免镜像缓存了旧清单；下载先走镜像，失败再走直连。本机构建（`versionCode` 为 1）不自动检查。
- 镜像是第三方，所以下载后先核对 SHA-256，再核对包名、签名和版本号，全部通过才交给系统安装器。这几步不要省略。下载地址由应用自己拼，不采用清单里的地址。
- 更新请求用单独的 HTTP 客户端，不带任何令牌。
- 签名密钥一旦更换，已安装的应用就无法更新，只能卸载重装。

## 播放器

有 ExoPlayer（Media3）和 mpv 两个内核，界面和 ViewModel 只认 Media3 的 `Player` 接口。思路可以参考 CineIsle（Apache-2.0），但不引入 GPL 代码（`nextlib`、jellyfin-androidtv、`dev.jdtech.mpv:libmpv` 等）。

- `PlayerActivity` 横屏全屏，旋转时不重建；`PlayerViewModel` 持有当前内核；
- **原画**：每次都先 `POST /playback/{id}/session` 拿签名地址 `/play/{token}/…`（有效期 6 小时）。Meridian 把它 302 到网盘直链；
- **起播**：点播放时就先请求会话（`SignedInScope.openAhead`），播放器 10 秒内打开同一个文件就直接用。接口和播放器共用连接池。`PlayLinks` 记住 `/play` 跳转后的直链 10 分钟，读文件头、索引、续播点和拖动时不用每次都等服务端查链接；直链失效时在同一次请求里重新换。它必须排在加令牌的拦截器前面，这样发给网盘的请求不带令牌。起播缓冲默认 0.5 秒（`start_buffer_ms`，两个内核都用；旧键里的 2500 是以前的默认值，不沿用）；
- **画质**：选档位时调 `POST /playback/{id}/transcode`，从当前位置开始转码，再改播 HLS；切回原始时重新取一次原画地址，并 `DELETE` 掉转码会话。服务端返回 `TRANSCODE_CONFIRM`（不在家）时弹窗确认，确认后带 `confirmed=true` 重发；
- **令牌**：只由 `SignedInScope.playerHttp` 的拦截器附加，而且只发给本服务器的 `/api/` 路径。`/play` 跳转到网盘 CDN 时绝不能带上令牌；
- **超时**：服务端按需生成转码分片，最多等 50 秒，所以播放器的读超时设为 60 秒；
- **出错**：播放出错时重新取地址或重启转码，从原位置续播，每分钟最多 3 次；超过就显示错误和「重试」按钮；
- **进度**：播放中每 10 秒上报一次，暂停和播完时各报一次，退出时带 `stopped=true`（`last_client = "android"`）；
- **Lint**：Media3 的 Compose UI 和 OkHttp 数据源标记为 `UnstableApi`，在 `app/lint.xml` 里统一启用，不在调用处逐个加注解；
- **调试**：debug 版会挂 `EventLogger`，用 `adb logcat -s EventLogger MeridianPlayer` 查看。
- **音轨与字幕**：播原画时，内嵌轨道由播放器读取，服务端对同一批内嵌字幕的副本不再列出；转码时没有内嵌轨道，字幕改由服务端逐步提取（响应带 `X-Subtitle-Pending` 时按 `?at=<秒>` 继续轮询）。同一条字幕在两种情况下的键相同（`e:<序号>`）。会话返回的外挂字幕（服务端统一转成 WebVTT）作为 `SubtitleConfiguration` 挂上去。选择记在 ViewModel 里，按 `s:<id>`/`e:<序号>` 匹配，换集或换画质后重新应用；转码时换音轨要带 `audio_stream_index` 重新转码。
- **转码时的图形字幕**：PGS、VobSub 没有文字，转码时由服务端烧录进画面。会话的 `transcode.burns_subtitles` 为真时，菜单才列出这些轨道，选中后带 `subtitle_stream_index` 重新转码，换一条或关掉也要重新转码。正在烧录的轨道记在 `burned`，这时禁用播放器自己的字幕轨，否则会同时出现两份字幕；它不能调样式、翻译，也不能当副字幕。服务端不支持时弹出提示。
- **字幕渲染**：`ContentFrame` 不画字幕，所以上面叠一层 media3-ui 的 `SubtitleView`。系统没开字幕样式时用白字黑描边、透明底，开了才跟随系统；`setUserDefaultStyle()` 在关闭状态下会给出黑底框。
- **字幕排版**（`CueLayout.arrangeCues`，有单元测试）：
  - 只调整对白，即画面下半部分的行和没有指定位置的行；上半部分的特效字、歌词不动。
  - Media3 的 SSA 解析器忽略 `MarginV`，双语字幕会落在同一个位置。同一位置的几行按字号从大到小错开：最大的一行是主行，其余是副行，分别按「大小」和「副字幕大小」缩放。
  - 平移和堆叠按字符估算行宽（中日文按 1 个字宽，其他字符约 0.58 个字宽），由此算出折行后的高度。左右平移时长句移到贴边就停：SubtitleView 遇到越界的字幕框会把它收窄、折成多行，然后叠到上面的行上。
  - Media3 把 WebVTT 里没有位置的对白标成从底部数的行号（-1、-2……），也要当对白处理，否则外挂字幕调不了大小和位置。
  - 控制栏显示时，底部对白抬到进度条上方（`Frame.raisedAbove`），与用户设的「上下」取较大值；mpv 自己画的字幕用同一个值。
- **音画和字幕同步**：正数是延后，换集沿用，关掉播放器就清零。ExoPlayer 由 `ExoSettings` 里包装的音频输出和字幕渲染器改时间，mpv 用 `audio-delay`、`sub-delay`；副字幕按同样的偏移取行。
- **副字幕**：输入统一是 `TimedLines`（一组带时间的字幕行），客户端以后做 AI 翻译也从这里取原文、往这里放译文。
  - 外挂字幕和服务端的 AI 字幕轨：整份 VTT 下载下来解析。
  - 内封字幕：ExoPlayer 同一时间只能选一条字幕轨，所以用 `TextTap` 包住解封装器工厂，旁听所有内封字幕轨已经解析好的数据（`application/x-media3-cues`，按 `Format.id` 区分），比播放进度最多提前一个缓冲区的长度。不要把它换回直接用 `DefaultExtractorsFactory`。
  - 副字幕放在底部对白的上方；换集后按名称重新匹配。
- **AI 字幕翻译**（`SubtitleTranslation`、`:core:api` 的 `SubtitleTranslator`）：客户端直接请求用户填的 OpenAI 兼容接口，不经过服务端。按播放位置提前翻译一段（默认 3 分钟），当前位置优先；内嵌字幕能提前多少取决于播放器的缓冲。图形字幕没有文字，翻译不了。API Key 加密后存在本机，不写日志。
- **弹幕**（`DanmakuField` 负责排车道，`DanmakuLayer` 负责绘制）：
  - 规则和网页端一致：两分钟一个窗口，剩 20 秒时预取下一个窗口；`busy` 时 30 秒后重试，`unmatched`/`disabled` 时停止请求；拖动后重新铺满屏幕。
  - 整层统一设置透明度，描边和填充都按不透明画。填充那一遍必须显式传 `drawStyle = Fill`：`TextLayoutResult` 会记住上一次的描边设置，不传的话字会变成空心。
  - 只在播放且有弹幕时逐帧重画，其余时候每 250 毫秒看一次，暂停时不要让它满帧运行。
- **画面缩放**：`ContentFrame` 默认用 SurfaceView，`graphicsLayer` 的变换对它无效，所以缩放和平移改成给它一个放大或缩小、带偏移的布局框（`PictureLayout.pictureFrame`，0.5 到 4 倍，缩小后居中）。字幕和弹幕跟着画面的可见区域走。
- **手势**（`PlayerGestures.kt`，归类和落点有单元测试）：横滑调进度（滑满一屏 2 分钟，松手才跳转），左侧竖滑调亮度（只改播放器窗口，退出后恢复），右侧竖滑调音量，双击中间暂停或播放、两侧快退快进，长按临时倍速，双指缩放；画面放大后单指改为平移。所有手势由一个检测器统一处理，不要拆成多个 `pointerInput`，否则滑动会同时触发单击。距屏幕边缘 24dp 内开始的滑动留给系统。开关存在 `gesture_*`，打开播放器时读取。
- **面板**：画质、音轨、字幕、倍速、弹幕、更多（画面和内核）、播放信息、选集都在右侧滑出的面板里选。音轨和字幕各一个面板，不要合并；音轨面板里还有「播放设备」；字幕面板分主字幕、副字幕、样式三页。不要换成底部弹层：横屏下高度不够，还可能把状态栏带出来。面板打开时控制栏收起。选集自己滚动（`LazyColumn`），打开时停在当前集。
- **控制栏**（`PlayerControls.kt`）：从上到下是状态行（时间、网速、片名、电量）、第一排按钮（关闭、画面比例、旋转；画质、画中画、倍速）、进度条上方（播放信息；音轨、字幕、弹幕、更多）、进度条、底部（锁定；上一集、播放、下一集；选集）。没有快进快退按钮，用双击或进度条上的方向键。锁定后手势全部停用，点一下或按返回只会叫出解锁按钮。按钮状态来自 `media3-ui-compose` 的 `remember…State`。进度条是自己画的：点哪跳哪、显示缓冲、支持方向键，拖动时控制栏不会自动隐藏；mochi 的滑块只能相对拖动，不适合这里。播放器始终用深色主题（`MeridianTheme(dark = true)`）。用遥控器操作时必须始终有控件持有焦点，否则按键传不进播放页：`Modifier.takesFocus` 让控制栏的播放键、面板的第一项、出错时的「重试」、控制栏收起时的「跳过片头」或画面本身依次接住焦点。控制栏收起时按任意方向键会叫出控制栏，每次按键都会推迟自动隐藏。
- **画中画**：`PlayerActivity` 是 `singleTask`，新的播放请求走 `onNewIntent`。播放中自动进小窗（Android 12 以上用 `setAutoEnterEnabled`，更早用 `onUserLeaveHint`），小窗的播放控制来自 MediaSession；小窗关闭时 finish。Lint 要求 `setAutoEnterEnabled`/`setSourceRectHint` 直接调用，不能包在变量里。
- **两个内核**（`Kernel.kt`，选择规则有单元测试）：
  - **选择**：自动时默认 ExoPlayer，因为系统解码直接上屏，最省电，HDR 也由屏幕原样显示。这几种情况用 mpv：原盘；杜比视界 Profile 5 而设备没有对应解码器（否则偏绿偏紫）；HDR 片源而屏幕不支持 HDR（由 mpv 映射成 SDR）。设置里可以固定一个，播放器「画面」面板可以临时换。转码画质一律用 ExoPlayer。
  - **互为备份**：`stepIn` 在当前内核放不了时，从当前位置换到另一个，每个文件只换一次。网络类错误（2000 到 2999）先按原内核重试。ExoPlayer 遇到解码类错误时，先把软硬解顺序翻转一次再 `prepare()`（Media3 只在解码器初始化失败时自己换），还不行才换内核。
  - **设置**：键名沿用 `exo_*`。解码方式、音轨语言（`audio_language`）、起播缓冲和预读上限两个内核都用；音频直通、高精度输出、隧道播放只对 ExoPlayer 有效，设置页里单独成组。mpv 也有一组（`mpv_*`）：渲染画质、HDR 映射、去色带、去隔行；去隔行要把解码后的画面拷回内存（`mediacodec-copy`）。默认硬解优先。
- **换源**：一律走 `changeSource`，新的会取消旧的。设置新片源前必须先 `player.stop()`，否则 ExoPlayer 会跨分辨率复用解码器，新旧画面交替，看起来一直在闪。
- **mpv 的接法**（`mpv/`、`native/mpv_jni.c`）：
  - `MpvPlayer` 把 mpv 包成 `SimpleBasePlayer`。取流不走 FFmpeg 的网络（编译时已关闭），由 `MpvSources` 用应用自己的数据源提供，所以令牌规则对两个内核一样；
  - 事件按 mpv 的播放项编号认文件，不要改回比对地址：文件失败得太快时地址已经读不到，错误会丢；
  - 画面的绑定和释放在单独的线程上做，主线程最多等 2 秒。主线程上不要同步调用 `MpvLib.get`/`set`；
  - 文字字幕交给应用画（和 ExoPlayer 共用样式），没开翻译时 ASS 特效字幕由 mpv 画，图形字幕总是由 mpv 画。裁切或放大时画面底边在屏幕外，`Frame.hiddenBelow` 算出的比例会加到 `sub-pos` 上，否则字幕会被切掉；
  - `scripts/patches/ffmpeg-stuck-mediacodec.patch`：FFmpeg 在硬件解码器卡死时会无限等待，补丁加了 3 秒时限，mpv 随后自己改用软解。
- **libmpv 的许可**：mpv 以 `-Dgpl=false` 编译，FFmpeg 不开 GPL 和 nonfree（脚本会检查），合起来是 LGPL-2.1。升级或增加库时要同步 `Licenses.kt` 和 `assets/licenses/`。
- **原盘**（`disc/`，有单元测试）：服务端给的播放地址以 `.iso` 结尾时，客户端自己读 UDF（含蓝光的元数据分区），从 MPLS 里挑主影片，多段拼成一部；DVD 取最大的一组 VOB。轨道语言写在播放列表里，按 PID 对应。有版权加密的盘会直接提示。`BDMV`/`VIDEO_TS` 文件夹形式服务端不入库，所以放不了；ISO 也不能转码。Media3 会把蓝光 LPCM 音轨（类型 0x80）当成 MPEG-2 视频而打不开，这时会退回 mpv。
- **偏好**：都存在 SharedPreferences `player` 里，读写放在 `PlayerPrefs`、`PlayerOptions`（续播、自动下一集、跳过片头片尾、画中画、快进快退步长、控制栏）和各自的设置类：画面模式、自动开启的字幕语言（`subtitle_language`）、字幕样式（`subtitle_*`）、弹幕设置（`danmaku_*`）。步长和字幕语言在打开播放器时读取。字幕样式和弹幕的调节控件（`SettingControls.kt`）由播放器面板和设置页共用，不要各写一份；滑块是自己画的：点哪跳哪，只响应横向拖动。mochi 的滑块点按没反应，竖着滑面板时还会误改数值，不要换回去。滑块要带 `keySteps`，电视遥控器才能调。

**模拟器的限制**：mpv 的硬解在模拟器上一定卡死（几秒后自动改软解），要测 mpv 就把解码方式设成软解。模拟器的硬件 H.264 解码器（`c2.goldfish.h264.decoder`）经常不出首帧，或把画面画到错误的位置；换成软件解码器，屏幕也不刷新（只丢了几帧、位置照常推进，屏幕截图却一直是同一帧）。所以模拟器只能用来验证网络、续播、切换画质和界面，画面效果必须在真机上确认。

## 界面

界面重在布局本身，不加多余的辅助标签和说明文字。

- **图标**：标志是折带 M，矢量图 `ic_mark.xml`，按服务端网页的品牌图（只有 192 像素）描出来的，启动图标和电视横幅共用。`ic_mark_mono.xml` 给系统的主题图标用，那里只看透明度，所以用透明度区分折面，各面不能重叠。底色是 `launcher_background`。

- **导航**：登录后有首页、片库、发现、搜索、我的五个标签（`MeridianRoot`）。窗口宽度达到 medium（横屏手机、平板）时用侧栏，否则用底栏。每个标签用 `rememberDecoratedNavEntries` 维护自己的返回栈，切走后保留滚动位置和 ViewModel；显示时是「首页根部 + 当前标签的栈」，所以在其他标签的根部按返回会回到首页。再点一次当前标签会退回该标签的根部。详情、设置等页面压进当前标签的栈。
- **转场**（`MeridianRoot`）：切换标签、进入和返回都是 0.2 秒的淡入淡出，没有位移，手势返回也一样。不要去掉 `predictivePopTransitionSpec`：Navigation 3 的默认效果会缩小页面。压进栈的页面底色必须不透明，包括加载状态。
- **底栏和侧栏**：窗口宽度不到 600dp 时是居中的玻璃底栏（`MochiTabBar`，宽度由项目数决定，不铺满屏幕），否则是左侧悬浮的玻璃侧栏。两者都浮在内容上，共用同一个 `NavDisplay`，所以旋转屏幕会保留页面和滚动位置。占用的空间通过 `LocalBottomBar`、`LocalSideBar` 下发，页面用 `Page` 或 `pagePadding` 留白；图片可以铺到栏的下面。
- **液态玻璃**：
  - 玻璃层必须是内容的兄弟节点，画在 `mochiBackdropSource` 之后；菜单、弹窗、弹层从 `MeridianRoot` 最外层的 `MochiNavHost` 取背景。页面正文里的按钮不用玻璃，用半透明底色（`veiledButton()`）。
  - `Theme.kt` 关掉了玻璃的 `adaptive` 并加了一层淡淡的页面底色。打开它，浅色页面的底栏会因为背后是深色海报而变黑。
  - 播放画面是 SurfaceView，玻璃采不到它的像素，所以播放器的按钮和面板用半透明纯色。
  - 电视和低内存设备在 `MeridianApp` 里降低效果等级。
- **下滑时的顶部**：标题栏和下面固定的控件整块用页面底色盖住，最下面 20dp 渐变淡出（`Modifier.scrollEdge`），没有分割线。不要换回 mochi 标题栏的半透明背景：封面会透上来，和时间、标题叠在一起。首页和详情页滚过主视觉后也用它。
- **字号**：统一在 `Theme.kt` 的 `Type` 里定，与 mochi 自带部件用的那套（17/15/13，字距 0）对齐，页面里不要单独写字号。同级的标题用同一个样式，页内章节标题都是 `titleLarge`。
- **选择控件**：并排的选项用 `Chip`，下拉用 `TextMenu`（文字加细箭头，和 `Chip` 放在一排时传 `veiled = true`），不要直接用 `MochiChip` 或填色的大按钮。箭头、关闭这类图标都画成圆头线条，不用实心三角。
- **共用部件**：页面骨架 `Page`、`Segments`、`BarMenu`、`Chip`、`TextMenu`、`Icon` 在 `ui/common/Page.kt`，弹层 `Sheet`、提示 `Notice`、输入框 `Field` 在 `ui/common/Overlays.kt`。MochiButton 自带 8dp 间距，图标和文字之间不要再加 `Spacer`。
- **点击**：可点的卡片和行用 `Modifier.tappable(shape)`（按压光感，遥控器选中时有焦点框），不要直接用 `clickable`，Lint 会报。
- **流畅度**：`MainActivity` 冷启动时申请同分辨率下最高的刷新率。随滚动或翻页变化的颜色和透明度只在绘制阶段读取（`drawBehind`、`graphicsLayer {}`），不要在组合里读，否则整页每帧重组。
- **首页**：顶部是铺满的主视觉，取自 `hero_items`，竖屏用海报，宽屏用背景图，每 6 秒自动翻页，滚出屏幕时暂停。整页底色取自当前海报（Palette 取色，压低饱和度，深色和浅色主题分别固定明度），翻页时渐变过渡。主视觉滚走后，状态栏下补一层底色，避免时间压在内容上。下面依次是继续观看、接下来、媒体库卡片、最近添加、收藏和各媒体库的货架。媒体库卡片是 16:9，优先显示服务端的媒体库封面（`/libraries/{id}/cover`，可能是 GIF 动图，上面已经画了库名）；没有封面（404）时显示库名、作品数和三张扇形海报。卡片底色用文字色的半透明叠层，以便随页面着色。点媒体库卡片或货架标题会进入该库的作品列表。
- **片名 Logo**（`ui/common/TitleArt.kt`）：首页主视觉和详情页优先显示 `metadata_json.logo_sha` 指向的艺术字，没有或加载失败时显示文字片名。几乎只有一种灰度的 Logo（纯白、纯黑）会染成文字色，否则白字在浅色主题的浅底上看不见；带颜色或带描边的保持原样。
- **收藏**：首页右上角的心形按钮和「收藏」一排的标题都进入 `FavoritesScreen`（`cinema/items?favorites=true`）。回到这一页时用 `Pager.refresh()` 重新读第一页，旧列表留到新结果返回。
- **片库**：标签根部是媒体库封面的 16:9 网格（手机两列，平板更多）（`LibrariesScreen`），点进去是作品列表（`BrowseRoute`，右上角按钮打开全部作品；作品列表右上角的菜单切换媒体库和排序）。分段控件分全部、电影、剧集、动画、合集。作品和合集都用 `ui/common` 的 `Pager` 分页（每页 60），滚到离末尾 12 个时加载下一页；换筛选时旧请求的结果会被丢弃。两页之间服务端有更新时，同一部作品会出现在前后两页，所以 `PagedGrid` 显示前按 key 去重，否则会闪退；去重不要挪进 `Pager`，偏移量按没去重的条数算。
- **继续观看**：首页那一排用 `cinema/home`，服务端固定最多 12 条；完整列表（`ContinueScreen`）改用服务端的 Emby 兼容接口，同一个令牌，条数由客户端指定。详情页的类似作品也来自 Emby 兼容接口。
- **发现**（`ui/discover/`）：片单、订阅、日历、求片四栏；从作品进入资源列表后可以秒传入库、下载入库或打开分享。积分上限在订阅栏的标题栏右侧。
  - **分享链接**：管理员在搜索框粘贴的链接不当片名搜索，搜索框下面列出能打开它的网盘。哪个网盘认哪些域名由 `ShareDrive.kt` 从服务端读取（115 固定，其他网盘由插件声明），不要在客户端写死新的网盘。
  - **入库**：「直接入库」不占网盘空间，只有 115 且启用了分享直链插件时才有；「转存入库」先存到该网盘的待整理目录，没有设置时说明原因。什么都不勾选就是整个目录。
  - 站外图片用不带令牌的 `outsideImages` 加载，不要换成默认的图片加载器。
- **搜索**：输入停顿 300 毫秒后同时查作品（`cinema/items?q=`，服务端按匹配度排序）和合集。合集通常比作品晚返回，插到顶部时网格要回到顶部，否则合集行会被顶出屏幕。
- **图片缓存**：Coil 按服务端的 `Cache-Control` 和 ETag 缓存（`CacheControlCacheStrategy`）。海报一年内不变，媒体库封面 5 分钟后回服务端确认，换了封面能及时更新。Coil 3 默认不看缓存头，不要去掉这个设置。动图解码在 Android 9 以上用 `AnimatedImageDecoder`，更早的系统用 `GifDecoder`。
- **海报**：`PosterTile` 右上角显示未看集数，右下角显示一个评分（TMDB，没有时用 IMDb，见 `ItemCard.rating`，首页主视觉相同），网格按 112dp 自适应列数。
- **详情**：和首页一样铺满主视觉（竖屏海报，宽屏背景图），整页按这张图取色（取色函数在 `ui/common/Tint.kt`，首页和详情页共用）。左上角返回、右上角「⋯」都是半透明圆钮，按钮行按安全区留边，避开横屏的摄像头挖孔；滚过主视觉后，状态栏和按钮行下面补一层底色。宽屏时主视觉高度不超过屏幕的 70%，横屏手机上也能看到片名。片名下面依次是各家评分和分级、播放按钮对应文件的信息（时长、播出日期或年份、分辨率、动态范围、帧率、大小）、类型、播放按钮、已看和收藏、简介（剧集开头标出对应哪一集）。
  - **评分**：依次是 IMDb、烂番茄、TMDB，没有的不显示。IMDb 和 TMDB 在作品记录里；烂番茄走 `GET /cinema/items/{id}/ratings`，服务端可能要现查几秒，所以单独请求，失败或旧服务端没有这个接口时不提示。标识是自己画的（`SiteMark`、`ic_tomato.xml`），不要换成各站的官方 logo，我们没有授权。
  - **剧集**：季下拉、跳到首集和末集，超过 10 集时按每 10 集分段（超过 100 集时每 50 集），高亮跟着横向滚动走，换季后重新计算；横向卡片一开始就停在播放按钮对应的那一集，并给它加框。点单集不播放，也不弹层，而是就地选中（`DetailViewModel.chosen`）：框移到这一集，页面上方的文件信息、简介、播放按钮、音轨选择和底部的媒体信息都换成它的；上方已经滚出屏幕时滚回来。播放返回后保留选择，除非这一集刚好看完，那时换成接下来该看的一集。长按可以标记已看或未看。
  - **操作**：收藏先改界面，服务端拒绝就改回来；已看对电影只标主文件，对剧集标整部（`POST /playback/{id}/played` 不带 `media_file_id`）。电影属于合集（`metadata_json.collection`）时列出库里同系列的其他作品。超级管理员（`/auth/me` 的 `role` 为 `super_admin`）的「⋯」里有片头片尾，按全剧或单季保存跳过规则，全部填 0 就是删除。
  - **音轨和字幕**：已看、收藏旁边有两个按钮，不要合并：耳机管声音，选择播放按钮对应文件的音轨，以及系统的播放设备；字幕按钮选内封字幕（自动、关闭或某一条），文件带内封字幕时才出现。播放设备（`ui/common/AudioOutput.kt`）只显示当前设备并打开系统自己的切换窗口，各 Android 版本的打开方式不同，都不行时打开蓝牙设置；电视上不显示。外挂字幕要等建立播放会话后才知道，所以只能在播放器里选，不能为了列字幕而提前创建会话。选择以 `TrackPick` 通过 Intent 交给 `PlayerActivity`，播放器在新片源开始前写入 `wantedAudio`/`wantedText`，「关闭」直接禁用字幕轨，换集时沿用。音轨按 `streamIndex` 排序后的序号，对应 ExoPlayer 的第几条音轨；内封字幕的序号从 1 开始，对应播放器里的 `e:N`。
  - **演职人员**：详情接口的演员没有编号，所以另取 Emby 兼容接口的 `People`（含导演、编剧），取到后替换，取不到就只显示、不能点。点人物进入 `PersonScreen`，按 `PersonIds` 列出库里的相关作品，新的在前。
  - **媒体信息**：页面底部按视频、音频、字幕列出播放按钮对应文件的轨道，每张卡片最多 6 条，多出的只显示数量。三张卡片等高，以内容最多的一张为准。
  - **轨道名称**：`MediaStream.label` 是「语言或标题 · 编码 · 声道」，编码用常见叫法（SRT、PGS、E-AC3、TrueHD）。很多文件把发布名写进轨道标题，这种像文件名的标题会被忽略。
  - **日期**：服务端的 `time::Date` 序列化成 `[年, 一年中的第几天]`（例如 `air_date`），不是字符串，用 `readDate` 解析。
- **我的**：只放账号卡片和分类入口，每个入口是彩色图标加标题，具体设置放在二级页（`SettingsPage`）。还没做的功能以置灰的入口占位，不加「敬请期待」之类的文字。退出登录时先清掉本地令牌，再调 `POST /auth/logout` 吊销服务端令牌；会话过期（401）只清本地。电视端要支持方向键焦点，入口用 `LEANBACK_LAUNCHER`，横幅是 `res/drawable/tv_banner.xml`。
