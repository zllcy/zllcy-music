package com.zllcy.music.update;

/**
 * GitHub Release 中与自动更新相关的信息。
 *
 * @param version     去掉前缀 v 的版本号
 * @param tagName     Release 标签名
 * @param releaseUrl  Release 页面地址
 * @param assetName   Windows 便携包文件名
 * @param downloadUrl 更新包下载地址
 * @param sha256      更新包 SHA-256，可能为空
 * @param size        更新包大小，未知时为 0
 * @param notes       Release 说明
 */
public record UpdateInfo(
        String version,
        String tagName,
        String releaseUrl,
        String assetName,
        String downloadUrl,
        String sha256,
        long size,
        String notes
) {
}
