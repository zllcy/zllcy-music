<p align="center">
  <img src="docs/images/logo.png" width="88" alt="ZLLCY MUSIC 应用图标">
</p>

<h1 align="center">ZLLCY MUSIC</h1>

<p align="center">
  使用 JavaFX 21 编写的本地音乐播放器<br>
  本地曲库刮削 · LRC 歌词同步 · 浅色 / 深色主题
</p>

<p align="center">
  <img alt="Java 21" src="https://img.shields.io/badge/Java-21-ED8B00?style=flat-square&logo=openjdk&logoColor=white">
  <img alt="JavaFX 21.0.2" src="https://img.shields.io/badge/JavaFX-21.0.2-5A29E4?style=flat-square">
  <img alt="Maven 3.6+" src="https://img.shields.io/badge/Maven-3.6%2B-C71A36?style=flat-square&logo=apachemaven&logoColor=white">
  <img alt="Platform Windows" src="https://img.shields.io/badge/Platform-Windows-0078D4?style=flat-square&logo=windows&logoColor=white">
</p>

界面参考 Apple Music 的三栏布局，采用圆角无边框窗口；支持本地曲库扫描与元数据刮削、内嵌封面读取、同名 LRC 歌词同步，以及浅色 / 深色主题即时切换。

## 界面预览

| 深色主题 · 全部歌曲 | 浅色主题 · 设置面板 |
| :---: | :---: |
| <img src="docs/images/main-dark.png" width="400" alt="ZLLCY MUSIC 深色主题主界面，包含歌曲列表、播放控制栏和同步滚动歌词"> | <img src="docs/images/main-light.png" width="400" alt="ZLLCY MUSIC 浅色主题设置面板，可切换主题并查看资料库概览"> |

<p align="center"><sub>浅色 / 深色主题可即时切换，并自动记住选择</sub></p>

## 功能特性

- **本地曲库刮削**：递归扫描音乐目录，读取标题、歌手、专辑、时长和内嵌封面；扫描结果缓存到本地，后续启动无需重复解析。
- **LRC 歌词同步**：按「同目录 + 同名」自动配对歌词，支持一行多个时间戳、`[offset:]` 偏移和逐字时间标签；播放时自动滚动并高亮当前行。
- **我喜欢的**：播放时点击底部播放栏右侧的爱心按钮即可收藏或取消收藏；侧栏「我喜欢的」集中展示收藏歌曲，重新刮削资料库后收藏仍会保留。
- **三种播放模式**：底部播放栏用一个按钮在随机播放、循环播放、单曲循环之间切换，默认随机播放；当前模式会自动保存。
- **Apple 风格界面**：三栏布局、圆角无边框窗口，浅色 / 深色主题一键切换；主题和音量会自动保存。
- **多格式播放**：MP3、M4A、M4B、AAC、WAV、AIFF 直接播放；FLAC 由内置解码器直接输出 PCM（支持 16/24-bit），不生成转码缓存，也不再占用额外磁盘空间。
- **Windows 便携包**：提供 jpackage 打包脚本，一条命令生成内置 Java 运行时的免安装 exe、ZIP 和可选安装包。

## 环境要求

- JDK 21
- Maven 3.6+

## 快速开始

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

1. 点击右上角设置按钮（或按 `Ctrl+,`），选择本地音乐文件夹，点击「重新扫描」。
2. 双击歌曲开始播放；再次双击或按底部的播放 / 暂停按钮控制播放。
3. 点击底部播放栏左侧的模式按钮，可在「随机播放 → 循环播放 → 单曲循环」之间切换，默认随机播放。
4. 左侧可切换「全部歌曲」「我喜欢的」「最近添加」「有歌词」「无歌词」，顶部搜索框支持按标题、歌手、专辑过滤；「无歌词」视图可用于快速找出缺少 LRC 的歌曲，方便补全或清理。
5. 右侧歌词会跟随播放进度自动滚动并高亮当前行；用鼠标滚轮手动浏览后，自动跟随会暂停 3.5 秒。
6. 右上角的太阳 / 月亮开关可即时切换浅色 / 深色主题，也可以按 `Ctrl+,` 在设置中选择。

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
  例如 `晴天.mp3` 与 `晴天.lrc`。
