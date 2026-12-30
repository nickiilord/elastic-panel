package com.elasticpanel.core;

import com.elasticpanel.core.json.JsonUtil;
import com.elasticpanel.core.model.FilterOperator;
import com.elasticpanel.core.model.SearchFilter;
import com.elasticpanel.core.model.SearchRequest;
import com.elasticpanel.core.model.TimeRange;
import com.elasticpanel.core.query.SearchQueryBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * SearchQueryBuilder 与搜索请求模型的单元测试。
 */
class SearchQueryBuilderTest {

    private static SearchRequest request(String keyword, List<SearchFilter> filters, int page, int pageSize) {
        return new SearchRequest("logs", keyword, filters, page, pageSize);
    }

    // ------------------------------------------------------------------
    // 查询体生成
    // ------------------------------------------------------------------

    @Test
    void buildQuery_withoutKeywordOrFiltersUsesMatchAll() {
        ObjectNode root = SearchQueryBuilder.buildQuery(request(null, null, 0, 10));
        assertEquals(0, root.get("from").asInt());
        assertEquals(10, root.get("size").asInt());
        assertTrue(root.get("track_total_hits").asBoolean());
        assertEquals("{\"match_all\":{}}", JsonUtil.compact(root.get("query")));
    }

    @Test
    void buildQuery_blankKeywordIsTreatedAsNoKeyword() {
        for (String blank : new String[]{null, "", "   ", "\t\n"}) {
            JsonNode query = SearchQueryBuilder.buildQuery(request(blank, List.of(), 0, 10)).get("query");
            assertTrue(query.has("match_all"), "空白关键词应使用 match_all: " + blank);
            assertFalse(query.has("bool"));
        }
    }

    @Test
    void buildQuery_keywordAddsSimpleQueryStringInBoolMust() {
        ObjectNode root = SearchQueryBuilder.buildQuery(request("connection refused", null, 0, 20));
        JsonNode bool = root.get("query").get("bool");
        JsonNode must = bool.get("must").get(0).get("simple_query_string");
        assertEquals("connection refused", must.get("query").asString());
        assertEquals("[\"*\"]", JsonUtil.compact(must.get("fields")));
        assertEquals("and", must.get("default_operator").asString());
        assertTrue(must.get("lenient").asBoolean());
        assertFalse(bool.has("filter"));
    }

    @Test
    void buildJson_matchesExpectedCompactBodyForKeyword() {
        String json = SearchQueryBuilder.buildJson(request("error", null, 1, 20));
        assertEquals("{\"from\":20,\"size\":20,\"track_total_hits\":true,\"query\":{\"bool\":{\"must\":[{"
                + "\"simple_query_string\":{\"query\":\"error\",\"fields\":[\"*\"],\"default_operator\":\"and\",\"lenient\":true}}]}}}", json);
    }

    @Test
    void buildQuery_termFilter() {
        JsonNode filter = singleFilter(new SearchFilter("status", FilterOperator.TERM, "500"));
        assertEquals("{\"term\":{\"status\":{\"value\":\"500\"}}}", JsonUtil.compact(filter));
    }

    @Test
    void buildQuery_matchFilter() {
        JsonNode filter = singleFilter(new SearchFilter("message", FilterOperator.MATCH, "timeout"));
        assertEquals("{\"match\":{\"message\":{\"query\":\"timeout\"}}}", JsonUtil.compact(filter));
    }

    @Test
    void buildQuery_prefixFilter() {
        JsonNode filter = singleFilter(new SearchFilter("path", FilterOperator.PREFIX, "/api/v1/"));
        assertEquals("{\"prefix\":{\"path\":{\"value\":\"/api/v1/\"}}}", JsonUtil.compact(filter));
    }

    @Test
    void buildQuery_wildcardFilter() {
        JsonNode filter = singleFilter(new SearchFilter("host", FilterOperator.WILDCARD, "web-*"));
        assertEquals("{\"wildcard\":{\"host\":{\"value\":\"web-*\"}}}", JsonUtil.compact(filter));
    }

    @Test
    void buildQuery_existsFilterWithNullOrEmptyValue() {
        assertEquals("{\"exists\":{\"field\":\"trace.id\"}}",
                JsonUtil.compact(singleFilter(new SearchFilter("trace.id", FilterOperator.EXISTS, null))));
        assertEquals("{\"exists\":{\"field\":\"trace.id\"}}",
                JsonUtil.compact(singleFilter(new SearchFilter("trace.id", FilterOperator.EXISTS, ""))));
        assertEquals("{\"exists\":{\"field\":\"trace.id\"}}",
                JsonUtil.compact(singleFilter(new SearchFilter("trace.id"))));
    }

