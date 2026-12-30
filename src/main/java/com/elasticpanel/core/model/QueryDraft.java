package com.elasticpanel.core.model;

/**
 * 可回填到查询控制台的一次查询草稿。
 */
public record QueryDraft(String dataSourceId, String index, QueryEndpoint endpoint, String requestBody) {
}
