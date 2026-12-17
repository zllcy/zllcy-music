package com.zllcy.music.library;

import java.nio.file.Path;

/**
 * 音频元数据读取接口。桌面端由 jaudiotagger 实现，Android 端可替换为平台解码器或
 * 其他纯 Java 实现；核心扫描流程只依赖本接口与返回的 {@link ExtractedMetadata}。
 */
public interface MetadataReader {

    /** 读取完整标签，缺失字段允许由文件名和所在目录补全。 */
    ExtractedMetadata read(Path file);

    /**
     * 只读取音频标签，不拿临时文件名或所在目录补全缺失字段。
     * 远程扫描使用临时文件保存下载的前缀，必须避免临时路径污染歌曲信息。
     */
    ExtractedMetadata readTags(Path file);

    /** 从「歌手 - 标题」形式的文件名推导基础元数据。 */
    static ParsedName parseFileName(String rawBaseName) {
        return MetadataFileName.parse(rawBaseName);
    }

    record ParsedName(String artist, String title, int trackNumber) {
    }
}