    @Test
    void buildQuery_combinesKeywordAndFiltersInOrder() {
        List<SearchFilter> filters = List.of(
                new SearchFilter("level", FilterOperator.TERM, "ERROR"),
                new SearchFilter("message", FilterOperator.MATCH, "数据库"),
                new SearchFilter("trace.id", FilterOperator.EXISTS, null));
        ObjectNode root = SearchQueryBuilder.buildQuery(request("超时", filters, 2, 50));
        assertEquals(100, root.get("from").asInt());
        assertEquals(50, root.get("size").asInt());
        assertTrue(root.get("track_total_hits").asBoolean());
        JsonNode bool = root.get("query").get("bool");
        assertEquals(1, bool.get("must").size());
        JsonNode filterArray = bool.get("filter");
        assertEquals(3, filterArray.size());
        assertEquals("{\"term\":{\"level\":{\"value\":\"ERROR\"}}}", JsonUtil.compact(filterArray.get(0)));
        assertEquals("{\"match\":{\"message\":{\"query\":\"数据库\"}}}", JsonUtil.compact(filterArray.get(1)));
        assertEquals("{\"exists\":{\"field\":\"trace.id\"}}", JsonUtil.compact(filterArray.get(2)));
    }

    @Test
    void buildQuery_filtersWithoutKeywordOnlyHaveFilterArray() {
        ObjectNode root = SearchQueryBuilder.buildQuery(
                request(null, List.of(new SearchFilter("level", FilterOperator.TERM, "INFO")), 0, 10));
        JsonNode bool = root.get("query").get("bool");
        assertFalse(bool.has("must"));
        assertTrue(bool.has("filter"));
        assertEquals(1, bool.get("filter").size());
    }

    @Test
    void buildQuery_fieldNamesWithDotsAndSpecialCharactersAreLiteralKeys() {
        ObjectNode root = SearchQueryBuilder.buildQuery(request(null, List.of(
                new SearchFilter("kubernetes.labels.app.kubernetes.io/name", FilterOperator.TERM, "api"),
                new SearchFilter("user.name", FilterOperator.EXISTS, null),
                new SearchFilter("http.response.status_code", FilterOperator.PREFIX, "5")), 0, 10));
        JsonNode filterArray = root.get("query").get("bool").get("filter");
        JsonNode term = filterArray.get(0).get("term");
        assertEquals(1, term.size());
        assertTrue(term.has("kubernetes.labels.app.kubernetes.io/name"));
        assertFalse(term.has("kubernetes"));
        assertEquals("api", term.get("kubernetes.labels.app.kubernetes.io/name").get("value").asString());
        JsonNode exists = filterArray.get(1).get("exists");
        assertEquals("user.name", exists.get("field").asString());
        assertTrue(filterArray.get(2).get("prefix").has("http.response.status_code"));
    }

    @Test
    void buildQuery_fieldNamesAreNotInterpretedAsJacksonPaths() {
        String json = SearchQueryBuilder.buildJson(request(null, List.of(
                new SearchFilter("a.b.c", FilterOperator.MATCH, "x")), 0, 10));
        assertTrue(json.contains("{\"match\":{\"a.b.c\":{\"query\":\"x\"}}}"), json);
        assertFalse(json.contains("\"a\":{\"b\""), json);
    }

    @Test
    void buildJson_keepsChineseUnescapedAndIsSingleLine() {
        String json = SearchQueryBuilder.buildJson(request("订单 超时", List.of(
                new SearchFilter("订单.状态", FilterOperator.TERM, "待处理")), 0, 10));
        assertTrue(json.contains("\"query\":\"订单 超时\""), json);
        assertTrue(json.contains("\"value\":\"待处理\""), json);
        assertTrue(json.contains("\"订单.状态\""), json);
        assertFalse(json.contains("\\u"), json);
        assertFalse(json.contains("\n"), json);
        assertEquals(json, json.trim());
    }

    @Test
    void buildQuery_paginationUsesPageTimesPageSize() {
        assertEquals(0, SearchQueryBuilder.buildQuery(request(null, null, 0, 1)).get("from").asInt());
        assertEquals(200, SearchQueryBuilder.buildQuery(request(null, null, 1, 200)).get("from").asInt());
        assertEquals(90, SearchQueryBuilder.buildQuery(request(null, null, 3, 30)).get("from").asInt());
        assertEquals(30, SearchQueryBuilder.buildQuery(request(null, null, 3, 30)).get("size").asInt());
    }

    @Test
    void buildQuery_handlesLargePageNumbersWithoutOverflow() {
        SearchRequest big = request(null, null, Integer.MAX_VALUE, 200);
        long expectedFrom = (long) Integer.MAX_VALUE * 200;
        assertEquals(expectedFrom, SearchQueryBuilder.buildQuery(big).get("from").asLong());
    }

