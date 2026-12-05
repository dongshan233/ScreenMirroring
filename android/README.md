# ScreenMirroring Android 工程

上位文档：`../双安卓设备投屏方案-系统可控版.md`（原方案）与 `../双安卓设备投屏方案-一套代码两种部署形态-实施流程.md`（流程文档）。

本工程按流程文档落地：**一个 Gradle 多模块工程、两个可独立安装的 APK**。

| 产物 | 模块 | 形态 | 依赖 |
| --- | --- | --- | --- |
| 发送端 | `:app` | `normalDebug` / `systemDebug` 两个 flavor | `:core` + 对应 `:capture-*` |
| 接收端 | `:receiver` | 普通 App，无 flavor | 仅 `:core` |
| 公共层 | `:core` | library，两种形态零改动 | AndroidX + coroutines |
| 采集层 | `:capture-normal` / `:capture-system` | library，唯一差异层 | 仅 `:core` |

> **交付状态（本机实测）**：Gradle 8.14 + AGP 8.8.0 + JDK 17 + compileSdk 34 下，
> `:app:assembleNormalDebug` / `:app:assembleSystemDebug` / `:receiver:assembleDebug`
> 三个变体全部 **BUILD SUCCESSFUL**（见 §3 产物与 §10 验证记录）。
> 静态一致性检查（包路径、模块边界、Manifest、接口闭环、依赖方向）也已通过。
> 运行期已在**双雷电 Android 14 模拟器（API 34 / x86_64）**完成 G1' → G3 实测：
> 授权弹窗、mediaProjection FGS、VirtualDisplay、H.264 编码落盘、RTP/FU-A 解包、解码渲染、
> seq 跳变 → KEYFRAME_REQ 恢复均通过（见 §10.4）。
> **真机仍未验证**：延迟、丢包率、锁屏 / 状态栏 chip 行为、system 形态 signature 权限仍需按 §4 / §5 在目标设备确认。

---

## 1. 环境要求

| 项 | 值 |
| --- | --- |
| JDK | 17 |
| Gradle | 8.14 |
| Android Gradle Plugin | 8.8.0 |
| Kotlin | 2.0.0 |
| compileSdk / targetSdk | 34 |
| minSdk | 26 |
| 真机 | 发送端 Android 14/15，接收端任意 ≥26 |

版本集中在 `gradle/libs.versions.toml`，不要在各模块硬编码。

仓库只提供了 `gradle/wrapper/gradle-wrapper.properties`，**未包含 `gradle-wrapper.jar` 与 `gradlew` 脚本**（二进制文件不生成）。用 Android Studio 打开会自动补齐；本机可直接用已缓存的发行版构建 / 生成 wrapper：

```bash
# 本机实测环境（Windows / Git Bash）
export JAVA_HOME="/c/Program Files/Java/jdk-17"   # 默认 JAVA_HOME 指向 JDK 8，AGP 8.8 必须切到 17
export PATH="$JAVA_HOME/bin:$PATH"
GRADLE="$HOME/.gradle/wrapper/dists/gradle-8.14-all/8mguqc37c200i71ledpgw8n5m/gradle-8.14/bin/gradle"
"$GRADLE" wrapper --gradle-version 8.14 --distribution-type bin
"$GRADLE" :app:assembleNormalDebug :app:assembleSystemDebug :receiver:assembleDebug --no-daemon
```

**网络 / 代理**：本仓库的 `gradle.properties` **不含任何机器特定的代理配置**，clone 后可直接构建。若本机需要代理，用命令行临时传入（或写到用户级 `~/.gradle/gradle.properties`，不入库）：

```bash
"$GRADLE" -Dhttp.proxyHost=127.0.0.1 -Dhttp.proxyPort=7899 \
          -Dhttps.proxyHost=127.0.0.1 -Dhttps.proxyPort=7899 \
          :app:assembleNormalDebug --no-daemon
```

> 注：`~/.gradle/init.d/china-mirrors.gradle` 这类 init script 会为插件解析注入阿里云镜像，属于本机配置，与仓库无关。

