package com.elasticpanel.core;

/**
 * Elasticsearch 客户端调用异常。
 *
 * <p>statusCode 为 HTTP 状态码；网络错误或本地校验失败时为 0。</p>
 */
public class EsClientException extends RuntimeException {

    private final int statusCode;

    public EsClientException(String message) {
        this(message, 0);
    }

    public EsClientException(String message, int statusCode) {
        super(message);
        this.statusCode = statusCode;
    }

    public EsClientException(String message, Throwable cause) {
        super(message, cause);
        this.statusCode = 0;
    }

    /** 返回 HTTP 状态码；0 表示网络或非 HTTP 错误。 */
    public int getStatusCode() {
        return statusCode;
    }
}
