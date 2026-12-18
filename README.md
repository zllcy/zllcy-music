<p align="center">
  <img src="docs/images/logo.png" width="88" alt="ZLLCY MUSIC 应用图标">
</p>

<h1 align="center">ZLLCY MUSIC</h1>

<p align="center">
  多端音乐播放器 · 支持 Windows 桌面端与 Android 客户端<br>
  本地 / WebDAV 曲库 · 远程流式播放 · LRC 歌词同步 · 浅色 / 深色 / 跟随系统主题
</p>

<p align="center">
  <img alt="Java 21" src="https://img.shields.io/badge/Java-21-ED8B00?style=flat-square&logo=openjdk&logoColor=white">
  <img alt="JavaFX 21.0.2" src="https://img.shields.io/badge/JavaFX-21.0.2-5A29E4?style=flat-square">
  <img alt="Maven 3.6+" src="https://img.shields.io/badge/Maven-3.6%2B-C71A36?style=flat-square&logo=apachemaven&logoColor=white">
  <img alt="Platform Windows" src="https://img.shields.io/badge/Platform-Windows-0078D4?style=flat-square&logo=windows&logoColor=white">
  <img alt="Android 8.0+" src="https://img.shields.io/badge/Android-8.0%2B-3DDC84?style=flat-square&logo=android&logoColor=white">
</p>

ZLLCY MUSIC 是一款支持 Windows 桌面端与 Android 端的跨平台音乐播放器，两端共享核心逻辑，界面与播放能力按平台分别适配。桌面端采用 Apple Music 风格的三栏布局与 Windows 原生标题栏；Android 端提供迷你播放栏、全屏歌词页与前台播放服务。两端均支持本地与 WebDAV（NAS / OpenList）曲库扫描、元数据与 LRC 歌词刮削、远程边下边播，以及浅色 / 深色 / 跟随系统主题。

## 界面预览

<p align="center">
  <a href="docs/images/preview.png">
    <img src="docs/images/preview.png" width="100%" alt="ZLLCY MUSIC 桌面端首页与 Android 端首页、歌词页界面预览">
  </a>
</p>

<p align="center"><sub>桌面端首页（左）与 Android 端首页、歌词页（右），均为深色模式；点击图片可查看大图</sub></p>

## 功能特性

### 曲库来源

- **本地曲库刮削**：递归扫描音乐目录，读取标题、歌手、专辑、时长和内嵌封面；扫描结果缓存到本地，后续启动无需重复解析。桌面端直接选择本地文件夹；Android 端通过系统文件夹选择器（SAF）授权并持久保留读取权限，递归扫描音频、同名 LRC 与封面图片。
- **WebDAV 远程曲库**：两端均可在应用内填写服务器地址、音乐根目录和 Basic Auth 账号密码，连接 NAS；夸克网盘等存储可通过 OpenList 挂载为 WebDAV。支持「测试连接」、目录递归扫描、独立的远程曲库缓存、远程边下边播，以及音频缓存大小显示与清理。
- **远程元数据刮削**：扫描 WebDAV 时通过 HTTP Range 只下载每首歌开头的一小段标签，读取专辑、时长和内嵌封面；同时配对同目录 LRC、同名图片和文件夹封面。未变化的歌曲再次扫描时直接复用缓存。

### 播放体验

- **远程流式播放**：远程歌曲采用边下边播，后台持续下载到本地缓存，完整下载后再次播放无需重新下载。缓存总大小上限为 2 GB，超出后优先淘汰最久未播放的文件，设置中可查看并清理（正在播放歌曲的缓存会保留）。
- **多格式播放**：桌面端 MP3、M4A、M4B、AAC、WAV、AIFF 由 JavaFX Media 直接播放，本地 FLAC 由内置解码器直接输出 PCM（支持 16/24-bit），不生成转码缓存；文件后缀写错时也会按真实格式播放。Android 端由系统 `MediaPlayer` 直接播放 MP3、M4A、M4B、AAC、WAV、AIFF、FLAC（本地 SAF 与 WebDAV）。OGG、OPUS、WMA 两端均可刮削和展示，但暂时无法播放并会给出提示。
- **三种播放模式**：播放栏用一个按钮在随机播放、循环播放、单曲循环之间切换，默认随机播放；当前模式会自动保存。
- **LRC 歌词同步**：按「同目录 + 同名」自动配对歌词，本地和 WebDAV 均支持；支持一行多个时间戳、`[offset:]` 偏移和逐字时间标签，播放时自动滚动并高亮当前行。Android 端当前行居中高亮，手动滑动后 3.5 秒恢复跟随，点击同步歌词行可跳转进度。
- **我喜欢的**：播放时点击播放栏右侧的爱心按钮即可收藏或取消收藏；「我喜欢的」集中展示收藏歌曲，重新刮削资料库后收藏仍会保留。
- **后台播放与系统媒体控制（Android 端）**：前台播放服务 + 媒体通知（上一首 / 播放暂停 / 下一首 / 停止）、系统 MediaSession（蓝牙耳机等媒体按键）、拔出耳机自动暂停。

