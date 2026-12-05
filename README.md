# ScreenMirroring

双安卓设备投屏：**一台 Android 设备把屏幕实时镜像到另一台 Android 设备，并把接收端的触摸事件回传到发送端**，目标端到端延迟 ≤80ms（原方案 §14.2）。

同一套代码支持两种部署形态：

| 形态 | 采集方式 | 是否需要 ROM / 平台签名 | 能力与限制 |
| --- | --- | --- | --- |
| `normal` | `MediaProjection` 授权弹窗 | 否，普通应用即可 | 公开 API 可跑通全链路；Android 14+ 每次会话需重新授权、锁屏会停止、`FLAG_SECURE` 内容通常为黑帧 |
| `system` | `CAPTURE_VIDEO_OUTPUT` 免授权 | 是，需自编译 ROM 的 platform 签名（或预置为 `priv-app` 并配白名单） | 零弹窗、静默自愈、锁屏持续、可采 `FLAG_SECURE`、开机自启 |

工程用一个 Gradle 多模块项目产出两个可独立安装的 APK：`:app`（发送端）与 `:receiver`（接收端）共享 `:core`，形态差异只收敛在 `ScreenSource` / `ConsentRepository` / `AppFlowCoordinator` 三个 flavor 专属实现。

---

## 文档索引

| 文档 | 内容 |
| --- | --- |
| [双安卓设备投屏方案-系统可控版.md](./双安卓设备投屏方案-系统可控版.md) | 上位方案：S0~S6、platform 签名与 `CAPTURE_VIDEO_OUTPUT`、H.264/RTP/FU-A、触控回传、Wi-Fi Direct、验收标准 |
| [双安卓设备投屏方案-一套代码两种部署形态-实施流程.md](./双安卓设备投屏方案-一套代码两种部署形态-实施流程.md) | 实施流程：P0~P6、`ScreenSource` 契约、flavor 划分、G2→G4 门禁、normal→system 切换清单 |
| [android/README.md](./android/README.md) | 工程交付说明：目录结构、编译、真机调试 G1'→G4、已知简化、编译验证记录 |

建议阅读顺序：系统可控版 → 实施流程 → android/README.md。

## 工程结构

```
ScreenMirroring/
├── android/
│   ├── app/                  # 发送端 application（normal / system 两个 productFlavor）
│   │   ├── src/main/         # 公共：MirrorApp / MainActivity / MirrorService / MirrorPipeline / ControlServer
│   │   ├── src/normal/       # ConsentActivity / NormalFlavorModule / Manifest
│   │   └── src/system/       # BootReceiver / SystemFlavorModule / Manifest
│   ├── core/                 # 两种形态共用：api / codec / rtp / session / touch / recovery / util
│   ├── capture-normal/       # MediaProjectionSource + InMemoryConsentRepository
│   ├── capture-system/       # PlatformCaptureSource + NoOpConsentRepository（骨架）
│   ├── receiver/             # 接收端 application（普通 App，无 flavor）
│   └── gradle/               # Version Catalog + wrapper 配置
└── *方案*.md                 # 上位方案与实施流程文档
```

依赖单向：`:core` ← `:capture-*` ← `:app`、`:core` ← `:receiver`；`:app` 不依赖 `:receiver`，两端各自独立打包。`:core` 不引用任何上层模块，`app/src/main` 不含 flavor 分支。

## 快速开始

**环境**：JDK 17、Gradle 8.14、AGP 8.8.0、Kotlin 2.0.0、Android SDK platform 34（compileSdk / targetSdk 34、minSdk 26）。版本集中在 `android/gradle/libs.versions.toml`。

```bash
cd android
./gradlew :app:assembleNormalDebug :app:assembleSystemDebug :receiver:assembleDebug
```

三个变体均已在 JDK 17 / Gradle 8.14 / AGP 8.8.0 下构建通过（详见 [android/README.md](./android/README.md) §10）：

| APK | 路径 | 目标设备 |
| --- | --- | --- |
| normal 发送端 | `app/build/outputs/apk/normal/debug/app-normal-debug.apk` | 发送端 |
| system 发送端 | `app/build/outputs/apk/system/debug/app-system-debug.apk` | 发送端（需 platform 签名） |
| 接收端 | `receiver/build/outputs/apk/debug/receiver-debug.apk` | 接收端 |

```bash
adb -s <tx> install -r app/build/outputs/apk/normal/debug/app-normal-debug.apk
adb -s <rx> install -r receiver/build/outputs/apk/debug/receiver-debug.apk
```

> 仓库未包含 `gradle-wrapper.jar` 与 `gradlew` 脚本（二进制不入库）。用 Android Studio 打开会自动补齐，或在 `android/` 执行 `gradle wrapper --gradle-version 8.14` 生成。
> 本仓库的 `gradle.properties` 不含任何机器特定的代理配置；若本机需要代理，请用命令行 `-Dhttp.proxyHost=... -Dhttp.proxyPort=...` 或用户级 `~/.gradle/gradle.properties` 配置，不要写进工程文件。

## 联调前必改的两个地址

`DiscoveryClient` / `TokenAuth` / `SessionManager` 已实现但**运行时未接线**，联调阶段用固定 IP：

| 常量 | 文件 | 填什么 | 对应通道 |
| --- | --- | --- | --- |
| `REMOTE_HOST` | `app/src/main/java/com/example/mirror/app/AppConfig.kt` | **接收端** IP | 发送端 → 接收端，UDP 38521 / RTP H.264 视频流 |
| `SENDER_HOST` | `receiver/src/main/java/com/example/mirror/receiver/ReceiverConfig.kt` | **发送端** IP | 接收端 → 发送端，TCP 38522 / TOUCH、KEYFRAME_REQ、PLI |

两者都填**对方的 IP**、互为对方地址；接收端收流只 bind 38521，不需要配置发送端 IP。正式部署应由二维码 / 配置带外注入，不要硬编码。详见 [android/README.md](./android/README.md) §4。

## 当前状态

| 状态 | 项 |
| --- | --- |
| 已完成 | 三个变体真实编译通过；静态一致性检查（模块边界、依赖方向、Manifest、包路径）通过 |
| 已完成 | 「一套代码，两种部署形态」编译期闭环：切形态只换 3 个 flavor 专属实现，`core` / `receiver` / `MirrorService` 零改动 |
| 已完成 | 双雷电 Android 14 模拟器 G1'→G4 **双端**实测：授权 / FGS、H.264 编码、RTP/FU-A、跨设备出图、触控回传、丢包恢复；过程中修复 4 个运行期 bug（见 `android/README.md` §10.4 / §10.6） |
| 待验证 | 真机 / 真实局域网 UDP 直连：端到端延迟、丢包率、锁屏 / 状态栏 chip 行为、`system` 的 signature 权限授予（按 §4 跑 G1'→G4） |
| 注意 | 双模拟器桥接模式实测**未生效**（两实例仍 `172.16.1.4/24` NAT 隔离），G4 是经宿主中继 + TCP 隧道跑通的，不等于真实 LAN 直连 |
| 未实现 | 音频、S6 Wi-Fi Direct、ROM 增益、多指触控、模式 B Presentation、独立 HMAC 鉴权（见 `android/README.md` §7） |
