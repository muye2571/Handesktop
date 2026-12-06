# 汉桌面（HanLauncher）

比亚迪 **汉 DM-i 2022 款 / DiLink 4.0（Android 10）** 的个人车机桌面，Kotlin + Jetpack Compose 实现，目标是替掉原车桌面，并把车辆状态、空调、媒体、方向盘按键、自动化都收进一个界面。

> 个人自用工程，不是官方应用。改车机有风险，调试时车辆保持 P 挡驻车。

---

## 一、当前状态

**能用，已上车跑过，但仪表红绿灯没通。** 目前是 v0.1 阶段最后一段：主要功能都在，剩几个硬骨头卡在 BYD 的权限和第三方 SDK 授权上。

### 已实车验证通过

| 功能 | 说明 |
|---|---|
| 桌面主界面 | 时钟/日期、车辆卡片、应用抽屉、底部 Dock，可设为默认桌面 |
| 全局顶栏/底栏 | 用无障碍悬浮窗（type 2032）盖在原车系统栏之上，原车系统栏不隐藏，应用正常让位 |
| 电池健康 | 走千古式电池探针：SOH 99%、压差 5mV、均温 22.0℃、电芯 3274/3268mV、小电瓶 13.8V、SOC 63% |
| 车内温度 | `BYDAutoDeviceManager.getInt(1000, 0x3d800030)` → 23℃，顶栏显示「内 23°C 外 21°C」 |
| 行车记录仪状态 | 改读 `getDrivingRecorderSwitchState()` / `sys.byd.cdr_recording`，录制中图标正常 |
| 方向盘按键 | 物理滚轮按下（293）切歌/播放暂停已验证；291/292 能正常收到 |
| 5G / 信号条 | `type=20` 判定 5G，图标间距已压缩 |
| 高德广播接收 | 模拟 `KEY_TYPE=60073` 广播能被 app 收到（真实高德不发给我们，见下文） |

### 已实现、但还没实车确认

- 360 视角方向盘切换（按千古桌面的节点点击方案重写，未在 360 界面实测）
- 「正在运行」列表实时刷新（2.5s 轮询）与「结束运行」
- 软件键二次按下关闭面板
- 顶栏/底栏在特定包（原车桌面、汉桌面自身、Launcher3、SystemUI）下自动隐藏
- 行程页、通知面板、调试 HUD、自动化非 BOOT 触发
- **启动后自动打开应用**：设置里可指定应用（默认 QQ 音乐）、多少秒后打开、多少秒后回桌面
- **红绿灯 → 仪表媒体位**：走 `AudioManager.setPlayMediaInfo`（原车显示节目名那块），不再依赖 `sendMusicName`；数据仍受下面红绿灯阻塞限制
- **顶栏温度**改成温度计图标 + 按车内温度变色（绿=舒适、红=偏高、蓝=偏低）
- **UI 改版**：设置页和软件管家改成全屏页面，顶底栏压缩到 36dp / 52dp

### 已确认阻塞

| 问题 | 现状 |
|---|---|
| **仪表红绿灯** | 原生 SDK `nativeInit=true version=2.0.13`、GPS 正常，但 `nativeUpdateGeoPos=false`、`status=2 (RET_NOT_INIT)`，拿不到灯数据 |
| **高德红绿灯广播** | 车机高德发的是 `pkg=com.example.amapservice` 定向广播，第三方 app 收不到；只有手动 `am broadcast` 模拟才通 |
| **发动机转速** | `getEngineSpeed()` 恒返回 8191（无效哨兵），`autoservice` 走 CanFD `0x14400012` 也是 `0x1FFF` |
| **无障碍服务** | 反复安装/force-stop 后会出现「已启用但未绑定」，toggle、WakeActivity、切前台都没救回来，需重启车机 |

---

## 二、环境要求

| 项 | 值 |
|---|---|
| JDK | 21（`D:/ai_work/tools/jdk-21.0.13.1+2`），Gradle 8.9 不支持 JDK 25 |
| Android SDK | compileSdk 35 |
| Gradle / AGP / Kotlin | 8.9 / 8.7.3 / 2.0.21 |
| minSdk / targetSdk | 26 / **29（故意钉住，不要改高）** |

`targetSdk = 29` 是为了绕开新系统对后台服务、悬浮窗的限制，改高会直接导致覆盖悬浮窗失效。

### 构建

```powershell
$env:JAVA_HOME = "D:\ai_work\tools\jdk-21.0.13.1+2"
$env:PATH = "$env:JAVA_HOME\bin;$env:PATH"
.\gradlew.bat assembleDebug
```

> ⚠️ `gradlew` 启动器只认 `JAVA_HOME`，不读 `gradle.properties` 里的 `org.gradle.java.home`（那个是给 Gradle 守护进程用的）。不设 `JAVA_HOME` 会直接报 `No 'java' command could be found`。

产物：`app\build\outputs\apk\debug\app-debug.apk`（约 18 MB，含壁纸和图标资源）。

---

## 三、上车部署

车机 ADB 走无线调试，默认 `5555` 端口：

