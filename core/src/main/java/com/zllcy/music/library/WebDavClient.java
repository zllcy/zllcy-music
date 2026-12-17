package com.zllcy.music.library;

import com.zllcy.music.util.TextUtils;

import com.zllcy.music.AppVersion;
import com.zllcy.music.net.HttpTransport;
import com.zllcy.music.net.RequestTimeoutException;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;

import javax.net.ssl.SSLHandshakeException;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.StringReader;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.cert.CertPathBuilderException;
import java.security.cert.CertPathValidatorException;
import java.security.cert.CertificateException;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;

/**
 * 最小可用的 WebDAV 客户端：预置 Basic Auth，使用 PROPFIND Depth 1 列目录，GET 下载文件。
 *
 * <p>只实现音乐库需要的只读能力，不包含上传、移动、锁定等操作。底层 HTTP 请求通过
 * 注入的 {@link HttpTransport} 完成，核心层不绑定特定平台的 HTTP 客户端。</p>
 */
public final class WebDavClient {

    private static final String DAV_NS = "DAV:";
    private static final String USER_AGENT = "ZLLCY-MUSIC/" + AppVersion.get();
    private static final Duration REQUEST_TIMEOUT = Duration.ofMinutes(2);
    private static final String PROPFIND_BODY = """
            <?xml version="1.0" encoding="utf-8"?>
            <d:propfind xmlns:d="DAV:">
              <d:prop>
                <d:displayname/>
                <d:resourcetype/>
                <d:getcontentlength/>
                <d:getlastmodified/>
              </d:prop>
            </d:propfind>
            """;

    private final URI rootUri;
    private final String authorization;
    private final HttpTransport transport;

    public WebDavClient(WebDavConfig config, HttpTransport transport) {
        if (config == null || !config.isComplete()) {
            throw new IllegalArgumentException("WebDAV 服务器地址不能为空");
        }
        if (transport == null) {
            throw new IllegalArgumentException("HTTP 传输实现不能为空");
        }
        URI baseUri = URI.create(config.url().endsWith("/") ? config.url() : config.url() + "/");
        this.rootUri = resolveRoot(baseUri, config.root());
        this.authorization = basicAuthorization(config.username(), config.password());
        this.transport = transport;
    }

    public URI rootUri() {
        return rootUri;
    }

    /** 只读取根目录，用于在保存前验证地址、账号和权限。返回根目录下的条目数量。 */
    public int testConnection() throws IOException, InterruptedException {
        return parse(rootUri, propfind(rootUri, 1)).size();
    }

    /** 列出目录下一层条目，包含子目录本身，不包含目录自己。 */
    public List<Entry> list(URI directory) throws IOException, InterruptedException {
        return parse(directory, propfind(directory, 1));
    }

    /** 下载远程文件到目标路径。目标通常是暂存文件，由调用方负责原子移动。 */
    public void download(URI file, Path target, BooleanSupplier cancelled) throws IOException, InterruptedException {
        try (HttpTransport.Response response = send(file, "GET", Map.of(), null)) {
            int status = response.statusCode();
            if (status != 200 && status != 206) {
                throw httpError(status);
            }
            String contentType = header(response, "Content-Type").toLowerCase(Locale.ROOT);
            if (contentType.contains("text/html")) {
                throw new IOException("下载到的是网页而不是音频，请检查 WebDAV 登录状态");
            }

            long expectedLength = contentLength(response);
            Path parent = target.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            long downloaded = 0;
            try (InputStream input = new BufferedInputStream(response.body(), 64 * 1024);
                 OutputStream output = Files.newOutputStream(target,
                         StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING,
                         StandardOpenOption.WRITE)) {
                byte[] buffer = new byte[64 * 1024];
                int read;
                while ((read = input.read(buffer)) != -1) {
                    if (cancelled != null && cancelled.getAsBoolean()) {
                        throw new CancellationException("下载已取消");
                    }
                    output.write(buffer, 0, read);
                    downloaded += read;
                }
            }
            if (expectedLength >= 0 && downloaded != expectedLength) {
                // 连接被服务器或中间网络提前关闭时，部分 HTTP 客户端会正常返回 EOF。
                throw new IOException("远程音频下载不完整（已收到 " + downloaded + " 字节）");
            }
        }
    }

