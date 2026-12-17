package com.zllcy.music.model;

import com.zllcy.music.util.TextUtils;

import java.util.Locale;

/** 资料库音乐来源。当前支持本地文件夹和标准 WebDAV 服务器。 */
public enum SourceType {

    LOCAL("本地文件夹"),
    WEBDAV("WebDAV");

    private final String displayName;

    SourceType(String displayName) {
        this.displayName = displayName;
    }

    public String displayName() {
        return displayName;
    }

    public static SourceType fromConfig(String value) {
        if (value == null || TextUtils.isBlank(value)) {
            return LOCAL;
        }
        try {
            return valueOf(TextUtils.strip(value).toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return LOCAL;
        }
    }
}
