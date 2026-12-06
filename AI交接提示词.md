# 交接提示词：ScreenMirroring 双安卓投屏项目

你现在接手一个已经完成工程落地和双模拟器实测的项目。请先通读我提供的背景，不要重复已完成的工作，从"待验证/未实现"清单继续。所有路径基于项目根目录：F:\workspace\demo\ScreenMirroring

## 一、项目目标
一台 Android 设备把屏幕实时镜像到另一台 Android 设备，并把接收端触摸回传到发送端。目标端到端延迟 ≤80ms、P95 ≤120ms（原方案 §14.2）。核心约束：同一套代码支持两种部署形态：
- normal：MediaProjection 授权弹窗，普通应用即可；Android 14+ 每次会话需重新授权、锁屏停止、FLAG_SECURE 通常为黑帧。
- system：CAPTURE_VIDEO_OUTPUT 免授权，需自编译 ROM 的 platform 签名或 priv-app + 白名单；零弹窗、静默自愈、锁屏持续、可采 FLAG_SECURE、开机自启。

## 二、文档与阅读顺序（务必先读）
1. 双安卓设备投屏方案-系统可控版.md — 上位方案：S0~S6、platform 签名、H.264/RTP/FU-A、触控回传、Wi-Fi Direct、验收标准。
2. 双安卓设备投屏方案-一套代码两种部署形态-实施流程.md — 实施流程：P0~P6、ScreenSource 契约、flavor 划分、G2→G4 门禁、normal→system 切换清单。
3. android/README.md — 工程交付说明、编译、G1'→G4 调试、已知简化、编译与实测验证记录（§10 最关键）。
4. README.md — 总览与当前状态表。

## 三、工程结构（Gradle 多模块，两个独立 APK）
android/
├── app/      发送端，productFlavor: normal / system；src/main 放公共(MirrorApp/MainActivity/MirrorService/MirrorPipeline/ControlServer/CoreModule/AppConfig)，src/normal 放 ConsentActivity/NormalFlavorModule/Manifest，src/system 放 BootReceiver/SystemFlavorModule/Manifest
├── core/     两形态共用：api(ScreenSource/ScreenSession/ConsentRepository/AppFlowCoordinator)、codec、rtp、session、touch、recovery、util
├── capture-normal/  MediaProjectionSource + InMemoryConsentRepository
├── capture-system/  PlatformCaptureSource + NoOpConsentRepository（骨架）
├── receiver/ 接收端，普通 App 无 flavor，仅依赖 :core
└── gradle/   libs.versions.toml + wrapper
依赖单向：:core ← :capture-* ← :app、:core ← :receiver；:app 不依赖 :receiver；app/src/main 不含 flavor 分支。差异只收敛在 ScreenSource / ConsentRepository / AppFlowCoordinator 三个 flavor 实现，RecoveryController 靠 requiresReconsent 一处布尔值分流。

## 四、环境与构建
JDK 17、Gradle 8.14、AGP 8.8.0、Kotlin 2.0.0、compileSdk/targetSdk 34、minSdk 26（版本集中在 android/gradle/libs.versions.toml）。Windows/Git Bash 实测需把 JAVA_HOME 切到 jdk-17（默认指向 JDK 8）。
命令：cd android && ./gradlew :app:assembleNormalDebug :app:assembleSystemDebug :receiver:assembleDebug
产物：app/build/outputs/apk/normal/debug/app-normal-debug.apk（发送端）、app/build/outputs/apk/system/debug/app-system-debug.apk（需 platform 签名）、receiver/build/outputs/apk/debug/receiver-debug.apk。
注意：仓库未包含 gradle-wrapper.jar 与 gradlew（二进制不入库），用 Android Studio 打开或 gradle wrapper --gradle-version 8.14 生成；gradle.properties 不含任何代理配置，需要代理用命令行 -Dhttp.proxyHost/-Dhttps.proxyHost 传入，不要写进工程。

## 五、联调必改的两个地址（当前运行时未接线发现/鉴权，用固定 IP）
- app/src/main/.../AppConfig.kt 的 REMOTE_HOST = 接收端 IP（发送端→接收端，UDP 38521 / RTP H.264）。
- receiver/src/main/.../ReceiverConfig.kt 的 SENDER_HOST = 发送端 IP（接收端→发送端，TCP 38522 / TOUCH、KEYFRAME_REQ、PLI）。
两者填对方 IP、互为对方地址。G3 单设备回环时两者都改成 127.0.0.1。正式部署应由二维码/配置带外注入，不要硬编码；token 目前是占位硬编码，禁止用于正式设备。