    /**
     * 只下载文件开头的一段，用于扫描时读取远程标签和封面。
     *
     * <p>请求带 Range，正常情况下服务器返回 206；如果服务器忽略 Range 而返回 200，
     * 也会在读取够指定字节后主动关闭连接，避免为了标签下载整首歌曲。</p>
     */
    public long downloadPrefix(URI file, Path target, long maxBytes, BooleanSupplier cancelled)
            throws IOException, InterruptedException {
        if (maxBytes <= 0) {
            return 0;
        }
        try (HttpTransport.Response response = send(file, "GET",
                Map.of("Range", "bytes=0-" + (maxBytes - 1)), null)) {
            int status = response.statusCode();
            if (status == 416) {
                // 空文件或范围无效，按 0 字节处理，后续标签读取会回退到文件名。
                Path parent = target.getParent();
                if (parent != null) {
                    Files.createDirectories(parent);
                }
                Files.write(target, new byte[0]);
                return 0;
            }
            if (status != 200 && status != 206) {
                throw httpError(status);
            }
            String contentType = header(response, "Content-Type").toLowerCase(Locale.ROOT);
            if (contentType.contains("text/html")) {
                throw new IOException("下载到的是网页而不是音频，请检查 WebDAV 登录状态");
            }

            Path parent = target.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            long downloaded = 0;
            try (InputStream input = new BufferedInputStream(response.body(), 64 * 1024);
                 OutputStream output = Files.newOutputStream(target,
                         StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING,
                         StandardOpenOption.WRITE)) {
                byte[] buffer = new byte[(int) Math.min(64 * 1024, maxBytes)];
                while (downloaded < maxBytes) {
                    if (cancelled != null && cancelled.getAsBoolean()) {
                        throw new CancellationException("下载已取消");
                    }
                    int read = input.read(buffer, 0, (int) Math.min(buffer.length, maxBytes - downloaded));
                    if (read < 0) {
                        break;
                    }
                    output.write(buffer, 0, read);
                    downloaded += read;
                }
            }
            return downloaded;
        }
    }

    private String propfind(URI directory, int depth) throws IOException, InterruptedException {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Depth", String.valueOf(depth));
        headers.put("Content-Type", "application/xml; charset=utf-8");
        try (HttpTransport.Response response = send(directory, "PROPFIND", headers,
                PROPFIND_BODY.getBytes(StandardCharsets.UTF_8))) {
            int status = response.statusCode();
            if (status != 207 && status != 200) {
                throw httpError(status);
            }
            String body;
            try (InputStream input = response.body()) {
                body = new String(readAllBytes(input), StandardCharsets.UTF_8);
            }
            String contentType = header(response, "Content-Type").toLowerCase(Locale.ROOT);
            if (contentType.contains("text/html") || looksLikeHtml(body)) {
                throw new IOException("WebDAV 返回了登录页面，请使用跳转后的最终服务器地址");
            }
            return body;
        }
    }

    /**
     * 发送带通用请求头与超时设置的请求；平台实现把超时统一抛为
     * {@link RequestTimeoutException}，核心层再映射为面向用户的中文提示。
     */
    private HttpTransport.Response send(URI uri, String method,
                                        Map<String, String> headers, byte[] body)
            throws IOException, InterruptedException {
        Map<String, String> allHeaders = new LinkedHashMap<>();
        allHeaders.put("User-Agent", USER_AGENT);
        if (authorization != null) {
            allHeaders.put("Authorization", authorization);
        }
        if (headers != null) {
            allHeaders.putAll(headers);
        }
        HttpTransport.Request request = new HttpTransport.Request(
                uri, method, allHeaders, body, REQUEST_TIMEOUT);
        try {
            return transport.send(request);
        } catch (RequestTimeoutException e) {
            throw new IOException("连接 WebDAV 超时");
        } catch (SSLHandshakeException e) {
            throw tlsError(e);
        }
    }

    private static String header(HttpTransport.Response response, String name) {
        String value = response.header(name);
        return value == null ? "" : value;
    }

    private static long contentLength(HttpTransport.Response response) {
        String value = response.header("Content-Length");
        if (value == null || TextUtils.isBlank(value)) {
            return -1L;
        }
        try {
            return Long.parseLong(TextUtils.strip(value));
        } catch (NumberFormatException e) {
            return -1L;
        }
    }

    private static boolean looksLikeHtml(String body) {
        if (body == null) {
            return false;
        }
        String value = TextUtils.stripLeading(body).toLowerCase(Locale.ROOT);
        return (value.startsWith("<!doctype html") || value.startsWith("<html"))
                && !value.contains("multistatus");
    }

