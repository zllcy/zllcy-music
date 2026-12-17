package com.zllcy.music.model;

public enum LibraryView {
    ALL("全部歌曲", "资料库中的所有歌曲"),
    FAVORITES("我喜欢的", "已标记为喜欢的歌曲"),
    RECENT("最近添加", "按加入资料库的时间排序"),
    WITH_LYRICS("有歌词", "已配对 LRC 歌词的歌曲"),
    NO_LYRICS("无歌词", "尚未配对 LRC 歌词的歌曲");

    private final String title;
    private final String description;

    LibraryView(String title, String description) {
        this.title = title;
        this.description = description;
    }

    public String title() {
        return title;
    }

    public String description() {
        return description;
    }
}
