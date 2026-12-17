package com.zllcy.music.library;

import com.zllcy.music.util.TextUtils;

import java.net.URI;
import java.util.Locale;

/**
 * 一个 WebDAV 音源连接。地址是服务器基础地址（例如 {@code https://nas.example.com/dav}），
 * 根目录是相对它的音乐文件夹（例如 {@code Music/Song}）。
 *
 * <p>配置对象可能包含密码，{@link #toString()} 不会输出密码。</p>
 */
public record WebDavConfig(String url, String username, String password, String root) {

    public WebDavConfig {
        url = normalizeUrl(url);
        username = username == null ? "" : TextUtils.strip(username);
        password = password == null ? "" : password;
        root = normalizeRoot(root);
    }

    public boolean isComplete() {
        return !TextUtils.isBlank(url);
    }

    /** 用于区分不同音源的缓存键，不包含账号密码。 */
    public String sourceKey() {
        return "webdav|" + url.toLowerCase(Locale.ROOT) + "|" + root;
    }

    /** 完整音乐地址，用于界面展示和日志。 */
    public String displayLocation() {
        return TextUtils.isBlank(root) ? url : url + "/" + root;
    }

    public String displayHost() {
        try {
            String host = URI.create(url).getHost();
            return host == null || TextUtils.isBlank(host) ? url : host;
        } catch (IllegalArgumentException e) {
            return url;
        }
    }

    /** 侧边栏使用的短名称：优先显示根目录最后一级，否则显示主机名。 */
    public String displayName() {
        if (!TextUtils.isBlank(root)) {
            int slash = root.lastIndexOf('/');
            return slash >= 0 ? root.substring(slash + 1) : root;
        }
        return displayHost();
    }

    private static String normalizeUrl(String value) {
        String url = value == null ? "" : TextUtils.strip(value);
        if (url.isEmpty()) {
            return "";
        }
        if (url.startsWith("//")) {
            url = "https:" + url;
        } else if (!url.startsWith("http://") && !url.startsWith("https://")) {
            url = "https://" + url;
        }
        while (url.endsWith("/")) {
            url = url.substring(0, url.length() - 1);
        }
        return url;
    }

    private static String normalizeRoot(String value) {
        if (value == null) {
            return "";
        }
        String root = TextUtils.strip(value).replace('\\', '/').replaceAll("/{2,}", "/");
        while (root.startsWith("/")) {
            root = root.substring(1);
        }
        while (root.endsWith("/")) {
            root = root.substring(0, root.length() - 1);
        }
        return root;
    }

    @Override
    public String toString() {
        return "WebDavConfig[url=" + url + ", username=" + username + ", root=" + root + "]";
    }
}
