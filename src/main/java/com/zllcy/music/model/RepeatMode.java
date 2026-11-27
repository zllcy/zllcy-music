package com.zllcy.music.model;

public enum RepeatMode {
    OFF("不循环"),
    ALL("列表循环"),
    ONE("单曲循环");

    private final String displayName;

    RepeatMode(String displayName) {
        this.displayName = displayName;
    }

    public String displayName() {
        return displayName;
    }

    public RepeatMode next() {
        return switch (this) {
            case OFF -> ALL;
            case ALL -> ONE;
            case ONE -> OFF;
        };
    }
}