### 界面与维护

- **Apple 风格界面**：桌面端采用三栏布局与 Windows 原生标题栏，标题栏和窗口边框跟随浅色 / 深色主题；Android 端沿用相同的深色 / 浅色配色（与桌面端 `app.css` 对齐），适配 Android 15 边到边显示、预测性返回手势和运行时通知权限。两端均支持浅色、深色或跟随系统主题，主题和音量会自动保存。
- **曲库视图与搜索**：提供「全部歌曲」「我喜欢的」「最近添加」「有歌词」「无歌词」视图，桌面端在侧栏切换，Android 端在顶部标签切换；支持按标题、歌手、专辑搜索（Android 端同时支持文件名），「无歌词」可用于快速找出缺少 LRC 的歌曲。
- **定时扫描**：设置中可自定义扫描周期和单位（分钟 / 小时 / 天），修改后立即生效，填 0 可关闭；界面会显示下次扫描时间，正在扫描或设置面板打开时会跳过本次。桌面端在应用关闭期间超过该时间后，下次打开会自动扫描并刷新时间。
- **自动更新**：桌面端启动后自动检查 GitHub Releases，设置中可下载、校验并重启完成更新，失败自动回滚，不影响用户数据；Android 端在设置中「检查更新」后可在应用内直接下载并拉起系统安装器完成更新（首次需允许安装未知应用），不影响用户数据。

### 打包分发

- **Windows 便携包**：提供 jpackage 打包脚本，一条命令生成内置 Java 运行时的免安装 exe、ZIP 和可选安装包。
- **Android 测试签名 APK**：提供 `package\package-android.cmd` 打包脚本，生成 `dist\ZLLCY-MUSIC-<版本>-android-universal.apk`（发布版非调试，使用仓库内自建测试签名，可直接安装）；也可用 Gradle 的 `:app:assembleRelease` / `:app:installRelease` 构建，版本号从根目录 `pom.xml` 同步。

## 下载安装

