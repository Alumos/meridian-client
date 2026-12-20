# CONTINUITY — meridian-client

[PLANS]
- 2026-12-19T10:30Z [USER] 第一版「能看能切画质」，分切片推进：
  - 1a 骨架、登录、首页（完成，真实登录验收通过）；
  - 1b 详情和剧集、Media3 原画播放、调用 `/playback/{id}/transcode` 切换画质、进度上报与续播、CDN 拒绝时重新取链接（完成，画面效果待真机验收）；
  - 1c 电视界面（Compose for TV、方向键焦点）；
  - v2 libmpv、弹幕（字幕、跳过片头片尾、多音轨已在 2026-12-19T15:35Z 提前做掉）。

[DECISIONS]
- 2026-12-19T08:45Z [USER] 独立仓库；Android 原生，一个 APK 覆盖手机、平板和电视；Material 3 Expressive；arm64-v8a 和 armeabi-v7a 两个包；参考 CineIsle 的播放器思路，不基于它改造；在 Mac 上原生构建。是否支持 iPhone：UNCONFIRMED。见 Wiki ADR-015。

[PROGRESS]
- 2026-12-19T10:30Z [TOOL] 切片 1a 验证：
  - `:core:api` 6/6 测试通过；
  - `lintDebug` 零问题（已补 LEANBACK_LAUNCHER、横幅、targetSdk 37、data_extraction_rules）；
  - 三个 APK 构建成功；
  - medium_phone（API 36，arm64）上启动正常，登录页渲染正确。
  - 尚未提交。
- 2026-12-19T10:40Z [TOOL] 真实 NAS 登录验收通过：首页各排正常显示，海报能加载出来，重启后登录状态仍在。`CinemaHome.upNext` 去掉了与继续观看重复的剧集，`:core:api` 现有 7 个测试全部通过。

- 2026-12-19T10:55Z [TOOL] 切片 1b：
  - 新增 Navigation 3 路由（首页 → 详情）、详情页（继续播放、季、剧集列表）、`PlayerActivity`（Media3 M3 组件）、画质切换、进度上报、出错后重新取地址；
  - `:core:api` 14 个测试通过，Lint 零问题；
  - 模拟器实测：原画从 115 读取并续播（63 秒 → 124 秒 → 154 秒），720P 转码由 NAS 核显完成（`gpu 1280x720 4000 kbps`），约 6.6 秒出首帧；切回原画后位置不变；首页进度同步更新。
  - 尚未提交。

- 2026-12-19T14:31Z [USER] 真机手动安装测试“基本没问题”，TV 未实测。1b 已提交为 c364cb5。
- 2026-12-19T14:31Z [TOOL] 补上本地网络权限：清单声明 `ACCESS_LOCAL_NETWORK`，`MainActivity` 在 API ≥ 37 且未授权时申请。test、lint、assemble 均通过。Android 17 上的弹窗没有实测（没有 API 37 的模拟器或真机）。尚未提交。
- 2026-12-19T14:45Z [USER] 仓库改为公开，许可证 Apache-2.0。推送前改写了历史，把测试里的真实 NAS IP 换成示例地址；作者邮箱和 .agent 按用户选择保留。已推送到 github.com/Alumos/meridian-client（main：0803b79、dadb9b0、d09bfa9）。下一步先做手机端，TV（1c）放后面。
- 2026-12-19T15:35Z [TOOL] 播放体验：
  - 新增音轨、字幕、倍速面板；自动下一集；跳过片头；片尾直接下一集；画中画和 MediaSession；双指缩放和平移，以及适应、填充、裁切三种模式；字幕位置可调。
  - 测试和 Lint 均通过（25 个测试）。
  - 模拟器上验证了：切换字幕、1.5 倍速、下一集保留字幕选择、裁切模式、字幕上移、进出和关闭画中画。
  - 双指缩放 adb 模拟不了，没有验证；真机效果也还没验证。尚未提交。
- 2026-12-20T00:25Z [USER] 新需求：画面可以缩小；字幕可以左右移动和调大小；主副字幕两种情况都要支持（双语轨里的两行，以及再选一条副字幕轨）；这一轮同时接入弹幕，弹幕设置全部可以自定义。下一轮做客户端 AI 字幕翻译，外挂和内封字幕都要支持。
- 2026-12-20T00:25Z [TOOL] 以上需求已实现：
  - 缩放下限改为 0.5 倍；新增 `arrangeCues`（主副行分开缩放、估算折行、贴边停止）。
  - 副字幕轨：外挂和 AI 字幕下载整份 VTT，内封字幕由 `TextTap` 旁听。
  - 弹幕：`DanmakuField` 和 `DanmakuLayer`，加上设置面板。
  - 单元测试和 Lint 通过。模拟器上验证了弹幕、设置保存、内封副字幕、双语加副字幕的堆叠、长句贴边。
  - 双指缩小 adb 模拟不了，没有验证。尚未提交。

