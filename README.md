<p align="center">
  <img src="docs/images/logo.png" width="88" alt="ZLLCY MUSIC 应用图标">
</p>

<h1 align="center">ZLLCY MUSIC</h1>

<p align="center">
  使用 JavaFX 21 编写的桌面音乐播放器<br>
  本地 / WebDAV 曲库 · 远程流式播放 · LRC 歌词同步 · 浅色 / 深色 / 跟随系统主题
</p>

<p align="center">
  <img alt="Java 21" src="https://img.shields.io/badge/Java-21-ED8B00?style=flat-square&logo=openjdk&logoColor=white">
  <img alt="JavaFX 21.0.2" src="https://img.shields.io/badge/JavaFX-21.0.2-5A29E4?style=flat-square">
  <img alt="Maven 3.6+" src="https://img.shields.io/badge/Maven-3.6%2B-C71A36?style=flat-square&logo=apachemaven&logoColor=white">
  <img alt="Platform Windows" src="https://img.shields.io/badge/Platform-Windows-0078D4?style=flat-square&logo=windows&logoColor=white">
</p>

界面参考 Apple Music 的三栏布局，使用 Windows 原生标题栏以获得流畅的最小化、最大化和窗口缩放，标题栏配色会跟随浅色 / 深色主题；支持本地曲库扫描与元数据刮削，也可以直接连接标准 WebDAV 服务器读取 NAS 或 OpenList 中的音乐。远程歌曲边下边播，无需等待整首缓存完成；专辑、时长、内嵌封面和同名 LRC 会自动刮削并缓存，主题可即时切换，也可跟随 Windows 系统深浅色设置自动切换。

## 界面预览

| 深色主题 · 全部歌曲 | 浅色主题 · 设置面板 |
| :---: | :---: |
| <img src="docs/images/main-dark.png" width="400" alt="ZLLCY MUSIC 深色主题主界面，包含歌曲列表、播放控制栏和同步滚动歌词"> | <img src="docs/images/main-light.png" width="400" alt="ZLLCY MUSIC 浅色主题设置面板，可切换主题并查看资料库概览"> |

<p align="center"><sub>浅色 / 深色主题可即时切换，也支持跟随系统并自动记住选择</sub></p>

## 功能特性

### 曲库来源

- **本地曲库刮削**：递归扫描音乐目录，读取标题、歌手、专辑、时长和内嵌封面；扫描结果缓存到本地，后续启动无需重复解析。
- **WebDAV 远程曲库**：设置中填写服务器地址、音乐根目录和 Basic Auth 账号即可连接 NAS；夸克网盘等存储可通过 OpenList 挂载为 WebDAV。支持连接测试、目录递归扫描、独立的远程曲库缓存和音频缓存大小显示与清理。
- **远程元数据刮削**：扫描 WebDAV 时通过 HTTP Range 只下载每首歌开头的一小段标签，读取专辑、时长和内嵌封面；同时配对同目录 LRC、同名图片和文件夹封面。未变化的歌曲再次扫描时直接复用缓存。

### 播放体验

- **远程流式播放**：不用等整首下载完成即可开始播放。MP3 等格式通过本地回环代理边下边播，FLAC 由内置解码器逐段读取；后台下载完成后保留完整缓存，再次播放无需重新下载。
- **多格式播放**：MP3、M4A、M4B、AAC、WAV、AIFF 直接播放；本地 FLAC 由内置解码器直接输出 PCM（支持 16/24-bit），不生成转码缓存，也不会额外占用磁盘空间。
- **三种播放模式**：底部播放栏用一个按钮在随机播放、循环播放、单曲循环之间切换，默认随机播放；当前模式会自动保存。
- **LRC 歌词同步**：按「同目录 + 同名」自动配对歌词，本地和 WebDAV 均支持；支持一行多个时间戳、`[offset:]` 偏移和逐字时间标签，播放时自动滚动并高亮当前行。
- **我喜欢的**：播放时点击底部播放栏右侧的爱心按钮即可收藏或取消收藏；侧栏「我喜欢的」集中展示收藏歌曲，重新刮削资料库后收藏仍会保留。

### 界面与维护

