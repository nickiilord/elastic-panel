package com.elasticpanel.core.model;

import java.time.Instant;

/**
 * 用户命名收藏的常用查询。
 */
public record SavedQuery(long id, String name, String dataSourceId, String index, QueryEndpoint endpoint,
                         String requestBody, Instant createdAt) {

    public QueryDraft toDraft() {
        return new QueryDraft(dataSourceId, index, endpoint, requestBody);
    }
}
