package com.elasticpanel.core.model;

import java.time.Instant;

/**
 * 一条查询执行历史。
 */
public record QueryHistoryEntry(long id, String dataSourceId, String index, QueryEndpoint endpoint,
                                String requestBody, int statusCode, long durationMs, Instant executedAt) {

    public QueryDraft toDraft() {
        return new QueryDraft(dataSourceId, index, endpoint, requestBody);
    }
}
