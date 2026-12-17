package com.zllcy.music.android;

import android.app.Application;

/** 应用入口：进程启动时创建全局控制器并开始加载资料库与可用缓存。 */
public final class MusicApplication extends Application {

    private MusicController controller;

    @Override
    public void onCreate() {
        super.onCreate();
        controller = new MusicController(this);
        controller.initialize();
    }

    public MusicController controller() {
        return controller;
    }
}