- **Apple 风格界面**：三栏布局、系统原生标题栏，标题栏和窗口边框会跟随浅色 / 深色主题；支持浅色、深色或跟随 Windows 系统深浅色设置，主题和音量会自动保存。
- **定时扫描**：设置中可自定义扫描周期和单位（分钟 / 小时 / 天），修改后立即生效，填 0 可关闭；界面会显示下次扫描时间，应用关闭后再次打开时若已超过该时间会立即自动扫描并重新计算，正在扫描或设置面板打开时会跳过本次。
- **自动更新**：启动后自动检查 GitHub Releases，设置中可下载、校验并重启完成更新；失败自动回滚，不影响用户数据。

### 打包分发

- **Windows 便携包**：提供 jpackage 打包脚本，一条命令生成内置 Java 运行时的免安装 exe、ZIP 和可选安装包。

## 下载安装

前往 [GitHub Releases](https://github.com/zllcy/zllcy-music/releases) 下载最新版本，发布页提供 Windows x64 便携版：

```text
ZLLCY-MUSIC-<版本>-windows-x64.zip
```

1. 下载压缩包并解压到任意目录；
2. 双击解压目录中的 `ZLLCY MUSIC.exe` 启动，无需安装 Java；
3. 如需桌面入口，可右键 `ZLLCY MUSIC.exe` 创建快捷方式并放到桌面；
4. 升级时可在设置「自动更新」中下载并重启更新，也可手动解压新版；配置、收藏和缓存保存在 `%USERPROFILE%\.zllcy-music`，不会丢失。

适用于 Windows 10 / 11 x64，压缩包已自带 Java 运行时，无需单独安装 JDK 或 JavaFX。首次启动时如果 Windows SmartScreen 提示「未知发布者」，请确认文件来自本项目的 Releases 页面，然后选择「更多信息」→「仍要运行」。

启动后可按下方「使用」章节配置本地音乐文件夹或 WebDAV 曲库。

## 环境要求

仅从源码运行或自行打包时需要：

- JDK 21
- Maven 3.6+

## 从源码运行

```bash
git clone https://github.com/zllcy/zllcy-music.git
cd zllcy-music
mvn javafx:run
```

Windows 上如果 `JAVA_HOME` 指向的不是 JDK 21，请先切换：

```bat
set JAVA_HOME=C:\Program Files\Java\jdk-21
mvn javafx:run
```

## 使用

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

### 快捷键

| 快捷键 | 功能 |
| --- | --- |
| `Ctrl+F` | 聚焦搜索框 |
| `Ctrl+,` | 打开设置 |
| `Ctrl+R` | 重新扫描当前资料库 |
| `Space` | 播放 / 暂停（焦点不在输入框或控件上时） |
| `Esc` | 关闭设置面板 |

## 文件约定

- 音乐与歌词按「同一文件夹 + 同名（忽略后缀）」配对。
  例如 `晴天.mp3` 与 `晴天.lrc`；本地曲库和 WebDAV 曲库使用相同规则。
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
| 刮削 + 展示（本地 / WebDAV） | MP3、M4A、M4B、AAC、WAV、AIFF、FLAC、OGG、OPUS、WMA |
| 直接播放（JavaFX Media，本地 / WebDAV） | MP3、M4A、M4B、AAC、WAV、AIFF |
| 直接播放（内置解码 + Java Sound，本地 / WebDAV） | FLAC（支持 16/24-bit；多声道会下混为立体声） |

FLAC 由纯 Java 解码器逐帧解码后直接写入系统音频输出，不会生成 WAV、WMA 等转码文件。
播放时可以正常暂停、拖动进度和切换音量。播放前会读取文件头判断实际内容，因此即使
文件后缀写错（例如实际是 MP3 的 `.flac` 文件），也能按真实格式正常播放，无需改名。
OGG、OPUS、WMA 会被扫描和展示，但当前仍无法播放，并会在列表中显示警告图标。

WebDAV 歌曲采用边下边播：MP3 等格式由本地回环代理把持续增长的缓存文件提供给 JavaFX
Media，FLAC 则由内置解码器按需等待并读取尚未下载完的部分，因此不必等整首下载完成。
后台会继续把整首歌曲下载到本地缓存；完整下载后再次播放可直接使用缓存。缓存总大小上限
为 2 GB，超出后优先淘汰最久未播放的文件。

## 数据目录

默认位于用户目录下的 `~/.zllcy-music/`：

- `config.json`：音乐来源、本地文件夹、WebDAV 地址 / 账号 / 根目录、主题、音量、播放模式、我喜欢的歌曲、定时扫描周期和最近扫描时间
- `library-cache.json`：本地资料库刮削缓存，启动时优先读取
- `webdav-cache.json`：WebDAV 资料库刮削缓存，与本地缓存分开保存，切换来源不会互相覆盖
- `covers/`：从本地音频标签中提取并缓存的封面图片
- `remote-covers/`：从 WebDAV 缓存下来的内嵌、同名或文件夹封面
- `remote-lyrics/`：从 WebDAV 下载的 LRC 歌词
- `audio-cache/`：远程歌曲的边下边播缓存，完整下载后保留，最多占用 2 GB，可在设置中查看大小并清理
- `updates/`：自动更新的下载包、解压暂存目录和替换脚本；安装成功后会自动清理下载包与暂存目录，非更新期间可手动删除

WebDAV 账号（含密码）只保存在本机的 `config.json` 中，不会上传到其他地方；该文件未加密，
请注意本机访问权限。开发调试时可在启动 JVM 中加入系统属性 `-Dzllcy.home=<目录>` 覆盖数据目录
（`javafx:run` 的 VM 参数可通过插件的 `<options>` 配置传入）。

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

便携版和安装版都沿用用户数据目录 `~/.zllcy-music/`，打包和升级不会删除已有配置与缓存。

## 架构与后续扩展

- `Track.location` 使用 URI 存储，不绑定本地路径；本地文件和 WebDAV 文件共用
  `Track` 模型、播放队列和界面。
- `LibraryService` 负责本地目录遍历、标签读取、内嵌封面缓存和同名歌词配对；
  `WebDavLibraryService` 负责 WebDAV 递归列目录、远程标签刮削、封面/歌词缓存和
  独立资料库缓存。两者都在虚拟线程中扫描，不阻塞 JavaFX 界面。
- `WebDavClient` 是只读的最小 WebDAV 客户端，基于 JDK `HttpClient` 实现 Basic Auth、
  `PROPFIND Depth 1`、GET 和 Range 前缀读取，不引入额外 WebDAV 依赖；同时会识别
  登录页响应并给出连接提示。
- `RemoteMetadataReader` 根据文件头按需增加 Range 长度：FLAC 读取完整元数据块，
  MP3 读取 ID3v2 标签和首段音频帧，MP4 在必要时回退下载较小文件；临时文件只用于
  解析标签，不会写回远程目录。
- `PlaybackService` 通过多个播放后端工作：普通格式由 `MediaAudioEngine` 封装 JavaFX
  `MediaPlayer`；FLAC 由 `FlacAudioEngine` 在工作线程中解码为 16 位 PCM，直接写入
  Java Sound `SourceDataLine`，并自行处理暂停、进度、跳转和结束回调。远程歌曲由
  `RemoteAudioEngine` 先下载到 `audio-cache/`，再复用同一套本地播放后端。
- 远程非 FLAC 格式通过 `RemoteStreamProxy` 暴露本地回环 HTTP 地址，让 JavaFX Media
  可以边下边播；FLAC 通过 `GrowingRandomFileInputStream` 等待下载线程把所需字节写入
  缓存文件。`RemoteAudioCache` 负责缓存命中判断和 2 GB 上限的 LRU 淘汰。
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
- 界面样式集中在 `src/main/resources/com/zllcy/music/styles/app.css`，浅色/深色变量分别定义在
  `.theme-light` 和 `.theme-dark` 下，新增界面时沿用 CSS 变量即可自动适配两套主题。

## 目录结构

```
docs/images/  README 截图与应用图标
package/      Windows 打包脚本
src/main/java/com/zllcy/music/
  config/      配置与数据目录
  library/     本地 / WebDAV 扫描、标签读取、封面缓存
  lyrics/      LRC 解析
  model/       数据模型
  playback/    播放服务、远程流式播放与音频缓存
  update/      GitHub Releases 自动更新、下载校验与安装替换
  ui/          窗口、主界面、组件、样式
src/main/resources/com/zllcy/music/styles/app.css
```
