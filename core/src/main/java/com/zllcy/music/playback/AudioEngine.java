package com.zllcy.music.playback;

/**
 * 平台音频播放后端抽象。桌面端由 JavaFX Media / FLAC Java Sound 实现，
 * Android 端由平台播放器实现；核心播放状态机通过本接口控制播放。
 *
 * <p>回调可能来自任意线程，{@link PlaybackService} 会通过注入的执行器切回调用线程。</p>
 */
public interface AudioEngine {

    /** 继续或开始播放。 */
    void play();

    /** 暂停播放，保留当前进度。 */
    void pause();

    /** 跳转到指定秒数，具体精度由后端决定。 */
    void seek(double seconds);

    /** 设置 0 到 1 之间的线性音量。 */
    void setVolume(double volume);

    /** 停止播放并释放音频设备。调用后不再收到事件。 */
    void dispose();

    /** 播放后端事件。 */
    interface Listener {

        /** 音频的真实时长；已知时才会触发。 */
        void onDuration(double seconds);

        void onPlaying(boolean playing);

        /** 远程音频正在建立缓冲时通知加载状态，本地播放不会触发。 */
        default void onLoading(boolean loading) {
        }

        void onPosition(double seconds);

        /** 音频已经真正播放到结尾。 */
        void onEnded();

        void onError(String message);
    }
}
