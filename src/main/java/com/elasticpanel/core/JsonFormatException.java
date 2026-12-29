package com.elasticpanel.core;

/**
 * JSON 解析或格式校验失败。消息中包含失败原因，不包含原始敏感内容。
 */
public class JsonFormatException extends RuntimeException {

    public JsonFormatException(String message) {
        super(message);
    }

    public JsonFormatException(String message, Throwable cause) {
        super(message, cause);
    }
}
