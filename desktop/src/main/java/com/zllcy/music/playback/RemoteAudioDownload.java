package com.zllcy.music.playback;

import org.kc7bfi.jflac.io.RandomFileInputStream;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 记录一次远程音频下载的进度，供边下边播的 FLAC 解码器等待尚未到达的数据。
 *
 * <p>音频直接写入最终缓存文件，下载完成前文件会持续增长。读取端通过
 * {@link #awaitAvailable(long)} 阻塞到所需字节已经落盘，因此 jFLAC 不会把
 * 暂时性的文件末尾误判成歌曲结束。下载完成后，文件大小与资料库记录一致，
 * 下次播放即可直接当作缓存命中。</p>
 */
final class RemoteAudioDownload {

    private static final long POLL_MILLIS = 25;

    private final Path file;
    private final long expectedSize;
    private volatile Status status = Status.WAITING;
    private volatile String error = "";

    RemoteAudioDownload(Path file, long expectedSize) {
        this.file = file;
        this.expectedSize = Math.max(0, expectedSize);
    }

    Path file() {
        return file;
    }

    long expectedSize() {
        return expectedSize;
    }

    Status status() {
        return status;
    }

    boolean isComplete() {
        return status == Status.COMPLETE;
    }

    void markDownloading() {
        if (status == Status.WAITING) {
            status = Status.DOWNLOADING;
        }
    }

    void markComplete() {
        status = Status.COMPLETE;
    }

    void markCancelled() {
        if (status != Status.COMPLETE) {
            status = Status.CANCELLED;
        }
    }

    void markFailed(String message) {
        error = message == null || message.isBlank() ? "未知错误" : message;
        status = Status.FAILED;
    }

    String failureMessage() {
        return "远程音频下载失败：" + error;
    }

    /** 等待下载线程创建目标文件；下载失败时立即抛出，而不是一直等到超时。 */
    Path awaitFile() throws IOException {
        while (true) {
            if (Files.isRegularFile(file)) {
                return file;
            }
            Status current = status;
            if (current == Status.FAILED) {
                throw new IOException(failureMessage());
            }
            if (current == Status.COMPLETE || current == Status.CANCELLED) {
                if (Files.isRegularFile(file)) {
                    return file;
                }
                throw new IOException("远程音频文件尚未创建");
            }
            sleep();
        }
    }

    /**
     * 等待文件中至少存在 {@code targetBytes} 个字节。
     * 下载完成或取消后即使数据不足也直接返回，由读取端按 EOF 处理。
     */
    void awaitAvailable(long targetBytes) throws IOException {
        while (true) {
            if (fileSize() >= targetBytes) {
                return;
            }
            Status current = status;
            if (current == Status.FAILED) {
                throw new IOException(failureMessage());
            }
            if (current == Status.COMPLETE || current == Status.CANCELLED) {
                return;
            }
            sleep();
        }
    }

    RandomFileInputStream openGrowing() throws IOException {
        return new GrowingRandomFileInputStream(this, awaitFile().toFile());
    }

    private long fileSize() {
        try {
            return Files.size(file);
        } catch (IOException e) {
            return 0;
        }
    }

    private static void sleep() throws IOException {
        try {
            Thread.sleep(POLL_MILLIS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("远程音频播放已取消", e);
        }
    }

    enum Status {
        WAITING,
        DOWNLOADING,
        COMPLETE,
        FAILED,
        CANCELLED
    }
}
