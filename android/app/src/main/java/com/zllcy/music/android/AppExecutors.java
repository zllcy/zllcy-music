package com.zllcy.music.android;

import android.os.Handler;
import android.os.Looper;

import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;

/** 应用内共享的后台线程池与主线程调度工具。 */
public final class AppExecutors {

    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());
    private static final Executor MAIN_POST_EXECUTOR = MAIN_HANDLER::post;
    private static final ExecutorService IO = Executors.newCachedThreadPool(daemonFactory("zllcy-io-"));
    private static final ExecutorService DECODE = Executors.newFixedThreadPool(2, daemonFactory("zllcy-artwork-"));

    private AppExecutors() {
    }

    public static Handler mainHandler() {
        return MAIN_HANDLER;
    }

    /** 总是投递到主线程队列，避免在核心状态变更中途同步回调造成重入。 */
    public static Executor mainExecutor() {
        return MAIN_POST_EXECUTOR;
    }

    public static void postMain(Runnable action) {
        MAIN_HANDLER.post(action);
    }

    public static void runOnMain(Runnable action) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action.run();
        } else {
            MAIN_HANDLER.post(action);
        }
    }

    public static ExecutorService io() {
        return IO;
    }

    public static ExecutorService decode() {
        return DECODE;
    }

    private static ThreadFactory daemonFactory(String prefix) {
        AtomicInteger counter = new AtomicInteger();
        return runnable -> {
            Thread thread = new Thread(runnable, prefix + counter.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        };
    }
}
