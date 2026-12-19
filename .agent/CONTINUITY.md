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

[DISCOVERIES]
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
