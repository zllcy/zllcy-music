package com.zllcy.music.android.data;

import com.zllcy.music.net.HttpTransport;
import com.zllcy.music.net.RequestTimeoutException;

import java.io.ByteArrayInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import javax.net.ssl.SSLHandshakeException;
import javax.net.ssl.SSLException;

import okhttp3.Call;
import okhttp3.Headers;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.RequestBody;
import okhttp3.ResponseBody;

/**
 * 基于 OkHttp 的 Android HTTP 实现，支持 WebDAV 的 PROPFIND 等自定义方法。
 *
 * <p>Android 内置的 {@code HttpURLConnection}（OkHttp 2 派生实现）只允许
 * OPTIONS、GET、HEAD、POST、PUT、DELETE、TRACE、PATCH 等标准方法，
 * 调用 {@code setRequestMethod("PROPFIND")} 会直接抛出 IllegalArgumentException，
 * 因此这里统一使用 OkHttp 发送请求，并保留重定向跟随、超时与取消行为的原有约定。</p>
 */
public final class AndroidHttpTransport implements HttpTransport {

    private static final int MAX_REDIRECTS = 5;
    private static final int DEFAULT_CONNECT_TIMEOUT_MS = 12_000;

    private final OkHttpClient baseClient;

    public AndroidHttpTransport() {
        baseClient = new OkHttpClient.Builder()
                // 重定向由本类手动处理，便于保留请求方法并统一错误提示。
                .followRedirects(false)
                .followSslRedirects(false)
                .build();
    }

    @Override
    public Response send(Request request) throws IOException, InterruptedException {
        if (request == null || request.uri() == null) {
            throw new IOException("请求地址不能为空");
        }
        URI uri = request.uri();
        String method = request.method() == null ? "GET" : request.method();
        byte[] body = request.body();
        for (int redirects = 0; redirects <= MAX_REDIRECTS; redirects++) {
            checkInterrupted();
            Call call = open(uri, method, request, body);
            Response response;
            try {
                response = execute(call, request);
            } catch (SocketTimeoutException error) {
                call.cancel();
                throw new RequestTimeoutException("连接请求超时", error);
            } catch (SSLHandshakeException error) {
                call.cancel();
                throw error;
            } catch (IOException error) {
                call.cancel();
                SSLHandshakeException handshake = findHandshake(error);
                if (handshake != null) {
                    throw handshake;
                }
                throw error;
            }

            int status = response.statusCode();
            if (isRedirect(status)) {
                String location = response.header("Location");
                response.close();
                if (location == null || location.trim().isEmpty()) {
                    throw new IOException("服务器重定向缺少 Location");
                }
                URI next;
                try {
                    next = uri.resolve(location.trim());
                } catch (IllegalArgumentException error) {
                    throw new IOException("服务器重定向地址无效", error);
                }
                if (status == 303 || ((status == 301 || status == 302) && "POST".equalsIgnoreCase(method))) {
                    method = "GET";
                    body = new byte[0];
                }
                uri = next;
                continue;
            }
            return response;
        }
        throw new IOException("服务器重定向次数过多");
    }

    private Call open(URI uri, String method, Request request, byte[] body) throws IOException {
        String protocol = uri.getScheme();
        if (!"http".equalsIgnoreCase(protocol) && !"https".equalsIgnoreCase(protocol)) {
            throw new IOException("不支持的协议：" + protocol);
        }
        String url;
        try {
            url = uri.toASCIIString();
        } catch (IllegalArgumentException error) {
            throw new IOException("请求地址无效：" + uri, error);
        }
        long timeoutMs = request.timeout() == null ? 120_000 : Math.max(1, request.timeout().toMillis());
        int connectTimeout = (int) Math.min(Integer.MAX_VALUE,
                Math.max(1000, Math.min(DEFAULT_CONNECT_TIMEOUT_MS, timeoutMs)));
        int readTimeout = (int) Math.min(Integer.MAX_VALUE, Math.max(1000, timeoutMs));
        OkHttpClient client = baseClient.newBuilder()
                .connectTimeout(connectTimeout, TimeUnit.MILLISECONDS)
                .readTimeout(readTimeout, TimeUnit.MILLISECONDS)
                .writeTimeout(readTimeout, TimeUnit.MILLISECONDS)
                .build();

        okhttp3.Request.Builder builder = new okhttp3.Request.Builder().url(url);
        boolean hasAcceptEncoding = false;
        String contentTypeValue = null;
        for (Map.Entry<String, String> header : request.headers().entrySet()) {
            if (header.getKey() == null || header.getValue() == null) {
                continue;
            }
            if ("Accept-Encoding".equalsIgnoreCase(header.getKey())) {
                hasAcceptEncoding = true;
            }
            if ("Content-Length".equalsIgnoreCase(header.getKey())) {
                continue;
            }
            if ("Content-Type".equalsIgnoreCase(header.getKey())) {
                contentTypeValue = header.getValue();
                continue;
            }
            builder.header(header.getKey(), header.getValue());
        }
        if (!hasAcceptEncoding) {
            // 避免透明 gzip 解压导致 Content-Length 与实际下载字节数不一致（与桌面端保持一致）。
            builder.header("Accept-Encoding", "identity");
        }

        boolean forbidsBody = "GET".equalsIgnoreCase(method) || "HEAD".equalsIgnoreCase(method);
        boolean requiresBody = "POST".equalsIgnoreCase(method)
                || "PUT".equalsIgnoreCase(method)
                || "PATCH".equalsIgnoreCase(method);
        RequestBody requestBody = null;
        byte[] payload = body == null ? new byte[0] : body;
        if (!forbidsBody && (payload.length > 0 || requiresBody)) {
            MediaType mediaType = contentTypeValue == null ? null : MediaType.get(contentTypeValue);
            requestBody = RequestBody.create(payload, mediaType);
        }
        try {
            builder.method(method, requestBody);
        } catch (IllegalArgumentException error) {
            throw new IOException("不支持的请求方法：" + method, error);
        }
        return client.newCall(builder.build());
    }

