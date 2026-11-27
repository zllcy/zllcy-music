package com.zllcy.music;

/** 非模块化启动入口，供 {@code mvn javafx:run} 使用。 */
public final class Launcher {

    private Launcher() {
    }

    public static void main(String[] args) {
        MusicApp.main(args);
    }
}
