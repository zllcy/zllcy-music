package com.zllcy.music.net;

import java.io.IOException;

/** 平台 HTTP 实现用该异常向核心层报告连接或请求超时，便于统一转换为中文提示。 */
public class RequestTimeoutException extends IOException {

    public RequestTimeoutException(String message, Throwable cause) {
        super(message, cause);
    }

    public RequestTimeoutException(String message) {
        super(message);
    }
}
