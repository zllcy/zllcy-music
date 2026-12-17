package com.zllcy.music.playback;

import java.io.EOFException;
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
 *
 * <p>远程音频边下边播时文件还在增长，文件头可能尚未下载完整；此时
 * {@link #probe(Path, boolean)} 返回 {@link Probe#UNKNOWN}，由调用方稍后重试，
 * 避免把尚未到齐的 FLAC 误判成普通格式。</p>
 */
final class FlacContentDetector {

    /** 避免异常标签长度导致跳过过多数据。 */
    private static final long MAX_ID3_TAG_BYTES = 16L * 1024 * 1024;
    private static final int MAX_ID3_TAGS = 4;

    private FlacContentDetector() {
    }

    static boolean isFlac(Path file) {
        return probe(file, true) == Probe.FLAC;
    }

    static Probe probe(Path file, boolean downloadComplete) {
        try (InputStream input = Files.newInputStream(file)) {
            byte[] head = input.readNBytes(10);
            int tags = 0;
            while (true) {
                if (head.length >= 4
                        && head[0] == 'f' && head[1] == 'L' && head[2] == 'a' && head[3] == 'C') {
                    return Probe.FLAC;
                }
                if (startsWith(head, "ID3") && head.length < 10) {
                    // ID3 标签头还没下载完整，此时不能提前判成普通格式。
                    return downloadComplete ? Probe.NOT_FLAC : Probe.UNKNOWN;
                }
                if (isId3v2(head)) {
                    long tagSize = synchsafeSize(head, 6);
                    long skip = tagSize + ((head[5] & 0x10) != 0 ? 10 : 0);
                    if (skip < 0 || skip > MAX_ID3_TAG_BYTES) {
                        return Probe.NOT_FLAC;
                    }
                    try {
                        input.skipNBytes(skip);
                    } catch (EOFException e) {
                        return downloadComplete ? Probe.NOT_FLAC : Probe.UNKNOWN;
                    }
                    head = input.readNBytes(10);
                    tags++;
                    if (tags >= MAX_ID3_TAGS) {
                        return Probe.NOT_FLAC;
                    }
                    continue;
                }
                if (head.length >= 4) {
                    // MP3 帧同步或以其他格式开头，已经可以排除 FLAC。
                    return Probe.NOT_FLAC;
                }
                // 文件还在增长，等更多文件头到齐后再判断。
                return downloadComplete ? Probe.NOT_FLAC : Probe.UNKNOWN;
            }
        } catch (IOException | RuntimeException e) {
            return Probe.UNKNOWN;
        }
    }

    private static boolean startsWith(byte[] bytes, String prefix) {
        if (bytes.length < prefix.length()) {
            return false;
        }
        for (int i = 0; i < prefix.length(); i++) {
            if (bytes[i] != (byte) prefix.charAt(i)) {
                return false;
            }
        }
        return true;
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

    enum Probe {
        FLAC,
        NOT_FLAC,
        UNKNOWN
    }
}