    @Test
    void buildQuery_doesNotDependOnFilterListTypeOrMutateRequest() {
        List<SearchFilter> filters = new ArrayList<>();
        filters.add(new SearchFilter("a", FilterOperator.TERM, "1"));
        SearchRequest req = request(null, filters, 0, 10);
        filters.add(new SearchFilter("b", FilterOperator.TERM, "2"));
        ObjectNode root = SearchQueryBuilder.buildQuery(req);
        assertEquals(1, root.get("query").get("bool").get("filter").size());
        assertEquals(1, req.filters().size());
    }

    @Test
    void buildQuery_rejectsNullRequest() {
        assertThrows(IllegalArgumentException.class, () -> SearchQueryBuilder.buildQuery(null));
        assertThrows(IllegalArgumentException.class, () -> SearchQueryBuilder.buildJson(null));
    }

    @Test
    void buildJson_outputIsValidJson() {
        String json = SearchQueryBuilder.buildJson(request("关键词 \"引号\" \\ 斜杠", null, 0, 10));
        assertTrue(JsonUtil.isValidJson(json));
        assertEquals("关键词 \"引号\" \\ 斜杠",
                JsonUtil.parse(json).get("query").get("bool").get("must").get(0)
                        .get("simple_query_string").get("query").asString());
    }

    @Test
    void buildQuery_sortAscendingAndDescending() {
        SearchRequest asc = new SearchRequest("logs", null, List.of(), 0, 10,
                "@timestamp", false, null, TimeRange.ALL);
        assertEquals("[{\"@timestamp\":{\"order\":\"asc\"}}]",
                JsonUtil.compact(SearchQueryBuilder.buildQuery(asc).get("sort")));

        SearchRequest desc = new SearchRequest("logs", null, List.of(), 0, 10,
                "startTime", true, null, TimeRange.ALL);
        assertEquals("[{\"startTime\":{\"order\":\"desc\"}}]",
                JsonUtil.compact(SearchQueryBuilder.buildQuery(desc).get("sort")));
    }

    @Test
    void buildQuery_blankSortFieldDoesNotAddSort() {
        SearchRequest request = new SearchRequest("logs", null, List.of(), 0, 10,
                "   ", true, null, TimeRange.ALL);
        assertFalse(SearchQueryBuilder.buildQuery(request).has("sort"));
    }

    @Test
    void buildQuery_timeRangeOnlyUsesBoolRangeFilter() {
        SearchRequest request = new SearchRequest("logs", null, List.of(), 0, 10,
                null, false, "@timestamp", TimeRange.LAST_24_HOURS);
        ObjectNode root = SearchQueryBuilder.buildQuery(request);
        JsonNode bool = root.get("query").get("bool");
        assertFalse(bool.has("must"));
        assertEquals("[{\"range\":{\"@timestamp\":{\"gte\":\"now-24h\",\"lte\":\"now\"}}}]",
                JsonUtil.compact(bool.get("filter")));
    }

    @Test
    void buildQuery_timeRangeCombinesWithKeywordAndFilters() {
        SearchRequest request = new SearchRequest("logs", "error", List.of(
                new SearchFilter("level", FilterOperator.TERM, "ERROR")), 0, 10,
                "@timestamp", true, "@timestamp", TimeRange.LAST_15_MINUTES);
        ObjectNode root = SearchQueryBuilder.buildQuery(request);
        JsonNode bool = root.get("query").get("bool");
        assertEquals(1, bool.get("must").size());
        assertEquals(2, bool.get("filter").size());
        assertEquals("{\"term\":{\"level\":{\"value\":\"ERROR\"}}}", JsonUtil.compact(bool.get("filter").get(0)));
        assertEquals("{\"range\":{\"@timestamp\":{\"gte\":\"now-15m\",\"lte\":\"now\"}}}",
                JsonUtil.compact(bool.get("filter").get(1)));
        assertEquals("[{\"@timestamp\":{\"order\":\"desc\"}}]", JsonUtil.compact(root.get("sort")));
    }

    @Test
    void buildQuery_allTimeRangeDoesNotAddRangeFilter() {
        SearchRequest request = new SearchRequest("logs", null, List.of(), 0, 10,
                null, false, "@timestamp", TimeRange.ALL);
        assertEquals("{\"match_all\":{}}", JsonUtil.compact(SearchQueryBuilder.buildQuery(request).get("query")));
    }

    @Test
    void searchRequest_rejectsActiveTimeRangeWithoutTimeField() {
        assertThrows(IllegalArgumentException.class, () -> new SearchRequest("logs", null, List.of(), 0, 10,
                null, false, "  ", TimeRange.LAST_HOUR));
    }

    private static JsonNode singleFilter(SearchFilter filter) {
        ObjectNode root = SearchQueryBuilder.buildQuery(request(null, List.of(filter), 0, 10));
        JsonNode bool = root.get("query").get("bool");
        assertFalse(bool.has("must"));
        assertEquals(1, bool.get("filter").size());
        return bool.get("filter").get(0);
    }
}
