package com.elasticpanel.core;

/**
 * 数据源存储读写或加解密失败。
 */
public class StoreException extends RuntimeException {

    public StoreException(String message) {
        super(message);
    }

    public StoreException(String message, Throwable cause) {
        super(message, cause);
    }
}