```powershell
# 1. 连接（会顺带拉起 scrcpy 投屏）
.\scripts\connect.ps1 -CarIp 10.246.129.77

# 2. 打包
.\scripts\build.ps1

# 3. 安装并启动
.\scripts\install.ps1

# 4. 装完给 app 一次前台，让 BYD 的 ssc_skip 放行无障碍/通知服务绑定
adb shell am start -n com.han.launcher/.WakeActivity
```

`adb` 一般在 `C:\Users\<你>\AppData\Local\Android\Sdk\platform-tools\adb.exe`，脚本会自动找。

**关于 WakeActivity**：BYD 的 `ssc_skip` 机制会在安装/强停后阻止系统绑定无障碍和通知监听服务，必须让 app 有一次真实前台 Activity 才解除。`WakeActivity` 是透明的、1.5 秒自动 finish，专门用来触发这个时机。

**回退**：按 Home 选「千古桌面」，或 `adb uninstall com.han.launcher`。

---

## 四、目录结构

```
byd_dmi22_launcher/
├── app/
│   ├── build.gradle.kts
│   ├── libs/
│   │   ├── byd-stubs.jar          # BYD framework 方法桩，compileOnly 不进 APK
│   │   └── stub-src/              # 桩的源码，改符号时对照用
│   └── src/main/
│       ├── AndroidManifest.xml
│       ├── assets/wallpaper.jpg
│       ├── java/com/han/launcher/
│       │   ├── MainActivity.kt / LauncherApp.kt / BootReceiver.kt / WakeActivity.kt
│       │   ├── data/              # 车辆数据、BYD 设备封装、自动化、诊断
│       │   ├── service/           # 悬浮桌面 / 全局顶底栏 / 无障碍 / 媒体监听 / 调试 HUD
│       │   ├── ui/                # Compose 界面（HomeScreen、Cards、TaskPanel、Settings…）
│       │   └── util/
│       ├── java/com/xlsyn/light/  # 原生红绿灯 SDK 的 JNI 包装（需要 liblight.so）
│       └── res/
├── scripts/                       # 连接 / 构建 / 安装 / 车机探测
├── gradle/wrapper/
└── README.md
```

代码量：约 70 个 Kotlin 文件、1.1 万行。

### 重要：`liblight.so` 不在仓库里

`app/src/main/jniLibs/arm64-v8a/liblight.so`（约 390 KB）是从「迪友桌面」提取的第三方原生库，**出于版权考虑没有入库**，`.gitignore` 里已排除。

没有它，工程照样能编译通过（`LightHandler` 的 `System.loadLibrary` 在 `LightSdkManager` 的 try 块里，失败只打日志），但红绿灯功能跑不起来。

自己用的话，把文件放回原位即可：

```
app/src/main/jniLibs/arm64-v8a/liblight.so
```

---

## 五、关键实现说明

### 1. BYD framework 反射

BYD 把车辆控制做成了系统 framework 里的隐藏类（`android.hardware.bydauto.*`、`BYDAutoDeviceManager` 等）。普通 app 拿不到系统签名，所以这里走两条路：

- `BypassContext`：包装 Context，让 BYD 的权限检查方法认为自己有权限；
- `byd-stubs.jar`：`compileOnly` 引入的方法签名桩，保证能编译，运行时反射调用系统里的真实类。

所有对 BYD 的调用都做了 `runCatching` 兜底，车机版本差异不会直接崩。

### 2. 全局顶栏 / 底栏

`OverlayBarsService` 700ms 轮询前台包名决定显示，隐藏名单：`com.han.launcher`、`com.byd.qiangu.launcher`、`com.android.launcher3`、`com.android.systemui`。

**窗口类型是关键**：先用 `TYPE_ACCESSIBILITY_OVERLAY`（2032），由无障碍服务 `LauncherAccessibilityService.addOverlayWindow()` 挂载 —— 这是从千古桌面 APK 里反出来的做法（它的 dex 里在 `ViewManager.addView` 前有 `const/16 #int 2032`）。这种窗口层级在系统栏之上，所以：

- **不需要**隐藏原车系统栏，应用照旧按系统栏留边，不会被我们的栏盖住；
- 只有无障碍服务没连上时才退化成 `TYPE_APPLICATION_OVERLAY` + `policy_control immersive.full=*`（老方案，会把应用内容顶到全屏然后被盖）。

尺寸和原车像素对齐：顶栏 32dp（48px）、底栏 60dp（90px）。顶栏只圆上面两角、底栏只圆下面两角，圆角缺口用纯黑填充。

> 历史坑：`TYPE_APPLICATION_OVERLAY` 的层级低于 SystemUI 的状态栏/导航栏，所以老方案只能先把系统栏藏掉，代价是应用重排成全屏、顶部被压掉一条。别改回去。

### 3. 车辆数据来源

| 数据 | 通道 |
|---|---|
| SOC / 车速 / 档位 / 胎压 | `BYDAutoDeviceManager` 反射 getter |
| 电芯电压 / SOH / 电池温度 | `service call autoservice 5 i32 <device> i32 <fid>`（千古探针同款，DEVICE_STAT=1014） |
| 车内温度 | `getInt(1000, 0x3d800030)` |
| 空调 / 座椅 | `BydAcDevice`、`BydCabinDevice` |

