package com.elasticpanel.core.model;

/**
 * 一次查询接口调用的原始响应。
 *
 * @param statusCode    HTTP 状态码
 * @param body          响应体文本
 * @param durationMs    耗时（毫秒）
 * @param requestUrl    实际请求的 URL
 * @param method        实际使用的 HTTP 方法
 * @param responseBytes 响应体 UTF-8 字节数
 */
public record QueryResponse(int statusCode, String body, long durationMs, String requestUrl, String method,
                            long responseBytes) {
}
