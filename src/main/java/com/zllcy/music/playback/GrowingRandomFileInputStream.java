package com.zllcy.music.playback;

import org.kc7bfi.jflac.io.RandomFileInputStream;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;

/**
 * 可读取“仍在增长”的本地缓存文件的 jFLAC 输入流。
 *
 * <p>普通 {@link RandomFileInputStream} 读到当前文件末尾会直接返回 EOF，
 * 边下边播时会被误认为歌曲结束。这里在读取前等待下载线程把对应字节写入文件；
 * 文件整体长度使用资料库记录的远程文件大小，保证 jFLAC 的跳转计算仍然有效。</p>
 */
final class GrowingRandomFileInputStream extends RandomFileInputStream {

    /** 一次最多等待 64 KiB，避免解码器请求大缓冲区时过度等待。 */
    private static final int MAX_WAIT_BYTES = 64 * 1024;

    private final RemoteAudioDownload download;

    GrowingRandomFileInputStream(RemoteAudioDownload download, File file) throws FileNotFoundException {
        super(file);
        this.download = download;
    }

    @Override
    public int read() throws IOException {
        download.awaitAvailable(getPosition() + 1);
        return super.read();
    }

    @Override
    public int read(byte[] bytes) throws IOException {
        return read(bytes, 0, bytes.length);
    }

    @Override
    public int read(byte[] bytes, int offset, int length) throws IOException {
        if (length == 0) {
            return 0;
        }
        download.awaitAvailable(getPosition() + Math.min(length, MAX_WAIT_BYTES));
        return super.read(bytes, offset, length);
    }

    @Override
    public long getLength() throws IOException {
        long expected = download.expectedSize();
        return expected > 0 ? expected : super.getLength();
    }
}
