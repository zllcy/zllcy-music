package com.zllcy.music.android.playback;

/** 远程下载状态，供本地流代理等待文件增长以及失败监控读取。 */
final class RemoteDownloadState implements LocalStreamServer.StreamState {

    private volatile boolean complete;
    private volatile boolean failed;
    private volatile String failureMessage;

    @Override
    public boolean isComplete() {
        return complete;
    }

    @Override
    public boolean isFailed() {
        return failed;
    }

    @Override
    public String failureMessage() {
        return failureMessage;
    }

    synchronized void markComplete() {
        complete = true;
        failed = false;
    }

    synchronized void markFailed(String message) {
        if (complete) {
            return;
        }
        failureMessage = message == null || message.isEmpty() ? "远程音频下载失败" : message;
        failed = true;
    }
}