- 2026-12-20T00:25Z [USER] 先补全 UI，没做的功能留置灰占位；从导航骨架开始。中途要求设置不要堆在「我的」页，按功能分类、点进二级页再调节（参考 SenPlayer）。
- 2026-12-20T00:25Z [TOOL] 完成：四个标签（自适应底栏/侧栏，各自返回栈）、「我的」分类入口和五个设置页（播放、字幕、弹幕、缓存、关于）、服务端退出登录、可设置的快进步长和字幕语言。片库、搜索暂为空页。检查和 Lint 零问题，模拟器验证了切换标签保留详情页、返回逻辑、各设置页和横屏侧栏。尚未提交。
- 2026-12-20T00:34Z [USER] 先做片库和搜索；之后把播放设置改成按播放内核分别设置参数（不只是画面缩放）；首页参考用户给的截图（沉浸式主视觉、按海报取色、悬浮导航）。
- 2026-12-20T00:34Z [TOOL] 片库（媒体库切换、类型筛选、排序、分页网格、合集页）和搜索（作品 + 合集）已完成，检查和 Lint 零问题，模拟器验证通过。尚未提交。
- 2026-12-20T00:42Z [USER] 硬解优先、出错再退回软解（硬解性能和功耗更好）。
- 2026-12-20T00:42Z [TOOL] 播放设置改为按内核拆分：ExoPlayer 参数页（解码、隧道、缓冲、音频），mpv 置灰。解码中途出错时自动翻转一次软硬解顺序，模拟器上验证了两个方向。检查和 Lint 零问题，尚未提交。
- 2026-12-20T00:59Z [USER] 先做首页，参照用户给的截图：沉浸式主视觉、按海报取色、悬浮导航。
- 2026-12-20T00:59Z [TOOL] 首页已重做：主视觉轮播、整页按海报取色、悬浮胶囊底栏（`LocalBottomBar`）、媒体库卡片（点击跳到片库并选中该库），主视觉滚走后状态栏补上底色。检查和 Lint 零问题，模拟器上验证了浅色和深色主题。尚未提交。
- 2026-12-20T01:12Z [USER] 媒体库封面在服务端本来就是动态的，客户端却显示成静态图；片库下拉菜单里库名旁边不要数字。
- 2026-12-20T01:12Z [TOOL] 首页媒体库卡片改成 16:9，先请求 `/libraries/{id}/cover`（GIF 动图），没有封面时退回扇形海报；Coil 加了 `coil-gif` 和 `coil-network-cache-control`。下拉菜单只留库名。模拟器上确认封面在动；这台 NAS 每个库都有封面，所以退回扇形海报的情况没有用真实数据验证。尚未提交。
- 2026-12-20T01:27Z [USER] 做详情页。
- 2026-12-20T01:27Z [TOOL] 详情页加了收藏、标记已看（整部或单集长按）、演职员、合集，以及超级管理员可编辑的片头片尾规则。单元测试和 Lint 零问题。模拟器上验证了布局、合集跳转、读取规则、格式校验和长按菜单；收藏、已看、保存规则会写入用户的 NAS，没有在真实服务器上点过，请求格式由单元测试覆盖。尚未提交。
- 2026-12-20T01:43Z [USER] 收藏、已看、片头片尾在真机上试过没问题；详情页按用户给的截图重做（沉浸式海报、居中信息、白色胶囊播放键、分段的横向剧集）。
- 2026-12-20T01:43Z [TOOL] 详情页已按截图重做，取色函数移到 `ui/common/Tint.kt` 与首页共用；宽屏主视觉高度不超过屏幕的 70%（首页同改）。检查和 Lint 零问题，模拟器上验证了浅色/深色主题、剧集和电影、横屏。截图里的耳机和「更多」没做。尚未提交。
- 2026-12-20T01:50Z [USER] 截图里的耳机按钮做成播放前选音轨和字幕。
- 2026-12-20T01:50Z [TOOL] 详情页加了音轨/字幕选择（内封字幕；外挂字幕仍在播放器里选），通过 `TrackPick` 交给播放器；轨道名称不再显示发布名，编码名改成常见叫法。EventLogger 确认选中了非默认的 AC3 音轨、带默认标记的字幕也被关掉。检查和 Lint 零问题，尚未提交。