autoservice 的原始值约定：温度 raw-40，转速无效值 `8191` / `0x1FFF`。

### 4. 原生红绿灯 SDK（未打通）

从迪友桌面提取了 `liblight.so` + `com.xlsyn.light` 全套类，AK 解出来是 `lL3viedKZnO0RjTcuTR7QMO6`，deviceUid 用车机 `ril.imei`。

实车日志：

```
nativeInit=true version=2.0.13
loc lat=30.190044 lon=120.164106 update=false
status=2 cross=0
```

初始化成功、GPS 有定位，但 `nativeUpdateGeoPos` 返回 false、`status=2` 一直不消失（代码里每 15 秒重试一次 init）。`ping tli.mojoxing.com` 通，80/443/8080 端口 curl 全失败。

**判断**：原生库会读 APK 签名，AK 很可能绑定迪友桌面的包名/BYD 测试证书，换到汉桌面的 debug 签名后被服务端拒绝。这是授权问题，不是参数问题。

**不要尝试绕过激活**。两条正路：向 SDK 厂商申请汉桌面专用 AK，或改走无障碍读高德导航 UI 的红绿灯读秒（脆弱但可行）。

### 5. 方向盘按键

无障碍服务开了 `canRequestFilterKeyEvents` 拦截按键：

| 键 | 码 | 行为 |
|---|---|---|
| 滚轮按下 | 293 | 播放/暂停，**所有场景生效**（在 360 界面里也生效） |
| 上一曲 / 下一曲 | 88 / 87 | 在 360 界面内映射成左/右视角 |

360 的切换不是发按键，而是按 `com.byd.avc` 的 view id（`hc_front_2d_button` 等）找节点点击，失败再退到 `dispatchGesture` 点中心。

### 6. 自动化

`WHEN → AND → THEN` 规则模型（借鉴 BYDMate），触发源有开机、挂 D 档、开始充电、电量阈值、车内温度、定时；动作有启动应用、开关空调、导航回家/公司、提示。规则存本地 JSON，日志在自动化面板里。

---

## 六、已知问题与待办

按优先级：

1. **恢复无障碍绑定** — 重启车机后重新启用；或清除无障碍服务状态再开。没它 360 方控全废。
2. **验证 360 节点点击** — 打开 360，按滚轮/上一曲，看 `HanWheel: 360 ... clicked=true`。
3. **红绿灯选型** — 优先申请原生 SDK 专用 AK；同时做无障碍读高德的兜底实现。
4. **发动机转速** — `getEngineState()` 改用 `getDeclaredMethod` 并打印失败原因，等发动机真正启动时抓 buffer；目前判断非 BYD 签名应用基本拿不到。
5. **补测** — 正在运行/结束运行、软件键关闭、行程页、通知面板、调试 HUD、自动化非 BOOT 触发。
6. **仪表投文字** — 通道已验证：`BYDAutoInstrumentDevice.sendMusicSource()` + `sendMusicState(MUSIC_PLAY)` + `sendMusicName(String)`，实车能显示「红灯 32s」和歌名。注意 `AudioManager` / `BYDAutoMultimediaDevice` 的 `setPlayMediaInfo` 写的是系统媒体信息，仪表不认。

### 「结束运行」真正的强停做不了

`killBackgroundProcesses` 只能杀后台进程，任务栈还在（图标消失但任务没消失）。想和原车最近任务一样真关掉，需要 `ActivityManager.forceStopPackage`：

- 它要求 `FORCE_STOP_PACKAGES` 权限，车机 `pm grant` 直接拒绝（`not a changeable permission type`）；
- **迪友桌面**能用，是因为它有 BYD 测试证书；**千古桌面**能用，是因为它直接跑 `am force-stop <pkg>`（拆包见 dex 字符串），说明它拿到了 shell/root。

可选替代：用无障碍打开最近任务点「清除全部」（只能一次清所有）。

---

## 七、归档与文档

每次上车的完整记录（APK、源码包、日志、截图、devlog）都放在 `D:\ai_work\log\`，命名格式 `hanlauncher-*-YYYY-MM-DD-vNN.*`，不在本仓库里。

参考资料（社区逆向成果）：

- [BYDMate](https://github.com/AndyShaman/BYDMate) — DiLink 车辆数据 / 分屏 / 仪表投导航
- [byd-dolphin-hacking](https://github.com/wheregoes/byd-dolphin-hacking) — 车机底层研究
- 比亚迪开放平台 SDK 文档（oip.byd.com）

---

## 八、免责声明

本项目仅用于个人学习和自用，与比亚迪官方无关。修改车机可能影响质保和 OTA。请勿在行驶中操作复杂界面，请勿改动与安全相关的车辆控制逻辑。仓库中的 `byd-stubs.jar`、`liblight.so` 等第三方产物版权归原厂所有，仅供本地逆向研究。
