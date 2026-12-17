package com.zllcy.music.net;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.time.Duration;
import java.util.Map;

/**
 * 跨平台 HTTP 传输接口。核心层只声明自己需要的请求能力，
 * 桌面端由 JDK HttpClient 实现，Android 端可替换为 OkHttp 等平台实现。
 */
public interface HttpTransport {

    Response send(Request request) throws IOException, InterruptedException;

    /** 与具体 HTTP 客户端无关的请求描述；请求体与请求头在构造时做防御性复制。 */
    record Request(URI uri, String method, Map<String, String> headers, byte[] body, Duration timeout) {
        public Request {
            headers = headers == null ? Map.of() : Map.copyOf(headers);
            body = body == null ? new byte[0] : body.clone();
        }
    }

    /** 流式响应；调用方必须关闭响应以释放底层连接。 */
    interface Response extends AutoCloseable {
        int statusCode();

        /** 不区分大小写地读取响应头，不存在时返回 null。 */
        String header(String name);

        InputStream body();

        @Override
        void close();
    }
}
