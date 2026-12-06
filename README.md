# 汉桌面（HanLauncher）

给 **比亚迪汉 DM-i 2022 款 / DiLink 4.0** 做的个人车机桌面。目标效果参考千古桌面、迪粉桌面：

- 流畅、轻量的自定义桌面
- 车辆状态卡片（电量、续航、胎压、档位）
- 应用抽屉 / Dock
- 后续：把地图和红绿灯倒计时投到仪表盘

> 本项目是个人自用工程，不是官方应用。刷机、改车机有风险，测试时请保持车辆处于 P 挡、驻车状态。

---

## 一、当前进度（v0.1 骨架）

已经有的：

- ✅ Kotlin + Jetpack Compose 桌面主页
- ✅ 时钟 / 日期卡片
- ✅ 车辆状态卡片（当前为**假数据**）
- ✅ 应用抽屉（读取车机上所有可启动应用）
- ✅ 底部 Dock + 设置入口
- ✅ `HOME` intent，可被设为默认桌面
- ✅ 全屏悬浮窗兜底服务（设置里可手动启动）
- ✅ 无障碍服务骨架
- ✅ 仪表盘副屏探测 + `Presentation` 投影测试
- ✅ 权限状态 / ADB 授权命令弹窗
- ✅ 一键构建、安装、车机探测脚本

还没做的：

- ⬜ 真实车辆数据（官方 SDK / ADB / OBD）
- ⬜ 媒体卡片接入 `MediaSession`
- ⬜ 壁纸、主题、卡片拖拽排序
- ⬜ 空调、360、方控
- ⬜ 仪表盘真实投屏
- ⬜ 红绿灯倒计时

---

## 二、目录结构

```
byd_dmi22_launcher/
├── app/
│   └── src/main/
│       ├── AndroidManifest.xml
│       ├── java/com/han/launcher/
│       │   ├── MainActivity.kt              # 桌面主 Activity（含 HOME intent）
│       │   ├── LauncherApp.kt               # 全局单例
│       │   ├── BootReceiver.kt              # 开机兜底
│       │   ├── data/
│       │   │   ├── VehicleState.kt          # 车辆状态模型 + 假数据源
│       │   │   └── AppRepository.kt         # 读取已安装应用
│       │   ├── cluster/
│       │   │   └── ClusterProjectionManager.kt  # 副屏探测 / 投影测试
│       │   ├── service/
│       │   │   ├── OverlayDesktopService.kt # 全屏悬浮桌面
│       │   │   └── LauncherAccessibilityService.kt
│       │   ├── ui/
│       │   │   ├── HomeScreen.kt
│       │   │   ├── SettingsDialog.kt
│       │   │   ├── components/Cards.kt
│       │   │   ├── components/AppGrid.kt
│       │   │   └── theme/Theme.kt
│       │   └── util/PermissionUtils.kt
│       └── res/
├── scripts/
│   ├── connect.ps1      # 连接车机 + scrcpy 投屏
│   ├── build.ps1        # 打包
│   ├── install.ps1      # 安装到车机并启动
│   └── probe.ps1        # 导出车机系统信息（分析仪表盘用）
├── gradle/wrapper/      # Gradle Wrapper 已就绪
├── settings.gradle.kts
└── build.gradle.kts
```

---

## 三、电脑环境

只需要：

1. **Android Studio 最新稳定版**（自带 JDK 和 Android SDK）
2. **scrcpy**（可选，强烈建议，用来把车机屏幕投到电脑）
3. 车机和电脑在同一 WiFi，车机 ADB 已开启

第一次打开工程：

1. Android Studio → **Open** → 选择本目录
2. 等待 **Gradle Sync**。首次会下载 Gradle 8.9 和依赖，已经配好腾讯 / 阿里云镜像
3. 如果提示缺少 **SDK 35**，按提示安装即可
4. 先创建一个模拟器（Device Manager → Create Device，选 1920×1080 的平板/手机，API 29 或 34），直接 Run