前往 [GitHub Releases](https://github.com/zllcy/zllcy-music/releases) 下载最新版本，按平台选择对应文件：

| 平台 | 系统要求 | 下载文件 |
| --- | --- | --- |
| Windows | Windows 10 / 11 x64 | `ZLLCY-MUSIC-<版本>-windows-x64.zip` |
| Android | Android 8.0（API 26）及以上 | `ZLLCY-MUSIC-<版本>-android-universal.apk` |

### Windows 桌面端

1. 下载 `ZLLCY-MUSIC-<版本>-windows-x64.zip` 并解压到任意目录；
2. 双击解压目录中的 `ZLLCY MUSIC.exe` 启动，压缩包已自带 Java 运行时，无需安装 JDK、JavaFX 或其他依赖；
3. 如需桌面入口，可右键 `ZLLCY MUSIC.exe` 创建快捷方式并放到桌面；
4. 升级方式：在应用「设置 → 自动更新」中下载并重启更新，也可以下载新版压缩包手动替换；配置、收藏和缓存保存在 `%USERPROFILE%\.zllcy-music`，不会丢失。

首次启动时如果 Windows SmartScreen 提示「未知发布者」，请确认文件来自本项目的 Releases 页面，然后选择「更多信息」→「仍要运行」。

启动后按下方「使用」章节配置本地音乐文件夹或 WebDAV 曲库即可。

### Android 端

1. 下载 `ZLLCY-MUSIC-<版本>-android-universal.apk`，传到手机后点击安装；也可以通过 `adb install "ZLLCY-MUSIC-<版本>-android-universal.apk"` 安装；
2. 首次安装时需在系统提示中允许当前应用（浏览器或文件管理器）「安装未知应用」；
3. 安装完成后打开应用，按下方「使用」章节的 Android 端说明配置本地文件夹或 WebDAV 曲库；
4. 升级方式：在应用「设置 → 自动更新 → 检查更新」中直接下载新版本并拉起系统安装器，或手动安装新版 APK；配置、收藏和缓存保存在应用私有目录，不会丢失。

APK 为通用包，单个文件支持所有 CPU 架构。若手机曾安装早期调试版，由于签名不同需先卸载旧版再安装，可用 `adb uninstall -k com.zllcy.music` 尝试保留应用数据。Android 13 及以上首次播放时会请求通知权限，用于显示媒体通知。

## 环境要求

### 桌面端

仅从源码运行或自行打包桌面端时需要：

- JDK 21
- Maven 3.6+

### Android 端

Android 端使用独立的 Gradle 工程构建（minSdk 26 / compileSdk 与 targetSdk 35），不参与 Maven 构建，需要：

- JDK 17 或 21（Gradle JDK）
- Android SDK：Platform 35、Build-Tools 35.0.0、Platform-Tools；真机或模拟器需要 Emulator 与 API 35 系统镜像
- 安装了官方 Android 插件的 IntelliJ IDEA，或命令行 `gradlew`（Gradle Wrapper 8.14.3、AGP 8.7.3）

## 从源码运行

项目为 Maven 多模块 + Android 独立 Gradle 工程：`core` 是桌面端与 Android 端共用的纯 Java 核心，`desktop` 是 JavaFX 桌面客户端，`android/` 是 Android 客户端。

### 桌面端

首次运行或修改 `core` 后，先把模块安装到本地仓库，再启动桌面端：

```bash
git clone https://github.com/zllcy/zllcy-music.git
cd zllcy-music
mvn -DskipTests install
mvn -pl desktop javafx:run
```

Windows 上如果 `JAVA_HOME` 指向的不是 JDK 21，请先切换：

```bat
set JAVA_HOME=C:\Program Files\Java\jdk-21
mvn -DskipTests install
mvn -pl desktop javafx:run
```

### Android 端

Android 端是独立的 Gradle 工程，用 IDEA 打开仓库下的 `android/` 目录（只打开仓库根目录会按 Maven 桌面工程加载）。

1. 安装官方 Android 插件：`Settings > Plugins > Marketplace` 搜索 **Android**（JetBrains，插件 ID `org.jetbrains.android`），安装后重启 IDEA。
2. 准备 Android SDK（Platform 35、Build-Tools 35.0.0、Platform-Tools）以及真机或模拟器：
   - 真机：开启开发者选项和 USB 调试，连接后确认 `adb devices` 能看到设备；
   - 模拟器：在 `Tools > Android > Device Manager` 中安装 Emulator 和 API 35 系统镜像并创建 AVD；
   - SDK 管理入口在 `Tools > Android > SDK Manager`，可设置 Android SDK Location 并安装缺失组件。没有 SDK Manager 时，可下载 Android 官方 **Command line tools only** 压缩包解压到 `%ANDROID_HOME%\cmdline-tools\latest`，再执行：
     ```bat
     set ANDROID_HOME=%LOCALAPPDATA%\Android\Sdk
     "%ANDROID_HOME%\cmdline-tools\latest\bin\sdkmanager.bat" "platform-tools" "platforms;android-35" "build-tools;35.0.0"
     "%ANDROID_HOME%\cmdline-tools\latest\bin\sdkmanager.bat" --licenses
     ```
     模拟器还需要 `emulator` 与 `system-images;android-35;google_apis;x86_64`，再用 `avdmanager.bat` 创建 AVD。如果 IDEA 没有自动配置 SDK 路径，可创建已被 Git 忽略的 `android/local.properties`，写入 `sdk.dir=C\:\\Android\\Sdk`（按实际 SDK 路径替换）。
3. 在 IDEA 中 `File > Open` 选择 `android/` 目录，等待 Gradle 同步（首次需联网下载 AGP 8.7.3 等依赖）。在 `Settings > Build, Execution, Deployment > Build Tools > Gradle` 中把 **Gradle JDK** 设为 JDK 17 或 21，Gradle 使用项目自带的 Wrapper（8.14.3）。
4. 同步完成后运行配置里会出现 `app`，选择已连接的设备或模拟器后点击 **Run**（`Shift+F10`）启动，或点击 **Debug**（`Shift+F9`）调试。可在 `MainActivity.onCreate` 或 `core/src/main/java` 中的核心类打断点。
5. 命令行方式：
   ```bat
   cd android
   .\gradlew.bat :app:assembleRelease
   .\gradlew.bat :app:installRelease
   adb shell am start -n com.zllcy.music/com.zllcy.music.android.MainActivity
   ```
   发布版 APK 输出在 `android/app/build/outputs/apk/release/app-release.apk`（使用仓库内自建测试签名，可直接安装），应用版本号从根目录 `pom.xml` 同步。

## 使用

### 桌面端

1. 点击右上角设置按钮（或按 `Ctrl+,`），在「音乐来源」中选择「本地文件夹」或「WebDAV」。
2. 本地来源：选择音乐文件夹后点击「重新扫描」。
3. WebDAV 来源：填写服务器地址、音乐根目录、用户名和密码，先点「测试连接」，确认后点「保存并扫描」。地址若会先跳转到登录页，请改用跳转后的最终服务器地址；只支持标准 WebDAV + Basic Auth。区域下方会显示当前音频缓存大小，可点击「清理缓存」释放空间，正在播放歌曲的缓存会保留。
4. 双击歌曲开始播放；再次双击或按底部的播放 / 暂停按钮控制播放。远程歌曲会先播放开头，下载在后台继续。
5. 点击底部播放栏左侧的模式按钮，可在「随机播放 → 循环播放 → 单曲循环」之间切换，默认随机播放。
6. 左侧可切换「全部歌曲」「我喜欢的」「最近添加」「有歌词」「无歌词」，顶部搜索框支持按标题、歌手、专辑过滤；「无歌词」视图可用于快速找出缺少 LRC 的歌曲，方便补全或清理。
7. 右侧歌词会跟随播放进度自动滚动并高亮当前行；用鼠标滚轮手动浏览后，自动跟随会暂停 3.5 秒。
8. 右上角的太阳 / 月亮开关可即时切换浅色 / 深色主题；按 `Ctrl+,` 打开设置，还可选择「跟随系统」以自动跟随 Windows 深浅色设置。
9. 设置面板的「定时扫描」可填写任意周期数字并选择分钟 / 小时 / 天，修改后立即生效，填写 0 可关闭；同一行会显示下次扫描时间，应用关闭期间超过该时间后，下次打开会自动扫描并刷新时间。
10. 设置面板的「自动更新」可手动检查并下载更新，下载校验后点击「重启并更新」即可；打包版启动后自动检查，开发模式仅支持检查版本。

### Android 端

1. 设置「音乐来源」中选择「本地文件夹」或「WebDAV」。本地文件夹通过系统文件夹选择器（SAF）授权后点击「重新扫描」；WebDAV 填写服务器地址、音乐根目录、用户名和密码，先点「测试连接」，确认后点「保存并扫描」（只支持标准 WebDAV + Basic Auth，地址若会先跳转到登录页，请改用跳转后的最终服务器地址）。区域下方会显示当前音频缓存大小，可点击「清理缓存」释放空间，正在播放歌曲的缓存会保留。
2. 资料库页可切换「全部歌曲」「我喜欢的」「最近添加」「有歌词」「无歌词」，顶部搜索支持按标题、歌手、专辑和文件名过滤；点击歌曲开始播放，底部迷你播放栏可展开全屏播放页。
3. 播放页可切换随机 / 循环 / 单曲循环、拖动进度、调节音量或静音、收藏我喜欢的；同步歌词当前行居中高亮，手动滑动后 3.5 秒恢复跟随，点击歌词行可跳转进度。
4. 播放时显示前台媒体通知与系统媒体控制，支持蓝牙耳机等媒体按键，拔出耳机自动暂停。Android 13 及以上首次播放时会请求通知权限，用于显示媒体通知。
5. 设置中可切换主题（浅色 / 深色 / 跟随系统）、配置定时扫描周期与单位（0 关闭）、查看音频缓存大小并清理、检查更新。

### 快捷键（桌面端）

| 快捷键 | 功能 |
| --- | --- |
| `Ctrl+F` | 聚焦搜索框 |
| `Ctrl+,` | 打开设置 |
| `Ctrl+R` | 重新扫描当前资料库 |
| `Space` | 播放 / 暂停（焦点不在输入框或控件上时） |
| `Esc` | 关闭设置面板 |

## 文件约定

- 音乐与歌词按「同一文件夹 + 同名（忽略后缀）」配对。
  例如 `晴天.mp3` 与 `晴天.lrc`；桌面端本地曲库、Android 端本地文件夹和 WebDAV 曲库使用相同规则。
- 歌词支持标准 LRC 时间轴、一行多个时间戳和 `[offset:]` 偏移，并兼容逐字时间标签
  （以整行显示）；无时间轴的纯文本歌词也会显示，但不自动滚动。
- 歌词编码自动识别 UTF-8、UTF-16（含 BOM）、GB18030，常见本地歌词文件可直接使用；
  WebDAV 歌词会先下载到本地缓存，再按相同规则解析。
- 封面优先读取音频内嵌图片。没有内嵌封面时，本地曲库会尝试同目录下的
  `cover`、`folder`、`front`、`album`、`albumart`、`artwork` 图片；WebDAV 曲库还会
  尝试与歌曲同名的图片，并额外识别 `封面`、`专辑封面`（支持 jpg/jpeg/png/bmp/gif）。
- 文件名遵循 `歌手 - 标题` 时会作为无标签文件的回退元数据；专辑回退为所在文件夹名。
- 远程标签读取只下载文件开头的一小段，支持 HTTP Range；不会重命名或修改 NAS 上的音乐文件。

## 支持格式

| 能力 | 格式 |
| --- | --- |
| 刮削 + 展示（桌面端 / Android 端） | MP3、M4A、M4B、AAC、WAV、AIFF、FLAC、OGG、OPUS、WMA |
| 桌面端直接播放（JavaFX Media，本地 / WebDAV） | MP3、M4A、M4B、AAC、WAV、AIFF |
| 桌面端直接播放（内置解码 + Java Sound，本地 / WebDAV） | FLAC（支持 16/24-bit；多声道会下混为立体声） |
| Android 端直接播放（MediaPlayer，本地 SAF / WebDAV） | MP3、M4A、M4B、AAC、WAV、AIFF、FLAC |

桌面端 FLAC 由纯 Java 解码器逐帧解码后直接写入系统音频输出，不会生成 WAV、WMA 等转码文件。
播放时可以正常暂停、拖动进度和切换音量。播放前会读取文件头判断实际内容，因此即使
文件后缀写错（例如实际是 MP3 的 `.flac` 文件），也能按真实格式正常播放，无需改名。
OGG、OPUS、WMA 会被扫描和展示，但当前无法播放，并会在列表中显示警告图标或提示。

WebDAV 歌曲采用边下边播：桌面端 MP3 等格式由本地回环代理把持续增长的缓存文件提供给 JavaFX
Media，FLAC 则由内置解码器按需等待并读取尚未下载完的部分；Android 端由
`AndroidRemoteAudioEngine` 后台下载并写入缓存，再通过本地回环 Range 服务交给 `MediaPlayer`。
后台会继续把整首歌曲下载到本地缓存；完整下载后再次播放可直接使用缓存。缓存总大小上限
为 2 GB，超出后优先淘汰最久未播放的文件。

## 数据目录

### 桌面端

默认位于用户目录下的 `~/.zllcy-music/`：

- `config.json`：音乐来源、本地文件夹、WebDAV 地址 / 账号 / 根目录、主题、音量、播放模式、我喜欢的歌曲、定时扫描周期和最近扫描时间
- `library-cache.json`：本地资料库刮削缓存，启动时优先读取
- `webdav-cache.json`：WebDAV 资料库刮削缓存，与本地缓存分开保存，切换来源不会互相覆盖
- `covers/`：从本地音频标签中提取并缓存的封面图片
- `remote-covers/`：从 WebDAV 缓存下来的内嵌、同名或文件夹封面
- `remote-lyrics/`：从 WebDAV 下载的 LRC 歌词
- `audio-cache/`：远程歌曲的边下边播缓存，完整下载后保留，最多占用 2 GB，可在设置中查看大小并清理
- `updates/`：自动更新的下载包、解压暂存目录和替换脚本；安装成功后会自动清理下载包与暂存目录，非更新期间可手动删除

### Android 端

所有数据保存在应用私有目录 `files/zllcy-music/`（`context.getFilesDir()`）中，不对外暴露：

- `config.json`：音乐来源、本地文件夹授权 URI、WebDAV 地址 / 账号 / 根目录、主题、音量、播放模式、收藏、定时扫描周期和扫描时间
- `library-cache.json` / `webdav-cache.json`：本地与 WebDAV 资料库缓存
- `covers/`、`remote-covers/`、`remote-lyrics/`、`local-lyrics/`：封面与歌词缓存
- `audio-cache/`：远程歌曲边下边播缓存，完整下载后保留，最多占用 2 GB，可在设置中查看大小并清理

WebDAV 账号（含密码）只保存在本机配置文件中（桌面端 `~/.zllcy-music/config.json`，Android 端应用私有 `files/zllcy-music/config.json`），不会出现在日志、通知中，也不会上传到其他地方；该文件未加密，请注意本机访问权限。Android 端已关闭系统备份（`allowBackup="false"`），但设备 root 或备份工具仍可能读取；`usesCleartextTraffic="true"` 用于支持局域网 `http://` 地址的 WebDAV 与本地回环流代理，公网使用建议填写 `https://`。

开发调试时可在启动 JVM 中加入系统属性 `-Dzllcy.home=<目录>` 覆盖桌面端数据目录
（`javafx:run` 的 VM 参数可通过 `desktop/pom.xml` 中插件的 `<options>` 配置传入）。

删除 `library-cache.json` 或 `webdav-cache.json` 后重新扫描即可强制刷新对应资料库。
本地 FLAC 直接解码播放，不会生成转码缓存文件；没有远程歌曲在播放时，`audio-cache/`
可以随时手动删除。

## 打包 Windows 可执行文件

需要 JDK 21 和 Maven。脚本会自动查找 JDK 21（`JAVA_HOME` 指向旧版本也没关系，也可以用 `-JdkPath` 指定），并使用 JDK 自带的 `jpackage` 打包。

双击 `package\package-windows.cmd`，或在项目根目录执行：

```powershell
powershell -ExecutionPolicy Bypass -File package\package-windows.ps1
```

默认产物：

- `dist\ZLLCY MUSIC\ZLLCY MUSIC.exe`：自带 Java 运行时的免安装版本，可整体复制到其他电脑运行；
- `dist\ZLLCY-MUSIC-<版本>-windows-x64.zip`：上述目录的压缩包。

生成 EXE 安装包（需要安装 [WiX Toolset v3](https://github.com/wixtoolset/wix3/releases)，并把它的 `bin` 目录加入 `PATH`）：

```powershell
powershell -ExecutionPolicy Bypass -File package\package-windows.ps1 -Installer
```

安装包输出到 `dist\installer\`。其他参数：

| 参数 | 作用 |
| --- | --- |
| `-Installer` | 额外生成 EXE 安装包 |
| `-NoZip` | 不生成便携版压缩包 |
| `-Console` | 生成带控制台的调试版本 |
| `-JdkPath <目录>` | 指定 JDK 21 根目录 |
| `-MavenPath <路径>` | 指定 `mvn.cmd` 的路径 |

便携版和安装版都沿用用户数据目录 `~/.zllcy-music/`，打包和升级不会删除已有配置与缓存。Android 端见下方「打包 Android APK」。

## 打包 Android APK

需要 JDK 17 或更高版本以及 Android SDK（脚本会自动查找 JDK 并调用 Android 端的 Gradle Wrapper）：

双击 `package\package-android.cmd`，或在项目根目录执行：

```powershell
powershell -ExecutionPolicy Bypass -File package\package-android.ps1
```

默认产物：

- `dist\ZLLCY-MUSIC-<版本>-android-universal.apk`：使用仓库内自建测试签名的发布版 APK（非调试），可直接安装到 Android 8.0 及以上设备。注意：签名与早期调试版不同，若手机已安装早期调试版，需先卸载（或用 `adb uninstall -k com.zllcy.music` 保留数据）再安装。当前 Android 端为纯 Java 实现，不包含原生库，单个 APK 支持所有 CPU 架构，因此架构标识为 `universal`。

其他参数：

| 参数 | 作用 |
| --- | --- |
| `-JdkPath <目录>` | 指定 JDK 17+ 根目录 |

可使用 `adb install -r "dist\ZLLCY-MUSIC-<版本>-android-universal.apk"` 安装，或把 APK 传到手机后点击安装（首次需允许安装未知来源应用）。

## 架构与后续扩展

项目按平台拆分为 Maven 多模块 + 独立 Android Gradle 工程：

- `core`（`zllcy-core`）：桌面端与 Android 端共用的纯 Java 核心，编译目标为 Java 17，不依赖 JavaFX、JDK `HttpClient`、Java Sound 或 JNA。包含配置与 `AppDataPaths`、`Track` 等模型、LRC 解析、本地与 WebDAV 曲库扫描、`WebDavClient`、播放状态机 `PlaybackService`、`FavoritesService` 和 `RemoteAudioCache` 等。
- `desktop`（`zllcy-music-desktop`）：JavaFX 21 桌面客户端与平台实现，负责界面、主题、原生窗口、自动更新，以及具体的音频、HTTP 和标签读取后端。
- `android`：Android 客户端（Gradle 工程），`:core` 通过 `project(":core").projectDir = file("../core")` 直接指向 `../core` 复用同一份核心源码（含 Jackson 依赖，由根 `pom.xml` 生成 `version.properties`）。`:app` 的 Java 包名为 `com.zllcy.music.android`（`applicationId` 为 `com.zllcy.music`），minSdk 26、compileSdk / targetSdk 35，全部界面使用原生框架 View 以代码构建，不依赖 AndroidX / Compose：
  - `data/`：SAF 本地曲库服务、`MediaMetadataRetriever` 标签读取、OkHttp HTTP 传输（支持 WebDAV 的 PROPFIND）；
  - `playback/`：`MediaPlayer` 音频引擎、WebDAV 远程边下边播引擎、本地回环 Range 流服务、前台播放服务与媒体会话；
  - `ui/`：主题配色、资料库页、正在播放页、设置页、歌词视图、迷你播放栏等；
  - `update/`：GitHub Releases 更新检查、应用内 APK 下载与签名校验，以及通过只读 ContentProvider 拉起系统安装器。

核心通过可注入接口隔离平台能力，桌面端与 Android 端分别提供实现：

- `AppDataPaths`：注入数据目录。桌面端 `AppPaths` 解析 `zllcy.home` 或 `~/.zllcy-music`，Android 端注入应用私有目录 `files/zllcy-music/`。
- `HttpTransport`：`WebDavClient` 通过它发送 HTTP 请求。桌面端 `JdkHttpTransport` 基于 JDK `HttpClient`，Android 端 `AndroidHttpTransport` 基于 OkHttp（Android 内置 `HttpURLConnection` 不支持 PROPFIND 等 WebDAV 自定义方法）；核心层统一把超时和 TLS 失败转换为中文提示。
- `MetadataReader`：读取标签、时长与内嵌封面。桌面端 `JaudiotaggerMetadataReader` 使用 jaudiotagger，Android 端 `AndroidMetadataReader` 使用 `MediaMetadataRetriever`；文件名回退解析和远程 Range 元数据刮削 `RemoteMetadataReader` 保留在核心层。
- `AudioEngineFactory` / `AudioEngine`：核心 `PlaybackService` 只维护队列、播放模式、进度和状态回调；桌面端 `DesktopAudioEngineFactory` 创建 `MediaAudioEngine`（JavaFX `MediaPlayer`）、`FlacAudioEngine`（纯 Java 解码 + Java Sound PCM 输出）或 `RemoteAudioEngine`，Android 端 `AndroidAudioEngineFactory` 创建 `MediaPlayerEngine`（本地 SAF / 文件路径）或 `AndroidRemoteAudioEngine`（WebDAV 边下边播 + 本地回环 Range 代理）；桌面端 `FxPlaybackService` 再把核心状态同步为 JavaFX 属性供界面绑定。
- `RemoteAudioCache`：缓存目录由构造方注入，负责缓存命中判断和 2 GB 上限的 LRU 淘汰。

其他实现说明：

- `Track.location` 使用 URI 存储，不绑定本地路径；本地文件和 WebDAV 文件共用
  `Track` 模型、播放队列和界面。
- `LibraryService` 负责本地目录遍历、标签读取、内嵌封面缓存和同名歌词配对；
  `WebDavLibraryService` 负责 WebDAV 递归列目录、远程标签刮削、封面/歌词缓存和
  独立资料库缓存。核心服务本身同步执行，桌面端放在虚拟线程执行器中调用，不阻塞界面；Android 端通过 `AppExecutors` 在后台线程调用核心服务，并将结果回调到主线程更新界面。
- `WebDavClient` 是只读的最小 WebDAV 客户端，通过注入的 `HttpTransport` 实现 Basic Auth、
  `PROPFIND Depth 1`、GET 和 Range 前缀读取，不引入额外 WebDAV 依赖；同时会识别
  登录页响应并给出连接提示。
- `RemoteMetadataReader` 根据文件头按需增加 Range 长度：FLAC 读取完整元数据块，
  MP3 读取 ID3v2 标签和首段音频帧，MP4 在必要时回退下载较小文件；临时文件只用于
  解析标签，不会写回远程目录。
- 桌面端普通格式由 `MediaAudioEngine` 封装 JavaFX `MediaPlayer`；FLAC 由
  `FlacAudioEngine` 在工作线程中解码为 16 位 PCM，直接写入 Java Sound `SourceDataLine`，
  并自行处理暂停、进度、跳转和结束回调。远程歌曲由 `RemoteAudioEngine` 先下载到注入的
  `audio-cache/`，再复用同一套本地播放后端。
- 远程非 FLAC 格式通过 `RemoteStreamProxy` 暴露本地回环 HTTP 地址，让 JavaFX Media
  可以边下边播；FLAC 通过 `GrowingRandomFileInputStream` 等待下载线程把所需字节写入
  缓存文件。
- 播放前会读取文件头判断真实格式：内容为 FLAC 时走后端解码，扩展名错误但实际是
  MP3 等 JavaFX 支持的格式时仍交给 `MediaPlayer`，不需要修改文件名。
- FLAC 解码依赖 [`com.tianscar.javasound:javasound-flac`](https://github.com/Tianscar/javasound-flac)
  （LGPL 2.1 / Apache 2.0），无需安装系统解码器。
- 后续如需支持 SMB 等其他来源，可以产出相同的 `Track` 列表，并在播放层复用
  `RemoteAudioEngine` 的边下边播与缓存思路。
- `WindowAppearance` 通过 JNA 调用 Windows DWM，让系统标题栏、标题文字和窗口边框
  跟随应用主题；`SystemTheme` 读取 Windows 个性化注册表项，供「跟随系统」实时同步深浅色。
- `update/UpdateService` 通过 GitHub Releases 检查更新，下载支持断点续传与 SHA-256 校验；
  安装时在应用退出后备份并替换程序目录，失败自动回滚，结果供下次启动提示。
- Android 端前台播放由 `MusicPlaybackService` 承载，结合媒体通知与 `MediaSession`；`LocalStreamServer` 提供本地回环 Range 流服务，供 `AndroidRemoteAudioEngine` 把持续下载的缓存交给 `MediaPlayer`。
- 界面样式集中在 `desktop/src/main/resources/com/zllcy/music/styles/app.css`，浅色/深色变量分别定义在
  `.theme-light` 和 `.theme-dark` 下，新增界面时沿用 CSS 变量即可自动适配两套主题；Android 端 `ThemePalette` 使用与桌面端对齐的配色。

### Android 端开发注意事项

- 公开 API 与核心层保持一致：核心服务在主线程同步调用，不阻塞界面或通过 `AppExecutors` 派发回调；
- 面向 Android 运行时的兼容性：`core` 与 Android 代码避免使用 `String.isBlank/strip/repeat/formatted` 等 Java 11+ 字符串 API 以及 `Path.of`、`Files.writeString` 等，改用 `com.zllcy.music.util.TextUtils` 与兼容写法；`List.of` / `Map.of` / `Set.of` / `Stream` 由 core library desugaring（`desugar_jdk_libs:2.1.5`）提供；
- Android 内置的 `HttpURLConnection` 只允许标准 HTTP 方法，发送 `PROPFIND` 会直接报错，因此 `AndroidHttpTransport` 使用 OkHttp 4.12（`app/build.gradle.kts` 中的 `okhttp` 依赖）；重定向仍由传输层手动处理，以保留请求方法与中文错误提示；
- 修改 `core` 后请同时运行根目录 `mvn test` 与 Android 端 `.\gradlew.bat :app:assembleRelease`，确认两端均能编译通过。

## 测试与验证状态

已在 JDK 21 + Android SDK 35 环境下通过 `:app:assembleRelease`（测试签名发布版）构建、`:app:lintDebug` 静态检查（仅警告）以及桌面端 `mvn test`（38 项核心测试全部通过）。

已在 Android 15（API 35）x86_64 模拟器上完成设备端验证：浅色 / 深色主题切换、SAF 文件夹授权与本地扫描、本地音频播放与 LRC 同步歌词、前台媒体通知与 MediaSession、我喜欢的筛选；WebDAV 测试连接、保存并扫描（文件夹封面与同名 LRC 刮削缓存）、远程音频播放与边下边播缓存、缓存大小显示与清理。真机调试时如遇问题，请结合 `adb logcat` 排查。

## 目录结构

```
android/      Android 客户端（Gradle 工程，复用 core）
  app/src/main/java/com/zllcy/music/android/
    data/        SAF 本地曲库、MediaMetadataRetriever 标签读取、OkHttp HTTP 传输
    playback/    MediaPlayer 引擎、远程边下边播、本地回环流服务、前台播放服务
    ui/          主题配色、资料库页、正在播放页、设置页、歌词视图、迷你播放栏等
    update/      GitHub Releases 更新检查、APK 下载校验与安装
core/         桌面端与 Android 端共用的纯 Java 核心
  src/main/java/com/zllcy/music/
    config/      配置与数据目录布局
    library/     本地 / WebDAV 扫描、WebDAV 客户端、标签读取接口、封面缓存
    lyrics/      LRC 解析
    model/       数据模型
    net/         HTTP 传输接口
    playback/    播放状态机、播放后端接口、远程音频缓存
    util/        通用工具
  src/test/java/ 核心单元测试
desktop/      JavaFX 桌面客户端
  src/main/java/com/zllcy/music/
    config/      桌面端数据目录解析
    library/     jaudiotagger 标签读取实现
    net/         JDK HttpClient 传输实现
    playback/    JavaFX / FLAC / 远程流式播放后端与属性适配
    update/      GitHub Releases 自动更新、下载校验与安装替换
    ui/          窗口、主界面、组件、样式
  src/main/resources/com/zllcy/music/
    images/      应用图标
    styles/app.css
docs/images/  README 截图与应用图标
package/      Windows 打包脚本
```