- 歌词支持标准 LRC 时间轴、一行多个时间戳和 `[offset:]` 偏移，并兼容逐字时间标签
  （以整行显示）；无时间轴的纯文本歌词也会显示，但不自动滚动。
- 歌词编码自动识别 UTF-8、UTF-16（含 BOM）、GB18030，常见本地歌词文件可直接使用。
- 封面优先读取音频内嵌图片；没有内嵌封面时，会尝试同目录下的
  `cover`、`folder`、`front`、`album`、`albumart`、`artwork` 图片
  （支持 jpg/jpeg/png/bmp/gif）。
- 文件名遵循 `歌手 - 标题` 时会作为无标签文件的回退元数据；专辑回退为所在文件夹名。

## 支持格式

| 能力 | 格式 |
| --- | --- |
| 刮削 + 展示 | MP3、M4A、M4B、AAC、WAV、AIFF、FLAC、OGG、OPUS、WMA |
| 直接播放（JavaFX Media） | MP3、M4A、M4B、AAC、WAV、AIFF |
| 直接播放（内置解码 + Java Sound） | FLAC（支持 16/24-bit；多声道会下混为立体声） |

FLAC 由纯 Java 解码器逐帧解码后直接写入系统音频输出，不会生成 WAV、WMA 等转码文件。
播放时可以正常暂停、拖动进度和切换音量。播放前会读取文件头判断实际内容，因此即使
文件后缀写错（例如实际是 MP3 的 `.flac` 文件），也能按真实格式正常播放，无需改名。
OGG、OPUS、WMA 会被扫描和展示，但当前仍无法播放，并会在列表中显示警告图标。

## 数据目录

默认位于用户目录下的 `~/.zllcy-music/`：

- `config.json`：音乐文件夹、主题、音量、播放模式、我喜欢的歌曲、上次扫描时间
- `library-cache.json`：资料库刮削缓存，启动时优先读取
- `covers/`：从音频标签中提取并缓存的封面图片

开发调试时可在启动 JVM 中加入系统属性 `-Dzllcy.home=<目录>` 覆盖数据目录
（`javafx:run` 的 VM 参数可通过插件的 `<options>` 配置传入）。

删除 `library-cache.json` 后重新扫描即可强制刷新元数据。FLAC 直接解码播放，
数据目录中不会生成转码缓存文件。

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

- `Track.location` 使用 URI 存储，不绑定本地路径；播放队列和 UI 只依赖 `Track` 模型。
- `LibraryService` 目前实现本地目录遍历与同名歌词配对，扫描在虚拟线程中执行。
- `PlaybackService` 通过两个播放后端工作：普通格式由 `MediaAudioEngine` 封装 JavaFX
  `MediaPlayer`；FLAC 由 `FlacAudioEngine` 在工作线程中解码为 16 位 PCM，直接写入
  Java Sound `SourceDataLine`，并自行处理暂停、进度、跳转和结束回调。
- 播放前会读取文件头判断真实格式：内容为 FLAC 时走后端解码，扩展名错误但实际是
  MP3 等 JavaFX 支持的格式时仍交给 `MediaPlayer`，不需要修改文件名。
- FLAC 解码依赖 [`com.tianscar.javasound:javasound-flac`](https://github.com/Tianscar/javasound-flac)
  （LGPL 2.1 / Apache 2.0），无需安装系统解码器。
- 远程 SMB / WebDAV 的后续扩展点：
  - 新增远程目录源，产出同样的 `Track` 列表（`location` 使用对应协议 URI）；
  - 在读取元数据/歌词时抽象出存储访问层，远程文件可先缓存封面和 LRC 到本地；
  - 播放侧将 URI 交给 JavaFX Media 或替换为支持网络协议的自定义 Media 实现。
- 界面样式集中在 `src/main/resources/com/zllcy/music/styles/app.css`，浅色/深色变量分别定义在
  `.theme-light` 和 `.theme-dark` 下，新增界面时沿用 CSS 变量即可自动适配两套主题。

## 目录结构

```
docs/images/  README 截图与应用图标
package/      Windows 打包脚本
src/main/java/com/zllcy/music/
  config/      配置与数据目录
  library/     扫描、标签读取、封面缓存
  lyrics/      LRC 解析
  model/       数据模型
  playback/    播放服务
  ui/          窗口、主界面、组件、样式
src/main/resources/com/zllcy/music/styles/app.css
```
