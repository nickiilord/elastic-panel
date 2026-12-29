package com.elasticpanel.core.model;

/**
 * 索引概览信息，来自 {@code _cat/indices} 接口。
 *
 * @param name      索引名称
 * @param health    健康状态，如 green、yellow、red；未知时为空字符串
 * @param status    打开状态，如 open、close；未知时为空字符串
 * @param docsCount 文档数量，缺失时为 0
 * @param storeSize 主存储大小，已格式化为可读文本，如 "1.2 MB"
 */
public record IndexInfo(String name, String health, String status, long docsCount, String storeSize) {
}