---

## 2. 目录结构

```
android/
├── app/                          # 发送端 application
│   ├── src/main/                 # 公共：MirrorApp / MainActivity / MirrorService
│   │                            #      MirrorPipeline / ControlServer / CoreModule / AppConfig
│   ├── src/normal/               # normal 专属：ConsentActivity / NormalFlavorModule / Manifest
│   └── src/system/               # system 专属：BootReceiver / SystemFlavorModule / Manifest
├── core/                         # 两种形态完全共用
│   ├── api/                      # ScreenSource / ScreenSession / ConsentRepository / AppFlowCoordinator
│   ├── codec/                    # CodecConfig / MirrorEncoder / FrameDecoder / EncodedFrameSink
│   ├── rtp/                      # RtpPacketizer / RtpDepacketizer / UdpSender / RtpReceiver
│   ├── session/                  # ControlFrame / TokenAuth / DiscoveryClient / SessionManager
│   ├── touch/                    # CoordinateMapper / TouchProtocol / TouchDispatcher
│   ├── recovery/                 # RecoveryController
│   └── util/                     # Bytes（大端读写）
├── capture-normal/               # MediaProjectionSource + InMemoryConsentRepository
├── capture-system/               # PlatformCaptureSource + NoOpConsentRepository（骨架）
├── receiver/                    # 接收端 application
└── signing/                      # platform.pk8 / platform.x509.pem / platform.jks（.gitignore）
```

依赖单向：`:core ← :capture-* ← :app`、`:core ← :receiver`，无循环、无跨层反向引用。

---

## 3. 首次编译

```bash
cd android
./gradlew :app:assembleNormalDebug :app:assembleSystemDebug :receiver:assembleDebug
```

本机实测 `BUILD SUCCESSFUL in 54s`（156 tasks，66 executed / 8 from cache / 82 up-to-date），三个 APK 均产出：

| APK | 路径 | 大小 | 说明 |
| --- | --- | --- | --- |
| normal 发送端 | `app/build/outputs/apk/normal/debug/app-normal-debug.apk` | 3.55 MB | 普通应用，MediaProjection 授权 |
| system 发送端 | `app/build/outputs/apk/system/debug/app-system-debug.apk` | 3.55 MB | 需 platform 签名后才有系统权限 |
| 接收端 | `receiver/build/outputs/apk/debug/receiver-debug.apk` | 3.29 MB | 普通应用 |

```bash
# 安装（两台设备各记一个 serial）
adb -s <tx> install -r app/build/outputs/apk/normal/debug/app-normal-debug.apk
adb -s <rx> install -r receiver/build/outputs/apk/debug/receiver-debug.apk
```

`systemDebug` 也可出包，但**真机验证前必须**把目标 ROM 的 `platform.pk8` / `platform.x509.pem` 放到 `signing/` 并转成 `platform.jks`（或构建后用 `apksigner` 重签）：

```bash
keytool-importkeypair -k signing/platform.jks -p android \
  -pk8 signing/platform.pk8 -cert signing/platform.x509.pem -alias platform
# 或
apksigner sign --key signing/platform.pk8 --cert signing/platform.x509.pem \
  --out signed.apk app/build/outputs/apk/system/debug/app-system-debug.apk
```

两个 flavor 的 `applicationId` 不同（`.normal` / `.system`），避免同包名不同签名导致 `INSTALL_FAILED_UPDATE_INCOMPATIBLE`。

---

## 4. 先跑通 normal（G1' → G2 → G3 → G4）

### 4.1 配置两端地址

| 文件 | 常量 | 含义 |
| --- | --- | --- |
| `app/src/main/.../AppConfig.kt` | `REMOTE_HOST` | 接收端 IP（发送端往哪里推流） |
| `receiver/src/main/.../ReceiverConfig.kt` | `SENDER_HOST` | 发送端 IP（接收端回传触控 / KEYFRAME_REQ） |
| `core/.../CodecConfig.kt` | `dumpH264` | G2 落盘验证时改 `true` |