    private Response execute(Call call, Request request) throws IOException, InterruptedException {
        checkInterrupted();
        okhttp3.Response response;
        try {
            response = call.execute();
        } catch (SocketTimeoutException error) {
            throw error;
        } catch (SSLHandshakeException error) {
            throw error;
        } catch (IOException error) {
            if (Thread.currentThread().isInterrupted()) {
                call.cancel();
                throw new InterruptedException("请求已取消");
            }
            throw error;
        }
        Map<String, String> headers = new LinkedHashMap<>();
        Headers rawHeaders = response.headers();
        Map<String, StringBuilder> merged = new LinkedHashMap<>();
        for (int i = 0; i < rawHeaders.size(); i++) {
            String name = rawHeaders.name(i);
            if (name == null) {
                continue;
            }
            String key = name.toLowerCase(Locale.ROOT);
            String value = rawHeaders.value(i);
            StringBuilder builder = merged.get(key);
            if (builder == null) {
                builder = new StringBuilder();
                merged.put(key, builder);
                headers.put(key, "");
            }
            if (builder.length() > 0) {
                builder.append(", ");
            }
            builder.append(value == null ? "" : value);
        }
        for (Map.Entry<String, StringBuilder> entry : merged.entrySet()) {
            headers.put(entry.getKey(), entry.getValue().toString());
        }
        InputStream raw;
        ResponseBody responseBody = response.body();
        if (responseBody == null) {
            raw = new ByteArrayInputStream(new byte[0]);
        } else {
            raw = responseBody.byteStream();
        }
        return new OkHttpResponse(response.code(), headers, new TimeoutInputStream(raw), response);
    }

    private static boolean isRedirect(int status) {
        return status == 301 || status == 302 || status == 303 || status == 307 || status == 308;
    }

    private static void checkInterrupted() throws InterruptedException {
        if (Thread.currentThread().isInterrupted()) {
            throw new InterruptedException("请求已取消");
        }
    }

    private static SSLHandshakeException findHandshake(Throwable error) {
        Throwable current = error;
        int depth = 0;
        while (current != null && depth++ < 8) {
            if (current instanceof SSLHandshakeException) {
                return (SSLHandshakeException) current;
            }
            if (!(current instanceof SSLException) && current.getCause() == null) {
                break;
            }
            current = current.getCause();
        }
        return null;
    }

    private static final class OkHttpResponse implements Response {
        private final int statusCode;
        private final Map<String, String> headers;
        private final InputStream body;
        private final okhttp3.Response response;
        private boolean closed;

        private OkHttpResponse(int statusCode, Map<String, String> headers,
                               InputStream body, okhttp3.Response response) {
            this.statusCode = statusCode;
            this.headers = headers;
            this.body = body;
            this.response = response;
        }

        @Override
        public int statusCode() {
            return statusCode;
        }

        @Override
        public String header(String name) {
            if (name == null) {
                return null;
            }
            return headers.get(name.toLowerCase(Locale.ROOT));
        }

        @Override
        public InputStream body() {
            return body;
        }

        @Override
        public void close() {
            if (closed) {
                return;
            }
            closed = true;
            try {
                body.close();
            } catch (IOException ignored) {
            }
            try {
                response.close();
            } catch (RuntimeException ignored) {
            }
        }
    }

    /** 把读取响应体时的超时统一转换为 RequestTimeoutException。 */
    private static final class TimeoutInputStream extends FilterInputStream {
        private TimeoutInputStream(InputStream input) {
            super(input);
        }

        @Override
        public int read() throws IOException {
            try {
                return super.read();
            } catch (SocketTimeoutException error) {
                throw new RequestTimeoutException("读取响应超时", error);
            }
        }

        @Override
        public int read(byte[] buffer) throws IOException {
            try {
                return super.read(buffer);
            } catch (SocketTimeoutException error) {
                throw new RequestTimeoutException("读取响应超时", error);
            }
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            try {
                return super.read(buffer, offset, length);
            } catch (SocketTimeoutException error) {
                throw new RequestTimeoutException("读取响应超时", error);
            }
        }
    }
}
