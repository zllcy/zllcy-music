package com.zllcy.music.playback;

import com.zllcy.music.library.WebDavConfig;
import com.zllcy.music.model.Track;

import java.nio.file.Path;

/**
 * 平台播放后端的创建入口。核心播放服务只依赖该接口，
 * 桌面端据此创建 JavaFX Media / 远程流式 / FLAC 后端，Android 端创建平台播放器后端。
 */
@FunctionalInterface
public interface AudioEngineFactory {

    /**
     * 根据曲目信息创建播放后端。
     *
     * @param track 当前曲目
     * @param localFile 本地音频文件；远程曲目为 null
     * @param remoteSource 当前 WebDAV 配置，未配置时可为 null
     * @param volume 已结合静音状态计算出的 0 到 1 音量
     * @param listener 后端事件监听
     */
    AudioEngine create(Track track,
                       Path localFile,
                       WebDavConfig remoteSource,
                       double volume,
                       AudioEngine.Listener listener) throws Exception;
}
