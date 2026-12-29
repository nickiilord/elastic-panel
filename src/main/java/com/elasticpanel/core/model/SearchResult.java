package com.elasticpanel.core.model;

import java.util.List;

/**
 * 搜索结果。
 *
 * @param total    命中总数
 * @param hits     当前页的命中列表
 * @param tookMs   Elasticsearch 报告的耗时（毫秒）
 * @param timedOut 查询是否超时
 */
public record SearchResult(long total, List<SearchHit> hits, long tookMs, boolean timedOut) {

    public SearchResult {
        hits = hits == null ? List.of() : List.copyOf(hits);
    }
}