[DISCOVERIES]
- 2026-12-20T01:43Z [TOOL] 服务端 `MediaEpisodeRecord.air_date`（`time::Date`）序列化成 `[2026,338]`（年和一年中的第几天），按字符串解析会让整个详情页加载失败。
- 2026-12-20T00:42Z [TOOL] 模拟器的软件解码器 `c2.android.hevc.decoder` 和硬件解码器 `c2.goldfish.hevc.decoder` 都解不了 HEVC 10-bit（1080p 动画、4K 杜比视界），都报 `ERROR_CODE_DECODING_FAILED`。出错发生在初始化之后，所以 Media3 的 `setEnableDecoderFallback` 接不住。
- 2026-12-20T00:25Z [TOOL] `NavigationSuiteScaffold` 默认在手机横屏时仍用底栏，现在按窗口宽度 ≥ medium 自己切换成侧栏。
- 2026-12-20T00:25Z [TOOL] Compose 的 `drawText(TextLayoutResult)` 在 `drawStyle` 传 null 时会沿用上一次的设置。先描边再填充时，填充那一遍必须显式传 `Fill`，否则字是空心的（用户在模拟器上发现）。
- 2026-12-20T00:25Z [TOOL] Media3 1.11 的 `DefaultMediaSourceFactory` 会调用自定义 ExtractorsFactory 的 `experimentalSetTextTrackTranscodingEnabled`/`setSubtitleParserFactory`；字幕在具体的解封装器内部解析，所以外层包装收到的是 `application/x-media3-cues` 样本，可以用 `CueDecoder` 解码。
- 2026-12-19T15:35Z [TOOL] Media3 1.11 的 SSA 解析器忽略 `MarginV`：双语字幕的两行都落在 `line=0.95`，叠在一起。另外，`SubtitleView.setUserDefaultStyle()` 在系统字幕关闭时会画出黑底框。
- 2026-12-19T15:35Z [TOOL] 模拟器上画中画浮层几秒后自动隐藏，所以用 adb 测试时要在同一条命令里先点开浮层、再点展开按钮。
- 2026-12-19T14:31Z [TOOL] Android 17 的本地网络保护（developer.android.com/privacy-and-security/local-network-permission）：targetSdk ≥ 37 时局域网默认被拦截，TCP 连接表现为超时。外网和蜂窝网络不受影响。权限属于 NEARBY_DEVICES 组。
- 2026-12-19T14:31Z [CODE] Meridian 转码分段写在 `<图片缓存>/transcode/<会话>/N.ts`。看过的分段只留最近 3 个，最多提前约 48 秒；空闲 1 分钟停 ffmpeg 并删文件；客户端发 DELETE 时、会话满 6 小时或被挤出时删整个目录；进程启动时清掉残留。不会持久缓存。
- 2026-12-19T10:50Z [TOOL] 模拟器的 `c2.goldfish.h264.decoder` 不出首帧，或画面错位；换成软件解码后屏幕仍然不刷新（两张截图哈希相同，但只丢了 6 帧，位置照常推进）。画面效果只能在真机上验证。
- 2026-12-19T10:45Z [TOOL] OkHttp 默认 10 秒读超时，短于服务端生成转码分片的等待上限（`SEGMENT_TIMEOUT` 50 秒），第一个分片会超时，Media3 重试后才能播。已把播放器的读超时改为 60 秒。
- 2026-12-19T10:40Z [CODE] 服务端 `list_next_up` 用 `>= last_seq` 且未看完作条件，会包含正在看的那一集，所以 `/cinema/home` 的 next_up 与 continue_watching 会重复，网页影院同样如此。
- 2026-12-19T10:20Z [TOOL] `android emulator create` 把 AVD 写进 `$ANDROID_USER_HOME/avd`，模拟器本体却只找 `ANDROID_AVD_HOME` 或 `~/.android/avd`。已在 `mise.toml` 设置 `ANDROID_AVD_HOME`。
- 2026-12-19T09:30Z [TOOL] Compose 1.13 和 Coil 3.7 要求 compileSdk 37.1；cmdline-tools 24 起用 `android sdk install`，不再需要 `--licenses`。