    private List<Entry> parse(URI directory, String xml) throws IOException {
        if (xml == null || TextUtils.isBlank(xml)) {
            return List.of();
        }
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            setFeature(factory, "http://apache.org/xml/features/disallow-doctype-decl", true);
            setFeature(factory, "http://xml.org/sax/features/external-general-entities", false);
            setFeature(factory, "http://xml.org/sax/features/external-parameter-entities", false);
            try {
                factory.setXIncludeAware(false);
            } catch (RuntimeException ignored) {
                // Android 的 XML 解析器不支持 XInclude 配置。
            }
            try {
                factory.setExpandEntityReferences(false);
            } catch (RuntimeException ignored) {
                // 部分平台实现不支持显式关闭实体展开。
            }

            Document document = factory.newDocumentBuilder()
                    .parse(new InputSource(new StringReader(xml)));
            NodeList responses = document.getElementsByTagNameNS(DAV_NS, "response");
            List<Entry> entries = new ArrayList<>();
            for (int i = 0; i < responses.getLength(); i++) {
                Node node = responses.item(i);
                if (!(node instanceof Element response)) {
                    continue;
                }
                Element hrefElement = firstChild(response, DAV_NS, "href");
                if (hrefElement == null) {
                    continue;
                }
                URI href = resolveHref(directory, text(hrefElement));
                if (href == null || sameResource(href, directory)) {
                    continue;
                }

                Element prop = successfulProp(response);
                if (prop == null) {
                    continue;
                }
                Element resourceType = firstChild(prop, DAV_NS, "resourcetype");
                boolean directoryEntry = resourceType != null
                        && firstChild(resourceType, DAV_NS, "collection") != null;
                if (directoryEntry && !href.getPath().endsWith("/")) {
                    href = withTrailingSlash(href);
                }

                String name = text(firstChild(prop, DAV_NS, "displayname"));
                if (TextUtils.isBlank(name)) {
                    name = lastSegment(href.getPath());
                }
                if (TextUtils.isBlank(name)) {
                    continue;
                }
                long size = parseLong(text(firstChild(prop, DAV_NS, "getcontentlength")));
                long modified = parseModified(text(firstChild(prop, DAV_NS, "getlastmodified")));
                entries.add(new Entry(href, name, directoryEntry, size, modified));
            }
            return entries;
        } catch (ParserConfigurationException | SAXException e) {
            throw new IOException("无法解析 WebDAV 目录响应，请确认地址指向 WebDAV 服务", e);
        }
    }

    private static Element successfulProp(Element response) {
        NodeList propstats = response.getElementsByTagNameNS(DAV_NS, "propstat");
        for (int i = 0; i < propstats.getLength(); i++) {
            Node node = propstats.item(i);
            if (!(node instanceof Element propstat)) {
                continue;
            }
            Element status = firstChild(propstat, DAV_NS, "status");
            if (status == null || text(status).contains(" 200 ")) {
                Element prop = firstChild(propstat, DAV_NS, "prop");
                if (prop != null) {
                    return prop;
                }
            }
        }
        return firstChild(response, DAV_NS, "prop");
    }

    private static Element firstChild(Element parent, String namespace, String localName) {
        if (parent == null) {
            return null;
        }
        NodeList children = parent.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node node = children.item(i);
            if (node.getNodeType() != Node.ELEMENT_NODE) {
                continue;
            }
            String nodeNamespace = node.getNamespaceURI();
            String nodeName = node.getLocalName();
            if (localName.equals(nodeName == null ? node.getNodeName() : nodeName)
                    && (namespace == null ? nodeNamespace == null : namespace.equals(nodeNamespace))) {
                return (Element) node;
            }
        }
        return null;
    }

    private static String text(Element element) {
        return element == null ? "" : TextUtils.strip(element.getTextContent());
    }

    private static URI resolveHref(URI directory, String hrefText) {
        if (hrefText == null || TextUtils.isBlank(hrefText)) {
            return null;
        }
        String value = TextUtils.strip(hrefText);
        try {
            URI href = new URI(value);
            return href.isAbsolute() ? href : directory.resolve(href);
        } catch (URISyntaxException e) {
            try {
                URI href = new URI(encodeIllegalCharacters(value));
                return href.isAbsolute() ? href : directory.resolve(href);
            } catch (URISyntaxException ignored) {
                return null;
            }
        }
    }

    /**
     * 部分 WebDAV 服务器返回未编码的中文或空格。这里只转义非 ASCII、空格和控制字符，
     * 保留已有的百分号转义，避免重复编码。
     */
    private static String encodeIllegalCharacters(String value) {
        StringBuilder encoded = new StringBuilder(value.length() + 24);
        value.codePoints().forEach(codePoint -> {
            if (codePoint <= 0x20 || codePoint > 0x7e) {
                byte[] bytes = new String(Character.toChars(codePoint)).getBytes(StandardCharsets.UTF_8);
                for (byte b : bytes) {
                    encoded.append('%').append(String.format(Locale.ROOT, "%02X", b));
                }
            } else {
                encoded.append((char) codePoint);
            }
        });
        return encoded.toString();
    }

    private static boolean sameResource(URI first, URI second) {
        return pathKey(first).equals(pathKey(second));
    }

    private static String pathKey(URI uri) {
        String path = uri.getPath();
        if (path == null || path.isEmpty()) {
            path = "/";
        }
        while (path.length() > 1 && path.endsWith("/")) {
            path = path.substring(0, path.length() - 1);
        }
        return path;
    }

    private static URI withTrailingSlash(URI uri) {
        try {
            String path = uri.getPath();
            return new URI(uri.getScheme(), uri.getAuthority(),
                    path.endsWith("/") ? path : path + "/", uri.getQuery(), uri.getFragment());
        } catch (URISyntaxException e) {
            return uri;
        }
    }

    private static String lastSegment(String path) {
        if (path == null) {
            return "";
        }
        String value = path;
        while (value.length() > 1 && value.endsWith("/")) {
            value = value.substring(0, value.length() - 1);
        }
        int slash = value.lastIndexOf('/');
        return slash >= 0 ? value.substring(slash + 1) : value;
    }

    private static long parseLong(String value) {
        if (value == null || TextUtils.isBlank(value)) {
            return 0;
        }
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static long parseModified(String value) {
        if (value == null || TextUtils.isBlank(value)) {
            return 0;
        }
        try {
            return ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME)
                    .toInstant().toEpochMilli();
        } catch (DateTimeParseException e) {
            return 0;
        }
    }

    private static URI resolveRoot(URI base, String root) {
        if (root == null || TextUtils.isBlank(root)) {
            return base;
        }
        String encoded = encodePath(root);
        return base.resolve(encoded + "/");
    }

    private static String encodePath(String path) {
        StringBuilder encoded = new StringBuilder();
        for (String segment : path.split("/")) {
            if (segment.isEmpty()) {
                continue;
            }
            if (!encoded.isEmpty()) {
                encoded.append('/');
            }
            encoded.append(URLEncoder.encode(segment, StandardCharsets.UTF_8).replace("+", "%20"));
        }
        return encoded.toString();
    }

    private static String basicAuthorization(String username, String password) {
        if (username == null || TextUtils.isBlank(username)) {
            return null;
        }
        String token = username + ":" + (password == null ? "" : password);
        return "Basic " + Base64.getEncoder()
                .encodeToString(token.getBytes(StandardCharsets.UTF_8));
    }

    /** 区分证书链不受信任和普通的 TLS 握手失败，避免把缺少加密算法误报为证书错误。 */
    private static IOException tlsError(SSLHandshakeException e) {
        for (Throwable cause = e.getCause(); cause != null; cause = cause.getCause()) {
            if (cause instanceof CertificateException
                    || cause instanceof CertPathValidatorException
                    || cause instanceof CertPathBuilderException) {
                return new IOException("WebDAV 的 HTTPS 证书校验失败", e);
            }
        }
        return new IOException("WebDAV 的 HTTPS 握手失败，请检查服务器的 TLS 配置", e);
    }

    private static IOException httpError(int status) {
        String message = switch (status) {
            case 400 -> "WebDAV 请求格式不被服务器接受";
            case 401 -> "WebDAV 用户名或密码不正确";
            case 403 -> "没有访问该 WebDAV 目录的权限";
            case 404 -> "WebDAV 路径不存在，请检查服务器地址和音乐根目录";
            case 405, 501 -> "服务器不支持 WebDAV（PROPFIND 被拒绝）";
            case 423 -> "WebDAV 目录被锁定";
            case 500, 502, 503, 504 -> "WebDAV 服务器暂时不可用（HTTP " + status + "）";
            default -> "WebDAV 服务器返回 HTTP " + status;
        };
        return new IOException(message);
    }

    private static byte[] readAllBytes(InputStream input) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int read;
        while ((read = input.read(buffer)) >= 0) {
            out.write(buffer, 0, read);
        }
        return out.toByteArray();
    }

    private static void setFeature(DocumentBuilderFactory factory, String feature, boolean value) {
        try {
            factory.setFeature(feature, value);
        } catch (ParserConfigurationException | RuntimeException ignored) {
            // 解析器不支持该安全特性时继续使用其余防护。
        }
    }

    /** 一个 WebDAV 目录条目。目录的 {@code uri} 始终带结尾斜杠，便于继续 PROPFIND。 */
    public record Entry(URI uri, String name, boolean directory, long size, long modified) {
    }
}
