package com.zllcy.music.model;

/**
 * 播放模式。底部播放栏用一个按钮在三种模式之间循环切换。
 */
public enum PlaybackMode {
    SHUFFLE("随机播放"),
    LOOP("循环播放"),
    SINGLE("单曲循环");

    private final String displayName;

    PlaybackMode(String displayName) {
        this.displayName = displayName;
    }

    public String displayName() {
        return displayName;
    }

    /** 按「随机 → 循环 → 单曲」的顺序返回下一种模式。 */
    public PlaybackMode next() {
        return switch (this) {
            case SHUFFLE -> LOOP;
            case LOOP -> SINGLE;
            case SINGLE -> SHUFFLE;
        };
    }
}
