package com.elasticpanel.core.model;

/**
 * 数据源连接测试结果。
 *
 * @param success     是否连接成功
 * @param message     结果说明
 * @param clusterName 集群名称，失败时可能为空字符串
 * @param version     Elasticsearch 版本，失败时可能为空字符串
 * @param clusterUuid 集群 UUID，失败时可能为空字符串
 * @param durationMs  耗时（毫秒）
 * @param statusCode  HTTP 状态码，网络错误时为 0
 */
public record ConnectionTestResult(boolean success, String message, String clusterName, String version,
                                   String clusterUuid, long durationMs, int statusCode) {
}
