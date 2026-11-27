# ZLLCY MUSIC

一个使用 JavaFX 21 编写的本地音乐播放器。界面参考 Apple Music 的三栏布局，支持圆角无边框窗口、浅色/深色主题、本地音乐刮削、内嵌封面读取和同名 LRC 歌词同步滚动。

## 环境要求

- JDK 21
- Maven 3.6+

## 启动

```bash
mvn javafx:run
```

Windows 上如果 `JAVA_HOME` 指向的不是 JDK 21，请先切换：

```bat
set JAVA_HOME=C:\Program Files\Java\jdk-21
mvn javafx:run
```

## 使用

1. 点击右上角设置按钮（或按 `Ctrl+,`），选择本地音乐文件夹，点击「重新扫描」。
2. 双击歌曲开始播放；再次双击或按底部的播放/暂停按钮控制播放。
3. 左侧可切换「全部歌曲」「最近添加」「有歌词」，顶部搜索框支持按标题、歌手、专辑过滤。
4. 右侧歌词会跟随播放进度自动滚动并高亮当前行；用鼠标滚轮手动浏览后，自动跟随会暂停 3.5 秒。
5. 右上角的太阳/月亮开关可即时切换浅色/深色主题，也可以按 `Ctrl+,` 在设置中选择。主题、音量、随机/循环状态会自动保存。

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
| 播放（后台解码为 WAV 缓存） | FLAC（支持 16/24-bit；多声道会下混为立体声） |

FLAC 使用纯 Java 解码后缓存为 WAV 再交给 JavaFX 播放。首次播放 FLAC 时底部播放器会显示
「正在准备 FLAC 音频…」，解码完成后开始播放；之后再次播放同一文件会直接复用缓存。
OGG、OPUS、WMA 会被扫描和展示，但当前仍无法播放，并会在列表中显示警告图标。

## 数据目录

默认位于用户目录下的 `~/.zllcy-music/`：

- `config.json`：音乐文件夹、主题、音量、随机/循环状态、上次扫描时间
- `library-cache.json`：资料库刮削缓存，启动时优先读取
- `covers/`：从音频标签中提取并缓存的封面图片
- `flac-cache/`：FLAC 解码后的 WAV 缓存，可安全删除（下次播放会重新生成）

开发调试时可在启动 JVM 中加入系统属性 `-Dzllcy.home=<目录>` 覆盖数据目录
（`javafx:run` 的 VM 参数可通过插件的 `<options>` 配置传入）。

删除 `library-cache.json` 后重新扫描即可强制刷新元数据。FLAC 缓存会在超过
约 2 GB 或 45 天未使用时自动清理。

## 架构与后续扩展

- `Track.location` 使用 URI 存储，不绑定本地路径；播放队列和 UI 只依赖 `Track` 模型。
- `LibraryService` 目前实现本地目录遍历与同名歌词配对，扫描在虚拟线程中执行。
- `PlaybackService` 对 FLAC 走单独的异步路径：`FlacTranscoder` 在后台解码并自行写入
  正确的 WAV 头，避免 Java Sound SPI 把压缩文件长度误当成 PCM 帧数；随后仍由
  JavaFX `MediaPlayer` 负责播放、跳转、音量和结束回调。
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
src/main/java/com/zllcy/music/
  config/      配置与数据目录
  library/     扫描、标签读取、封面缓存
  lyrics/      LRC 解析
  model/       数据模型
  playback/    播放服务
  ui/          窗口、主界面、组件、样式
src/main/resources/com/zllcy/music/styles/app.css
```