两端连同一局域网，先**固定 IP**，跳过广播发现与 token 握手（对应流程文档 G4 第一步）。

### 4.2 G1' 授权与 FGS

发送端点「开始投屏」→ 系统授权弹窗 → 同意 → `ConsentActivity` 把结果交给 `InMemoryConsentRepository` → 启动 `MirrorService`。

```bash
adb -s <tx> shell dumpsys activity services com.example.mirror.normal | grep -i foreground
adb -s <tx> logcat -s MediaProjection:V MediaCodec:V MirrorEncoder:V
```

锁屏或点状态栏「停止投屏」chip，应看到 `MediaProjection.Callback.onStop()` → 通知引导重新授权，不崩溃、不留残留 VD。

### 4.3 G2 采集编码（先落盘）

`CodecConfig.dumpH264 = true` 重新出包，编码输出会写到发送端 `getExternalFilesDir(null)/mirror.h264`：

```bash
adb -s <tx> shell dumpsys display | grep -i "Display Device"
adb -s <tx> shell screencap -d <displayId> /sdcard/vd.png && adb -s <tx> pull /sdcard/vd.png
adb -s <tx> pull /sdcard/Android/data/com.example.mirror.normal/files/mirror.h264
ffprobe -show_frames mirror.h264 | head && ffplay mirror.h264
```

出口：含 SPS/PPS + IDR、`vd.png` 非黑、`dumpsys display` 的 VD 尺寸 == codec 尺寸。

### 4.4 G3 单设备回环

把 `AppConfig.REMOTE_HOST` 临时改成 `127.0.0.1`，把接收端也装到发送端同一台设备上，验证 RTP / FU-A / 解码 / 渲染闭环：

```bash
adb -s <tx> shell tcpdump -i lo -w /sdcard/loop.pcap udp port 38521
```

出口：seq 连续、FU-A 分片边界正确、首帧 < 1 个 IDR 周期、Surface 出图。此处可用「采集→编码→发出→收到→解码→渲染」六点时间戳得到单设备基线延迟。

### 4.5 G4 双端最小闭环

恢复两端真实 IP，用双屏秒表同框法测延迟（不要用两台设备 logcat 时间戳相减，跨设备时钟不同步）。出口按原方案 §14.2 M1：均值 ≤80ms、P95 ≤120ms、旋转无花屏且未重建 VD、crop 对齐通过。

---

## 5. 切到 system flavor

`normal` 链路验完后，切换不需要改 `core`、`:receiver`、`MirrorService`：

1. Build Variant 选 `systemDebug`（或 `./gradlew :app:assembleSystemDebug`）；
2. 放入目标 ROM 的 `platform.pk8` / `platform.x509.pem` → `platform.jks`，或构建后 `apksigner` 重签；
3. Manifest 自动切到 `src/system`：`CAPTURE_VIDEO_OUTPUT` / `CAPTURE_SECURE_VIDEO_OUTPUT` / `RECEIVE_BOOT_COMPLETED`，`fgsType=specialUse` + subtype property；
4. `SystemFlavorModule` 提供 `NoOpConsentRepository` 与 `PlatformCaptureSource`，`requiresReconsent=false`；
5. `RecoveryController` **一行不改**，自动走静默重建分支。

验证：

```bash
adb -s <tx> shell dumpsys package com.example.mirror.system | grep -A3 CAPTURE_VIDEO_OUTPUT
# 期望 granted=true，且全程无 MediaProjection 授权弹窗
```

需要开机自启 / 不可卸载时才预置到 `/system/priv-app` 并补 `privapp-permissions-*.xml`（同分区 `/etc/permissions/`）；仅验证功能时 `adb install -r` 即可。

---

## 6. 已实现