> 工程使用 `targetSdk = 29`，是**故意的**，为了避开新系统对后台和悬浮窗的限制，不要随手改高。

---

## 四、构建与安装到车机

在项目根目录打开 PowerShell：

```powershell
# 1. 连接车机（换成你车机的 IP）
.\scripts\connect.ps1 -CarIp 192.168.1.50

# 2. 打包 debug APK
.\scripts\build.ps1

# 3. 安装并启动
.\scripts\install.ps1
```

安装包位置：`app\build\outputs\apk\debug\app-debug.apk`

如果 `INSTALL_FAILED_UPDATE_INCOMPATIBLE`：说明旧版本签名不同，先 `adb uninstall com.han.launcher`。

### 设为默认桌面

1. 车机上按 Home 键 → 选择「汉桌面」→ **始终**
2. 如果车机不弹选择框：去 设置 → 应用 → 默认应用 → 主屏幕
3. 如果系统完全不允许第三方桌面，用兜底方案：
   打开汉桌面 → 右下角设置 → **启动悬浮桌面**（需要悬浮窗权限）

回退到千古桌面：按 Home 键选择「千古桌面」→ 始终；或卸载汉桌面。

---

## 五、权限说明

| 权限 | 用途 | 怎么给 |
|---|---|---|
| 悬浮窗 | 兜底覆盖系统桌面 | 设置页按钮跳转 |
| 使用情况访问 | 判断当前前台应用 | ADB `appops` |
| 无障碍 | 监听窗口切换 | 设置页跳转 |
| 自启动 / 极速模式白名单 | 防止被杀 | 车机自带应用管理手动放行 |

ADB 一次性授权：

```powershell
adb shell pm grant com.han.launcher android.permission.READ_LOGS
adb shell pm grant com.han.launcher android.permission.WRITE_SECURE_SETTINGS
adb shell appops set com.han.launcher GET_USAGE_STATS allow
```

---

## 六、关于「地图 / 红绿灯投到仪表盘」

这是整个项目**最难的部分**，比做桌面本身难一个数量级，先说清楚现状：

### 1. 仪表盘是一块独立的 Display

车机主屏和仪表盘通常由 `DisplayManager` 管理为两个 `Display`。普通第三方 APK：

- 可以枚举到副屏（`ClusterCard` 里已经在显示）；
- 但不一定能往副屏画内容。`Presentation` 可能抛 `InvalidDisplayException` / 权限不足；
- 能往副屏投屏的，通常是系统签名应用或 BYD 白名单应用。

先跑：

```powershell
.\scripts\probe.ps1 -CarIp 192.168.x.x
```

重点看 `logs\display.txt` 里的 `DisplayDeviceInfo`：

- 有几个 display？
- 副屏的 `mDisplayId`、分辨率、`FLAG_PRIVATE` / `FLAG_SECURE`
- 车机原生导航（高德）是怎么投上去的

然后打开桌面里的「仪表盘投影」卡片，点「测试」：
- 如果副屏出现红底白字，说明普通应用可以直接 `Presentation`，后面就好办了；
- 如果报权限错误，就必须走系统权限 / BYD 服务。

### 2. 可行的三条路

| 路线 | 做法 | 难度 |
|---|---|---|
| 官方开放平台 | 申请 BYD D++ / DiLink 开发者权限，使用官方 SDK 的仪表/导航接口 | 审核不确定，但最正规 |
| 逆向 BYD 私有服务 | 用 ADB 找 `com.byd.*` 里负责仪表投屏的 service/广播，按其协议发送导航数据 | 高，需逆向 |
| 系统权限 | 让应用获得系统签名/白名单，直接 `Presentation` 到副屏 | 看车机版本，通常不可行 |

