# 耗电透视

看清安卓手机的电耗在哪里：哪个应用在后台耗电、谁在熄屏时叫醒手机、哪些应用不受系统省电机制约束。界面按小米 HyperOS 4 的风格设计，直板机和折叠屏都能用。

当前版本 2.5.0，支持 Android 13 及以上的 ARM64 手机。界面有中文和英文，跟着系统语言走：系统语言是中文就显示中文，其他语言都显示英文。系统设置里有“应用语言”的话，也可以单独给它选。

> **English:** Battery Lens (耗电透视) shows where your Android phone's battery goes: which apps drain it in the background, what wakes the phone while the screen is off, and which apps are exempt from the system's power-saving rules. The app is available in Chinese and English and follows your system language (or the language you pick for it under App languages in Settings). It needs Android 13 or later on an ARM64 phone. The rest of this README is in Chinese.

| 概览 | 应用 | 时间线 | 系统 |
| --- | --- | --- | --- |
| ![概览](docs/overview.png) | ![应用](docs/apps.png) | ![时间线](docs/timeline.png) | ![系统](docs/system.png) |

![折叠屏内屏，深色](docs/foldable-dark.png)

截图由电脑预览生成，应用和数值都是编的示例数据。

## 功能

- **概览**：这一轮用了多少电，前台、屏幕、后台各占多少，最该留意的几个应用。
- **应用**：每个应用的耗电、唤醒、闹钟、唤醒锁、后台任务、流量、进程，以及它拿到了哪些省电豁免。
- **时间线**：电量变化、亮屏、熄屏时处理器醒着和充电的时段，可以只看其中一段。
- **系统**：电池温度和走势，各种休眠状态的时长和放电量，硬件耗电，唤醒原因。
- **自动刷新**：打开应用时刷新，也可以在后台定时刷新。有的系统会冻结后台应用，那时要打开应用才会刷新。

## 怎么读到数据

普通应用读不到系统的耗电统计，需要下面任意一种方式放行：

| 方式 | 说明 |
| --- | --- |
| 无线调试 | 应用自己完成配对和连接，不用电脑、Shizuku 或 root |
| Shizuku | 已经装了 Shizuku 的话，授权一次就能用 |
| root | 选了才会请求，之后打开应用直接用；后台不用它读 |

应用只执行 [Commands.kt](src/common/kotlin/local/powerexempt/data/Commands.kt) 里写死的只读查询，不改系统设置，也不替你限制应用。联网权限只用来连接本机的无线调试，数据不离开手机。

各厂商、各系统版本能返回的数据不同。数字前有“≈”的是应用按进程的 CPU 时间或系统功耗表推算的，算法写在应用的“说明与设置”里。

## 在 Windows 上构建

需要 Windows x64、Python 3.11 以上、JDK 21 和 Git for Windows。工程直接调用 Kotlin 编译器、AAPT2、R8 和 apksig，不用 Android Studio、Gradle 或 Android SDK。

先把 `POWER_JDK` 指向 JDK 21 的根目录，再下载依赖。依赖约 660 MB，来自 Maven Central、Google Maven 和 Google Fonts，每个文件都按 `tools/deps.sha256` 核对。只需下载一次，之后构建和测试都不联网。

~~~powershell
$env:POWER_JDK = 'C:\path\to\jdk-21'
py tools/run.py fetch
py tools/run.py check
py tools/run.py unsigned
~~~

| 任务 | 执行结果 |
| --- | --- |
| `fetch` | 下载缺少的依赖并核对 |
| `deps` | 只核对依赖 |
| `check` | 编译桌面端，检查解析、图表、配色、返回和折叠 |
| `preview` | 把界面渲染成图片，放在 `build/shots/`。后面可以跟编号，例如 `preview 42- 90-` |
| `unsigned` | 生成 `build/android/unsigned.apk`，没有签名，不能直接安装 |
| `test` | 依次运行桌面检查、未签名构建、Robolectric 和压缩后测试 |
| `release` | 在工程根目录生成签名的安装包，需要下面的签名文件 |
| `all` | 与 `test` 相同，构建环节带签名 |

预览和测试默认都是中文界面。想看英文排版，先设 `$env:PREVIEW_LANG='en'` 再跑 `preview`。

Git Bash 装在别处时，用 `POWER_BASH` 指向它的 `bin/bash.exe`。内存较少时可以设 `$env:POWER_ROBO_JOBS='2'`，默认同时跑 5 组。

### 签名

仓库不含签名密钥。要生成能安装的包，先建一个自己的密钥，别名必须是 `powerexempt`：

~~~powershell
New-Item -ItemType Directory signing
& "$env:POWER_JDK\bin\keytool.exe" -genkeypair -alias powerexempt -keyalg RSA -keysize 3072 -validity 10000 -storetype PKCS12 -keystore signing\powerexempt.p12
~~~

再把密码存进 `signing\password.txt`，然后运行 `py tools/run.py release`。密钥放在别处时，用 `POWER_SIGNING_DIR` 指定目录。签名不同的包不能互相覆盖安装。

`signing/` 不会被 git 收录，请自己备份：丢了就没法给已经装好的应用升级。

## 工程导览

| 位置 | 内容 |
| --- | --- |
| `src/common/kotlin/local/powerexempt/data` | 只读查询、耗电模型，历史和闹钟的解析 |
| `src/common/kotlin/local/powerexempt/ui` | 手机与电脑预览共用的页面、玻璃材质、图表和折叠布局 |
| `src/common/kotlin/local/powerexempt/adb` | 内置无线调试的配对、密钥和连接，不依赖安卓接口 |
| `src/android` | 清单、图标、Activity、配对服务，三种读取方式，后台读取服务 `Resident` 和定时刷新 `RefreshJob` |
| `src/desktop` | 示例数据、界面渲染与自动检查 |
| `src/robo` | Robolectric 测试、模拟命令和压缩后测试 |
| `tools` | 依赖下载、编译、打包、签名和测试脚本 |

所有测试默认只用 `Sample.kt` 里编的数据，不连接手机。

界面文字直接写在代码里：`tr("中文", "English")`，中文在前、英文在后，显示哪一句由 `data/Lang.kt` 按系统语言决定。加新文案时两种语言一起写。应用名在 `src/android/res/values`（英文）和 `values-zh`（中文）。

## 许可证

本项目以 [GPL-3.0](LICENSE) 发布，Copyright (C) 2026 iroha1145。可以自由使用、修改和再发布，也可以商用；发布修改版或安装包时，要同样以 GPL-3.0 提供完整源码。软件按现状提供，不作任何担保。

用到的主要开源项目：[Miuix](https://github.com/compose-miuix-ui/miuix)、[Compose Multiplatform](https://github.com/JetBrains/compose-multiplatform)、[Shizuku API](https://github.com/RikkaApps/Shizuku-API)、[Robolectric](https://github.com/robolectric/robolectric)。它们和预览字体 Noto Sans SC 各自沿用原来的许可证。