- `ScreenSource` 契约与两种实现，差异收敛为 `ConsentGate/Repository` 与 `requiresReconsent` 两处；
- H.264 CBR + `KEY_LOW_LATENCY` 硬编、`requestSyncFrame()`、SPS/PPS 注入；
- RTP/FU-A 打包解包、seq 跳变丢弃整个 AU、IDR pacing、90kHz 时间戳；
- 异步硬解 + SurfaceView 渲染、抖动缓冲 1~2 帧、`KEY_CROP_*` 校正；
- TCP 38522 控制通道（TOUCH / KEYFRAME_REQ / PLI）、坐标映射、主线程注入、`ACTION_CANCEL` 兜底；
- normal 授权全流程（含重复点击清理旧 token）、mediaProjection FGS、停止后引导重新授权；
- system 骨架 + 开机自启 receiver + `specialUse` FGS 声明。

## 7. 已知简化（正式版需补）

| 项 | 现状 | 对应原方案 |
| --- | --- | --- |
| 发现 / 鉴权 | `DiscoveryClient` / `TokenAuth` / `SessionManager` 已实现为可复用部件，但**运行时未全量接线**；G4 用固定 IP | §6.1 §6.3 |
| TCP 单会话互斥 / 独立 HMAC / 限速 | `ControlServer` 未做 | §6.3 |
| 多指触控 | `MotionEvent.obtain` 单指重载；多指需 `PointerProperties[]/PointerCoords[]` | §10.3 |
| 模式 B Presentation | 只预留 `presentationRoot`，未实现 Presentation View 树 | §10.2 |
| `KEYFRAME_REQ` ACK 重传 | `SessionManager.requestKeyFrameWithRetry()` 已实现，接收端 `onSeqJump` 目前直接调用 `TouchSender.sendKeyFrameRequest()`（无重传） | §5.2 |
| 音频、S6 Wi-Fi Direct、ROM 增益 | 未实现 | §11 §12 |
| token | `AppConfig.token` 是占位硬编码，**禁止用于正式设备**，应由二维码 / 配置带外注入 | §6.1 |

## 8. 未验证（必须在目标环境做）

- 编译（§3）与**雷电模拟器运行期 G1' → G3**（§10.4）已通过；但**未跑真机**：延迟、丢包、锁屏行为、双设备真实局域网闭环仍需实机验证；
- `system` 形态的 `CAPTURE_VIDEO_OUTPUT granted=true`、`FLAG_SECURE` 采集、锁屏持续采集、开机 10s 自恢复、静默自愈；
- 原方案 §14.2 全部验收项（延迟、5%/20% 丢包、2h 稳定性、LAN↔P2P 切换 20 次等）；
- 不同厂商 `getHeightAlignment()` 的 32/64 对齐与 `KEY_CROP_*` 实际取值。

## 9. 静态自检命令

```bash
cd android
# 模块边界：core 不得引用 app / capture-*，app/main 不得引用 flavor 专属类
grep -rn "com.example.mirror.app\|com.example.mirror.capture\|MediaProjection\|CAPTURE_VIDEO_OUTPUT" core/src/main/java
grep -rn "com.example.mirror.capture\|ConsentActivity\|BuildConfig.FLAVOR" app/src/main
# 包路径一致性
for f in $(find . -name "*.kt"); do \
  pkg=$(grep -m1 '^package ' "$f" | sed 's/^package //;s/;//'); \
  path=$(dirname "$f" | sed 's|.*/java/||;s|/|.|g'); \
  [ "$pkg" = "$path" ] || echo "MISMATCH $f"; \
done
```

---

## 10. 编译验证记录

### 10.1 环境与结果

| 项 | 值 |
| --- | --- |
| JDK | `C:\Program Files\Java\jdk-17`（17.0.10，LTS） |
| Gradle | `~/.gradle/wrapper/dists/gradle-8.14-all/8mguqc37c200i71ledpgw8n5m/gradle-8.14` |
| Android SDK | `C:\Sdk`（platforms 34/35/36、build-tools 34/35/36） |
| 命令 | `:app:assembleNormalDebug :app:assembleSystemDebug :receiver:assembleDebug --no-daemon` |
| 结果 | **BUILD SUCCESSFUL**（首次 54s；运行期修复后多次增量复验 23~34s 通过），3 个 APK 全部产出，见 §3 |

