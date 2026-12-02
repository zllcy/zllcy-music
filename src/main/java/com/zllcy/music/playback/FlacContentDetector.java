package com.zllcy.music.playback;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 通过文件头判断是否为 FLAC 内容。
 *
 * <p>部分文件的后缀与实际内容不一致（例如实际是 MP3 的 .flac 文件）。
 * JavaFX Media 会按内容识别格式，而 FLAC 需要交给单独的 Java Sound 解码器，
 * 因此播放前读取文件头，跳过可能存在的 ID3v2 标签后再查找 {@code fLaC} 标识。</p>
 */
final class FlacContentDetector {

    /** 避免异常标签长度导致跳过过多数据。 */
    private static final long MAX_ID3_TAG_BYTES = 16L * 1024 * 1024;
    private static final int MAX_ID3_TAGS = 4;

    private FlacContentDetector() {
    }

    static boolean isFlac(Path file) {
        try (InputStream input = new BufferedInputStream(Files.newInputStream(file), 8192)) {
            byte[] head = input.readNBytes(10);
            int tags = 0;
            while (tags < MAX_ID3_TAGS && isId3v2(head)) {
                long tagSize = synchsafeSize(head, 6);
                long skip = tagSize + ((head[5] & 0x10) != 0 ? 10 : 0);
                if (skip < 0 || skip > MAX_ID3_TAG_BYTES) {
                    return false;
                }
                input.skipNBytes(skip);
                head = input.readNBytes(10);
                tags++;
            }
            return head.length >= 4
                    && head[0] == 'f' && head[1] == 'L' && head[2] == 'a' && head[3] == 'C';
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    private static boolean isId3v2(byte[] head) {
        return head.length >= 10
                && head[0] == 'I' && head[1] == 'D' && head[2] == '3'
                && (head[3] & 0xff) != 0xff
                && (head[4] & 0xff) != 0xff
                && (head[6] & 0x80) == 0
                && (head[7] & 0x80) == 0
                && (head[8] & 0x80) == 0
                && (head[9] & 0x80) == 0;
    }

    /** ID3v2 的大小字段是每个字节只使用低 7 位的 synchsafe 整数。 */
    private static long synchsafeSize(byte[] head, int offset) {
        return ((long) (head[offset] & 0x7f) << 21)
                | ((long) (head[offset + 1] & 0x7f) << 14)
                | ((long) (head[offset + 2] & 0x7f) << 7)
                | (head[offset + 3] & 0x7f);
    }
}
