package com.elasticpanel.core.query;

import com.elasticpanel.core.json.JsonUtil;
import com.elasticpanel.core.model.FilterOperator;
import com.elasticpanel.core.model.SearchFilter;
import com.elasticpanel.core.model.SearchRequest;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * 根据 {@link SearchRequest} 生成 Elasticsearch 搜索请求体。
 */
public final class SearchQueryBuilder {

    /** 只用于创建节点，不共享可变配置。 */
    private static final ObjectMapper MAPPER = JsonUtil.mapper();

    private SearchQueryBuilder() {
    }

    /**
     * 生成紧凑单行 JSON 请求体，中文不转义。
     */
    public static String buildJson(SearchRequest request) {
        return JsonUtil.compact(buildQuery(request));
    }

    /**
     * 生成完整的请求体节点，包含 from、size、track_total_hits、可选 sort 和 query。
     *
     * <ul>
     *   <li>from = page * pageSize，size = pageSize，track_total_hits = true；</li>
     *   <li>关键词非空白时，bool.must 中加入 simple_query_string，搜索所有字段（fields 为 ["*"]）；</li>
     *   <li>每个过滤条件写入 bool.filter，字段名作为 JSON 键原样使用；</li>
     *   <li>时间范围启用时，在 bool.filter 末尾追加 range 条件；</li>
     *   <li>排序字段非空时，在根节点写入 sort 数组；</li>
     *   <li>没有关键词和过滤条件时使用 match_all。</li>
     * </ul>
     */
    public static ObjectNode buildQuery(SearchRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("搜索请求不能为空");
        }
        ObjectNode root = MAPPER.createObjectNode();
        root.put("from", (long) request.page() * request.pageSize());
        root.put("size", request.pageSize());
        root.put("track_total_hits", true);
        if (request.sortField() != null) {
            root.putArray("sort").addObject()
                    .putObject(request.sortField())
                    .put("order", request.sortDesc() ? "desc" : "asc");
        }

        String keyword = request.keyword();
        boolean hasKeyword = keyword != null && !keyword.isBlank();
        boolean hasTimeRange = request.timeRange() != null && request.timeRange().isActive();

        if (!hasKeyword && request.filters().isEmpty() && !hasTimeRange) {
            root.putObject("query").putObject("match_all");
            return root;
        }

        ObjectNode bool = root.putObject("query").putObject("bool");
        if (hasKeyword) {
            ObjectNode mustItem = bool.putArray("must").addObject();
            ObjectNode simpleQueryString = mustItem.putObject("simple_query_string");
            simpleQueryString.put("query", keyword);
            simpleQueryString.putArray("fields").add("*");
            simpleQueryString.put("default_operator", "and");
            simpleQueryString.put("lenient", true);
        }
        if (!request.filters().isEmpty() || hasTimeRange) {
            ArrayNode filterArray = bool.putArray("filter");
            for (SearchFilter filter : request.filters()) {
                addFilter(filterArray, filter);
            }
            if (hasTimeRange) {
                ObjectNode range = filterArray.addObject().putObject("range").putObject(request.timeField());
                range.put("gte", request.timeRange().getGte());
                range.put("lte", "now");
            }
        }
        return root;
    }

    private static void addFilter(ArrayNode filterArray, SearchFilter filter) {
        if (filter == null) {
            throw new IllegalArgumentException("过滤条件不能为空");
        }
        String field = filter.field();
        String value = filter.value();
        FilterOperator operator = filter.operator();
        switch (operator) {
            case TERM -> {
                ObjectNode term = filterArray.addObject().putObject("term");
                term.putObject(field).put("value", value);
            }
            case MATCH -> {
                ObjectNode match = filterArray.addObject().putObject("match");
                match.putObject(field).put("query", value);
            }
            case PREFIX -> {
                ObjectNode prefix = filterArray.addObject().putObject("prefix");
                prefix.putObject(field).put("value", value);
            }
            case WILDCARD -> {
                ObjectNode wildcard = filterArray.addObject().putObject("wildcard");
                wildcard.putObject(field).put("value", value);
            }
            case EXISTS -> filterArray.addObject().putObject("exists").put("field", field);
        }
    }
}