## 六、当前进度（重点，别重复做）
已完成：
- 三个变体真实编译 BUILD SUCCESSFUL；静态一致性检查（模块边界、依赖方向、Manifest、包路径）通过；"一套代码两种部署形态"编译期闭环。
- 双雷电 Android 14 模拟器（API 34/x86_64，user 构建、无 root、无 platform 签名）完成 G1'→G4 实测：授权/FGS、VirtualDisplay、H.264(SPS/PPS/IDR)、RTP/FU-A、跨设备出图、触控回传、seq 跳变→KEYFRAME_REQ 恢复。
- 运行期修复并已合入 4 个 bug：①Activity 继承 AppCompatActivity 与平台主题冲突崩溃 → 改 ComponentActivity；②Android 14 要求 registerCallback() 早于 createVirtualDisplay() → 注册提前并用 AtomicReference 桥接 listener；③雷电解码器 KEY_LOW_LATENCY 不兼容 → 去掉解码侧开关并加 c2.android.*/OMX.google.* 软解回退；④触摸 NetworkOnMainThreadException → TouchSender 改单线程 ExecutorService 串行 IO + AtomicInteger seq + 失败重连。
- 双端 G4 通过宿主中继 + TCP 隧道跑通：中继转发 4801 个 RTP 包/5.49MB，接收端清晰显示发送端设置界面无递归镜像；触摸上行 410 字节；人为丢 8 包后发出 13 字节 KEYFRAME_REQ，画面恢复无花屏。测试期临时代码（TcpRtpFeeder、relay_g4.py、drop.flag、临时 IP/开关）已全部删除还原，仓库干净。

关键限制（别误判为已验收）：
- 双模拟器桥接实测未生效，两实例仍 172.16.1.4/24 NAT 隔离，宿主 HA-Bridge 无 IP；guest→host 通、host→guest 只有 adb forward tcp→tcp 可用，adb forward tcp→udp 包边界不可靠。G4 是经中继跑通的，不等于真实 LAN UDP 直连。
- system 形态在这两个模拟器无法验证（user 构建 + 无 platform key，CAPTURE_VIDEO_OUTPUT 不会 granted），必须在自编译 ROM 真机复测。

待验证（下一步从这里继续）：真机/真实局域网 UDP 直连的端到端延迟与丢包率、锁屏/状态栏 chip 行为、system 的 CAPTURE_VIDEO_OUTPUT granted 与 FLAG_SECURE 采集/锁屏持续/开机 10s 静默自愈、原方案 §14.2 全部验收项（5%/20% 丢包、2h 稳定性、LAN↔P2P 切换 20 次）、各厂商 getHeightAlignment 32/64 对齐与 KEY_CROP_* 取值。

未实现：音频、S6 Wi-Fi Direct、ROM 增益、多指触控、模式 B Presentation、独立 HMAC 鉴权；DiscoveryClient/TokenAuth/SessionManager 已实现为可复用部件但运行时未接线；ControlServer 未做 TCP 单会话互斥/限速；接收端 onSeqJump 直接调 TouchSender.sendKeyFrameRequest() 无重传。

## 七、Git 状态
仓库根 F:\workspace\demo\ScreenMirroring 是 git 仓库，main 分支已推送 origin/main，工作区干净，4 个提交：99bef5b(first commit)、67c61c4(README+移除代理)、73e7d13(Android14 运行期修复)、a37def1(TouchSender 修复+G4 验证文档)。

## 八、你接下来应该怎么工作
1. 先按第二节顺序读文档，尤其 android/README.md §10，不要重新实现已完成的模块。
2. 若要继续验证，优先方向是"真机/真实 LAN UDP 直连 + 延迟验收"或"自编译 ROM 上验证 system 形态"，按 android/README.md §4/§5 的门禁步骤执行。
3. 任何测试期临时改动（IP、开关、临时类）用完后必须还原并提交，保持仓库无机器特定配置。
4. 我随时可以帮你写代码、改文档、分析 logcat/dumpsys 或设计复测方案。请先告诉我你想推进哪一项目标。