社区项目 [`BYDMate`](https://github.com/AndyShaman/BYDMate) 声称在 DiLink 3/5 上实现了「导航投仪表」，可以参考它的思路；车机底层研究可以看 [`byd-dolphin-hacking`](https://github.com/wheregoes/byd-dolphin-hacking)。

### 3. 红绿灯倒计时从哪里来

红绿灯数据本身不在车机系统里，而在导航软件里：

- 高德/百度**车机版**的红绿灯倒计时是它们自己的数据，不对外开放；
- 高德/百度的**导航 SDK** 有交通灯相关能力，但需要商用授权和 Key；
- 备选：自己用导航 SDK 做导航页，获取路口红绿灯信息，再把**这个页面**投到仪表盘；
- 不推荐：用无障碍去读高德界面的文字，脆弱且容易失效。

所以正确顺序是：

```
桌面稳定 → 确认副屏可投影 → 打通 BYD 投屏通道
        → 接入地图 SDK 渲染导航/红绿灯 → 投到副屏
```

**不要一开始就做投屏。** 先让桌面在车上稳定跑一周，再动仪表盘。

---

## 七、性能设计

车机是骁龙 665/690 级别，比手机弱很多，当前骨架已经做了这些：

- 不用实时高斯模糊（Android 10 没有 `RenderEffect`），背景用纯色渐变
- 应用图标统一解码为 96×96，避免大图
- 应用列表用 `LazyVerticalGrid`
- 时钟每秒只更新一个 `Date`，文本每分钟才真正变化
- 车辆数据用 `StateFlow`，后续只让对应卡片重组
- `release` 构建默认不混淆；后续打开 R8 并保留必要类

后续优化方向：静态壁纸缓存、卡片按需刷新、避免整页重组、冷启动白屏优化。

---

## 八、路线图

- **Phase 1（现在）**：桌面 UI、应用启动、默认桌面验证、真机稳定
- **Phase 2**：车辆数据（先 ADB，再官方 SDK）、媒体卡片
- **Phase 3**：壁纸/主题、卡片排序、方控、360 联动
- **Phase 4**：仪表盘投屏 + 导航/红绿灯
- **Phase 5**：语音、行车模式、OTA

---

## 九、常见问题

**Q: Gradle Sync 很慢 / 失败？**
A: 项目已配置阿里云和腾讯镜像。仍失败的话，检查 Android Studio 的 HTTP Proxy，或在 `settings.gradle.kts` 里调整仓库顺序。

**Q: 编译报 `Unsupported class file major version`？**
A: Android Studio 需要 JDK 17+，最新版自带，不要手动换成旧 JDK。

**Q: 车机装不上 / 提示解析包错误？**
A: 确认 `minSdk 26`、ABI 是 arm64-v8a（本项目是纯 Kotlin，没有 native so，正常都能装）。

**Q: 设为默认桌面后怎么回退？**
A: 按 Home 键选千古桌面。如果选择框不出现，用 `adb shell cmd package set-home-activity <包名>/<Activity>`，或直接卸载汉桌面。

**Q: 车辆数据卡片一直是假数据？**
A: 对，`MockVehicleDataSource` 还没接真车。先确认 ADB 能读到数据，再替换实现。

---

## 十、参考

- [比亚迪开放平台 SDK 文档](https://oip.byd.com/uploads/20210824/46cd2d7c2e878b0a1c6b066967e7f6fd.pdf)
- [BYDMate（DiLink 车辆数据 / 分屏 / 仪表投导航）](https://github.com/AndyShaman/BYDMate)
- [byd-dolphin-hacking（车机逆向资料）](https://github.com/wheregoes/byd-dolphin-hacking)
- [迪粉桌面说明](https://www.miktone.com/archives/262.html)

---

## 免责声明

本项目仅用于个人学习与自用。修改车机可能影响部分功能的质保和 OTA；请勿在行驶中操作复杂界面，请勿改动与安全相关的车辆控制逻辑。