### 10.2 编译期修复（已合入代码）

| # | 现象 | 根因 | 修复 |
| --- | --- | --- | --- |
| 1 | `Unresolved reference: normalImplementation / systemImplementation`（`app/build.gradle.kts`） | AGP 的 flavor 专属 configuration 是运行时动态创建的，Kotlin DSL 不会生成类型安全访问器 | 改为 `add("normalImplementation", project(":capture-normal"))` / `add("systemImplementation", ...)` |
| 2 | `MotionEvent.obtain(...)` 无匹配重载，连带 `source` / `recycle` 报 unresolved（`core/.../TouchDispatcher.kt`） | 误用了不存在的 10 参数重载；`me` 退化为 ErrorType 后连锁报错 | 改用 12 参数标准重载：`(downTime, eventTime, action, x, y, pressure, size, metaState, xPrecision, yPrecision, deviceId, edgeFlags)` |

网络侧（历史记录）：验证期间全局 Gradle 代理 `127.0.0.1:7899` 曾失效，当时临时在工程级 `gradle.properties` 覆盖为 `50359` 使依赖解析恢复；**该覆盖已从仓库移除**，现在构建不依赖任何机器特定的代理配置，需要代理时按 §1 用命令行传入。

### 10.3 架构约束静态验证

| 检查项 | 结果 |
| --- | --- |
| `:core` 是否反向引用 `app` / `capture-*` / `receiver` | 无匹配 ✅ |
| `app/src/main` 是否出现 `BuildConfig.FLAVOR` 或 flavor 字符串分支 | 无匹配 ✅ |
| 依赖方向 | `:core` 零依赖；`:capture-*`、`:receiver` 只依赖 `:core`；`:app` 依赖 `:core` + flavor 专属 `:capture-*`；`:app` 不依赖 `:receiver` ✅ |
| Manifest 声明类 | `MirrorApp` / `MainActivity` / `MirrorService` / `ConsentActivity` / `BootReceiver` / `ReceiverActivity` 均有对应源码，且随 variant 正确合入 ✅ |
| 形态切换点 | `flavorModule` 由 `src/normal`、`src/system` 各提供一份，`MirrorApp`（main）引用它，两个 variant 均编译通过 ✅ |

> **结论**：「一套代码，两种部署形态」在**编译期已闭环**。切换形态不需要改 `core`、`:receiver`、
> `MirrorService` 或任何上层链路，只替换 `ScreenSource` / `ConsentRepository` / `AppFlowCoordinator`
> 三个 flavor 专属实现；`RecoveryController` 靠 `requiresReconsent` 一处布尔值分流，两种形态共用。
> 运行期已在模拟器完成 G1' → G3（§10.4），剩下未闭环的是**真机验收项**。

---

### 10.4 运行期实测（双雷电模拟器，Android 14 / API 34 / x86_64）

环境：`emulator-5554`（发送端）、`emulator-5556`（接收端），`adb` 34.0.5。
两个实例均为 `ro.build.type=user` / `release-keys`，**无 root、无 platform 签名**。

| 门禁 | 实测结果 | 证据 |
| --- | --- | --- |
| G1' 授权 + FGS | ✅ Android 14 标准 `MediaProjectionPermissionActivity` 弹窗；同意后 `isForeground=true types=00000020` | 截图 + `dumpsys activity services` |
| G2 采集编码 | ✅ VirtualDisplay `ScreenMirror 1600x720@320dpi`；`c2.android.avc.encoder` 输出 SPS/PPS；`mirror.h264` 含 SPS×1 / PPS×1 / IDR×1 / P 帧×33 | `dumpsys display` + NALU 解析 |
| G3 单设备回环 | ✅ RTP 收包 → FU-A 解包 → Annex B 组装 → 软解 → SurfaceView 出图；861 个 AU、pts 单调递增、`decoder output format: video/raw 1600x720` | 「无限镜像隧道」截图 |
| 丢包恢复分支 | ✅ `RtpDepacketizer` 检测 seq 跳变 → 发 `KEYFRAME_REQ` → 发送端 `requestSyncFrame()` | logcat |
| 控制通道 | ✅ 接收端 `TouchSender` 连到发送端 `ControlServer`（TCP 38522） | 中继日志 `ctrl_conns=1` |

