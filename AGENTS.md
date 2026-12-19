# Meridian 客户端：仓库约定

Meridian 的原生客户端，一个 APK 同时跑手机、平板和电视。服务端在独立的私有仓库 `../Meridian`，客户端只通过它的 REST 接口工作。

## 模块

- `:core:api`：纯 Kotlin（JVM）模块，Ktor 客户端和接口模型，不依赖 Android，以后可以改成 KMP 给 iPhone 用；
- `:app`：Android 应用，Compose + Material 3 Expressive（`MaterialExpressiveTheme`），Android 12 以上用系统动态取色。

## 构建环境（Mac 原生）

宿主机只用 `mise`。JDK、Android SDK、Gradle 缓存和模拟器全部放在 `~/.cache/meridian-client`，路径由 `mise.toml` 的 `[env]` 指定，不碰 `~/.android`、`~/.gradle`。

- 首次：`mise install`（Temurin 17），再 `mise run setup-sdk`（下载并校验 cmdline-tools，安装 platform-tools、android-36、android-37.1、build-tools 36.0.0）；
- 构建：`mise run apk`，产物在 `app/build/outputs/apk/debug/`，按 ABI 拆成 `arm64-v8a`、`armeabi-v7a` 和 `universal` 三个包；
- 检查：`mise run check`（单元测试 + Lint，Lint 必须零问题）；
- 模拟器：`android --no-metrics emulator create medium_phone` 建机，`android --no-metrics emulator start medium_phone` 启动，`adb install -r` 安装；AVD 放在 `ANDROID_AVD_HOME`；
- 卸载：`rm -rf ~/.cache/meridian-client`，再 `mise uninstall java@temurin-17`。

新版 cmdline-tools 用 `android sdk install` 取代了 `sdkmanager`，不再需要 `--licenses`；调用时都加 `--no-metrics`，不回传使用数据。

## 容器构建

`mise run build-image` 构建 `docker/android-build.Dockerfile`（`linux/amd64`：Linux 版 aapt2 只有 x86_64），`mise run docker-apk` 在容器里跑 Gradle，缓存在 Docker 卷 `meridian-client-gradle`。用于 CI 或不想在本机装 SDK 的场合。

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

## 播放器

播放器用 Media3。思路可以参考 CineIsle（Apache-2.0），但不引入 GPL 代码（`nextlib`、jellyfin-androidtv 等）。libmpv 放到 v2 再定，前提是先核实来源。

- `PlayerActivity` 横屏全屏，旋转时不重建；`PlayerViewModel` 持有 ExoPlayer；
- **原画**：每次都先 `POST /playback/{id}/session` 拿签名地址 `/play/{token}/…`（有效期 6 小时）。Media3 每次拖动都会重新请求这个地址，由 Meridian 重新 302 到网盘直链；
- **画质**：选档位时调 `POST /playback/{id}/transcode`，从当前位置开始转码，再改播 HLS；切回原始时重新取一次原画地址，并 `DELETE` 掉转码会话。服务端返回 `TRANSCODE_CONFIRM`（不在家）时弹窗确认，确认后带 `confirmed=true` 重发；
- **令牌**：只由 `SignedInScope.playerHttp` 的拦截器附加，而且只发给本服务器的 `/api/` 路径。`/play` 跳转到网盘 CDN 时绝不能带上令牌；
- **超时**：服务端按需生成转码分片，最多等 50 秒，所以播放器的读超时设为 60 秒；
- **出错**：播放出错时重新取地址或重启转码，从原位置续播，每分钟最多 3 次；超过就显示错误和「重试」按钮；
- **进度**：播放中每 10 秒上报一次，暂停和播完时各报一次，退出时带 `stopped=true`（`last_client = "android"`）；
- **Lint**：Media3 的 Compose UI 和 OkHttp 数据源标记为 `UnstableApi`，在 `app/lint.xml` 里统一启用，不在调用处逐个加注解；
- **调试**：debug 版会挂 `EventLogger`，用 `adb logcat -s EventLogger MeridianPlayer` 查看。

**模拟器的限制**：模拟器的硬件 H.264 解码器（`c2.goldfish.h264.decoder`）经常不出首帧，或把画面画到错误的位置；换成软件解码器，屏幕也不刷新（只丢了几帧、位置照常推进，屏幕截图却一直是同一帧）。所以模拟器只能用来验证网络、续播、切换画质和界面，画面效果必须在真机上确认。

## 界面

界面重在布局本身，不加多余的辅助标签和说明文字。电视端要支持方向键焦点，入口用 `LEANBACK_LAUNCHER`，横幅是 `res/drawable/tv_banner.xml`。