**本次实测发现并修复的 3 个运行期 bug**（编译期无法发现，已合入代码）：

| # | 现象 | 根因 | 修复 |
| --- | --- | --- | --- |
| 1 | 启动即 `IllegalStateException: You need to use a Theme.AppCompat theme` | `MainActivity` / `ReceiverActivity` 继承 `AppCompatActivity`，但 Manifest 用平台主题 `@android:style/Theme.Material.Light.NoActionBar` | 两个 Activity 改为 `ComponentActivity`（代码未用任何 AppCompat 专有 API） |
| 2 | `createVirtualDisplay()` 抛 `IllegalStateException: Must register a callback before starting capture` | Android 14 (API 34) Content Recording 强制要求 `registerCallback()` 早于 `createVirtualDisplay()`；原代码把注册放在 `ScreenSession.setOnStopped()`（acquire 返回之后） | 注册提前到 `MediaProjectionSource.acquire()` 内部，用 `AtomicReference` 桥接稍后挂载的 listener；`close()` 时 `unregisterCallback()`；新增 `StopReason.ProjectionStopped` |
| 3 | 接收端 `MediaCodec.configure()` 返回 `ERROR_UNSUPPORTED`，`surfaceCreated` 中断、UDP 收流起不来 | 雷电的 `OMX.qcom.video.decoder.avc` 不支持 `KEY_LOW_LATENCY` config，也不支持输出 Surface 的 `DynamicANWBuffer` | `FrameDecoder` 去掉解码侧 `KEY_LOW_LATENCY`；增加候选解码器回退：默认硬解 configure 失败时改用 `c2.android.*` / `OMX.google.*` 软解（真机走默认，不受影响） |

### 10.5 双模拟器的网络限制（G4 为何改用回环）

雷电多开是 **NAT 隔离**：两个实例 IP 都是 `172.16.1.4/24`，宿主没有到该网段的路由
（`ping 172.16.1.4` 不通），`10.0.2.2` 也不通；只有内部网关 `172.16.1.1` 可达，且
guest 可以主动把 UDP 发到宿主物理网卡 IP。

adb 侧：`forward tcp:X tcp:Y` / `reverse tcp:X tcp:Y` 可用，`forward tcp:X udp:Y` 可用，
但 **host 端不支持 udp listener**（`adb forward udp:...` 报 `unknown socket specification`）；
实测 `tcp → udp` 转发的数据未能稳定送进 guest 的 UDP 38521（接收端启动完整、但零包到达）。

因此本次 G4 用**宿主中继 + adb forward** 只验证到「发送端持续推流（3000+ RTP 包 / 3.4 MB）、
控制通道 TCP 连通」；最终闭环用 **G3 单设备回环**完成（`REMOTE_HOST` / `SENDER_HOST` 临时改
`127.0.0.1`、接收端装到发送端同一实例），绕开 NAT。测试后配置已还原为占位 IP。

真机 / 桥接模式复测 G4：

1. 在雷电多开器开启**桥接模式**（需安装驱动、重启实例），让两个实例拿到同网段不同 IP；或直接用两台真机；
2. 把 `AppConfig.REMOTE_HOST` 填接收端 IP、`ReceiverConfig.SENDER_HOST` 填发送端 IP，重新出包；
3. 按 §4.5 用双屏秒表同框法测延迟，出口按原方案 §14.2 M1。

> `system` 形态在这两个模拟器上**无法验证**：`user` 构建 + 无目标 ROM 的 platform key，
> `CAPTURE_VIDEO_OUTPUT` 不会 granted；`FLAG_SECURE` 采集、锁屏持续、开机自启静默恢复
> 必须在自编译 ROM 的真机上按 §5 复测。
