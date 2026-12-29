package com.elasticpanel.core;

import com.elasticpanel.core.model.SearchFilter;
import com.elasticpanel.core.model.SearchRequest;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 模型记录与枚举的校验、防御拷贝和标签测试。
 */
class ModelTest {

    @Test
    void filterOperatorLabels() {
        assertEquals("等于", com.elasticpanel.core.model.FilterOperator.TERM.getLabel());
        assertEquals("包含", com.elasticpanel.core.model.FilterOperator.MATCH.getLabel());
        assertEquals("前缀", com.elasticpanel.core.model.FilterOperator.PREFIX.getLabel());
        assertEquals("通配符", com.elasticpanel.core.model.FilterOperator.WILDCARD.getLabel());
        assertEquals("存在", com.elasticpanel.core.model.FilterOperator.EXISTS.getLabel());
        assertEquals(5, com.elasticpanel.core.model.FilterOperator.values().length);
    }

    @Test
    void authTypeHasFourValues() {
        assertEquals(List.of("NONE", "BASIC", "BEARER", "API_KEY"),
                java.util.Arrays.stream(com.elasticpanel.core.model.AuthType.values()).map(Enum::name).toList());
        assertTrue(com.elasticpanel.core.model.AuthType.NONE.getLabel().length() > 0);
    }

    @Test
    void queryEndpointPathsAndMethods() {
        var endpoints = com.elasticpanel.core.model.QueryEndpoint.values();
        assertEquals(8, endpoints.length);
        assertEquals("_search", com.elasticpanel.core.model.QueryEndpoint.SEARCH.getPath());
        assertEquals("POST", com.elasticpanel.core.model.QueryEndpoint.SEARCH.getDefaultMethod());
        assertEquals("_count", com.elasticpanel.core.model.QueryEndpoint.COUNT.getPath());
        assertEquals("POST", com.elasticpanel.core.model.QueryEndpoint.COUNT.getDefaultMethod());
        assertEquals("_mapping", com.elasticpanel.core.model.QueryEndpoint.MAPPING.getPath());
        assertEquals("GET", com.elasticpanel.core.model.QueryEndpoint.MAPPING.getDefaultMethod());
        assertEquals("_settings", com.elasticpanel.core.model.QueryEndpoint.SETTINGS.getPath());
        assertEquals("GET", com.elasticpanel.core.model.QueryEndpoint.SETTINGS.getDefaultMethod());
        assertEquals("_stats", com.elasticpanel.core.model.QueryEndpoint.STATS.getPath());
        assertEquals("GET", com.elasticpanel.core.model.QueryEndpoint.STATS.getDefaultMethod());
        assertEquals("_validate/query", com.elasticpanel.core.model.QueryEndpoint.VALIDATE_QUERY.getPath());
        assertEquals("POST", com.elasticpanel.core.model.QueryEndpoint.VALIDATE_QUERY.getDefaultMethod());
        assertEquals("_analyze", com.elasticpanel.core.model.QueryEndpoint.ANALYZE.getPath());
        assertEquals("POST", com.elasticpanel.core.model.QueryEndpoint.ANALYZE.getDefaultMethod());
        assertEquals("_field_caps", com.elasticpanel.core.model.QueryEndpoint.FIELD_CAPS.getPath());
        assertEquals("GET", com.elasticpanel.core.model.QueryEndpoint.FIELD_CAPS.getDefaultMethod());
        for (var endpoint : endpoints) {
            assertTrue(endpoint.getLabel() != null && !endpoint.getLabel().isBlank(), endpoint.getLabel());
            assertEquals(endpoint.getLabel(), endpoint.toString());
        }
        assertEquals("搜索 _search", com.elasticpanel.core.model.QueryEndpoint.SEARCH.getLabel());
        assertEquals("计数 _count", com.elasticpanel.core.model.QueryEndpoint.COUNT.getLabel());
        assertEquals("映射 _mapping", com.elasticpanel.core.model.QueryEndpoint.MAPPING.getLabel());
    }

    @Test
    void searchFilter_validatesFieldAndOperator() {
        assertThrows(IllegalArgumentException.class, () -> new SearchFilter(null, com.elasticpanel.core.model.FilterOperator.TERM, "x"));
        assertThrows(IllegalArgumentException.class, () -> new SearchFilter("", com.elasticpanel.core.model.FilterOperator.TERM, "x"));
        assertThrows(IllegalArgumentException.class, () -> new SearchFilter("   ", com.elasticpanel.core.model.FilterOperator.TERM, "x"));
        assertThrows(IllegalArgumentException.class, () -> new SearchFilter("f", null, "x"));
    }

    @Test
    void searchFilter_requiresValueForNonExistsOperators() {
        for (var op : List.of(com.elasticpanel.core.model.FilterOperator.TERM, com.elasticpanel.core.model.FilterOperator.MATCH,
                com.elasticpanel.core.model.FilterOperator.PREFIX, com.elasticpanel.core.model.FilterOperator.WILDCARD)) {
            assertThrows(IllegalArgumentException.class, () -> new SearchFilter("f", op, null), op.name());
            assertThrows(IllegalArgumentException.class, () -> new SearchFilter("f", op, ""), op.name());
            assertEquals("v", new SearchFilter("f", op, "v").value());
        }
    }

    @Test
    void searchFilter_existsAllowsNullOrEmptyValue() {
        new SearchFilter("f", com.elasticpanel.core.model.FilterOperator.EXISTS, null);
        new SearchFilter("f", com.elasticpanel.core.model.FilterOperator.EXISTS, "");
        new SearchFilter("f");
    }

    @Test
    void searchRequest_normalizesNullFiltersToEmptyList() {
        SearchRequest req = new SearchRequest("logs", null, null, 0, 10);
        assertTrue(req.filters().isEmpty());
        assertEquals("logs", req.index());
        assertEquals(10, req.pageSize());
    }

    @Test
    void searchRequest_defensivelyCopiesFilters() {
        List<SearchFilter> filters = new ArrayList<>();
        filters.add(new com.elasticpanel.core.model.SearchFilter("a", com.elasticpanel.core.model.FilterOperator.TERM, "1"));
        SearchRequest req = new SearchRequest("logs", null, filters, 0, 10);
        SearchFilter originalFirst = filters.get(0);
        filters.add(new com.elasticpanel.core.model.SearchFilter("b", com.elasticpanel.core.model.FilterOperator.TERM, "2"));
        assertEquals(1, req.filters().size());
        assertThrows(UnsupportedOperationException.class, () -> req.filters().add(originalFirst));
    }

    @Test
    void searchRequest_rejectsNullFilterElement() {
        List<SearchFilter> filters = new ArrayList<>();
        filters.add(null);
        assertThrows(IllegalArgumentException.class, () -> new SearchRequest("logs", null, filters, 0, 10));
    }

    @Test
    void searchRequest_validatesIndexPageAndPageSize() {
        assertThrows(IllegalArgumentException.class, () -> new SearchRequest(null, null, null, 0, 10));
        assertThrows(IllegalArgumentException.class, () -> new SearchRequest("", null, null, 0, 10));
        assertThrows(IllegalArgumentException.class, () -> new SearchRequest("  ", null, null, 0, 10));
        assertThrows(IllegalArgumentException.class, () -> new SearchRequest("logs", null, null, -1, 10));
        assertThrows(IllegalArgumentException.class, () -> new SearchRequest("logs", null, null, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> new SearchRequest("logs", null, null, 0, 201));
        assertThrows(IllegalArgumentException.class, () -> new SearchRequest("logs", null, null, 0, -5));
    }

    @Test
    void searchRequest_acceptsBoundaryPageSizes() {
        assertEquals(1, new SearchRequest("logs", null, null, 0, 1).pageSize());
        assertEquals(200, new SearchRequest("logs", null, null, 0, 200).pageSize());
        assertEquals(0, new SearchRequest("logs", null, null, 0, 1).page());
    }

    @Test
    void searchRequest_convenienceConstructors() {
        SearchRequest withoutFilters = new SearchRequest("logs", "kw", 2, 25);
        assertTrue(withoutFilters.filters().isEmpty());
        assertEquals(2, withoutFilters.page());
        assertEquals(25, withoutFilters.pageSize());
        SearchRequest firstPage = new SearchRequest("logs", "kw",
                List.of(new SearchFilter("a", com.elasticpanel.core.model.FilterOperator.EXISTS, null)), 50);
        assertEquals(0, firstPage.page());
        assertEquals(50, firstPage.pageSize());
        assertEquals(1, firstPage.filters().size());
    }

    @Test
    void searchResult_defensivelyCopiesHits() {
        List<com.elasticpanel.core.model.SearchHit> hits = new ArrayList<>();
        hits.add(new com.elasticpanel.core.model.SearchHit("1", "logs", null, "{}"));
        com.elasticpanel.core.model.SearchResult result = new com.elasticpanel.core.model.SearchResult(1, hits, 5, false);
        hits.clear();
        assertEquals(1, result.hits().size());
        assertThrows(UnsupportedOperationException.class, result.hits()::clear);
        assertEquals(1, result.total());
        assertEquals(5, result.tookMs());
        assertEquals(false, result.timedOut());
        assertTrue(new com.elasticpanel.core.model.SearchResult(0, null, 0, false).hits().isEmpty());
    }

    @Test
    void dataSourceConfig_defaultsAndCopyAreIndependent() {
        com.elasticpanel.core.model.DataSourceConfig config = new com.elasticpanel.core.model.DataSourceConfig();
        assertEquals(com.elasticpanel.core.model.AuthType.NONE, config.getAuthType());
        assertEquals(15, config.getTimeoutSeconds());
        assertEquals(false, config.isIgnoreTls());
        assertTrue(config.getHeaders().isEmpty());

        config.setId("id-1");
        config.setName("名称");
        config.setUrl("http://host:9200");
        config.setAuthType(com.elasticpanel.core.model.AuthType.BASIC);
        config.setUsername("elastic");
        config.setPassword("p@ss");
        config.setToken("tok");
        config.setApiKey("key");
        config.setIgnoreTls(true);
        config.setTimeoutSeconds(30);
        config.getHeaders().put("X-Trace", "abc");

        com.elasticpanel.core.model.DataSourceConfig copy = config.copy();
        assertNotSame(config, copy);
        assertNotSame(config.getHeaders(), copy.getHeaders());
        assertEquals("id-1", copy.getId());
        assertEquals("名称", copy.getName());
        assertEquals("http://host:9200", copy.getUrl());
        assertEquals(com.elasticpanel.core.model.AuthType.BASIC, copy.getAuthType());
        assertEquals("elastic", copy.getUsername());
        assertEquals("p@ss", copy.getPassword());
        assertEquals("tok", copy.getToken());
        assertEquals("key", copy.getApiKey());
        assertEquals(true, copy.isIgnoreTls());
        assertEquals(30, copy.getTimeoutSeconds());
        assertEquals(java.util.Map.of("X-Trace", "abc"), copy.getHeaders());

        copy.getHeaders().put("X-Other", "1");
        assertEquals(java.util.Map.of("X-Trace", "abc"), config.getHeaders());
    }

    @Test
    void dataSourceConfig_settersRejectOrNormalizeNulls() {
        com.elasticpanel.core.model.DataSourceConfig config = new com.elasticpanel.core.model.DataSourceConfig();
        config.setHeaders(java.util.Map.of("A", "1"));
        config.setHeaders(null);
        assertTrue(config.getHeaders().isEmpty());
        config.setAuthType(null);
        assertEquals(com.elasticpanel.core.model.AuthType.NONE, config.getAuthType());

        java.util.Map<String, String> external = new java.util.LinkedHashMap<>();
        external.put("A", "1");
        config.setHeaders(external);
        external.put("B", "2");
        assertEquals(java.util.Map.of("A", "1"), config.getHeaders());
    }

    @Test
    void dataSourceConfig_isJacksonSerializableAndIgnoresUnknownProperties() {
        com.elasticpanel.core.model.DataSourceConfig config = new com.elasticpanel.core.model.DataSourceConfig();
        config.setId("ds-1");
        config.setName("序列化测试");
        config.setUrl("http://localhost:9200");
        config.setAuthType(com.elasticpanel.core.model.AuthType.BEARER);
        config.setToken("tok-123");
        config.setUsername("elastic");
        config.setPassword("p@ss");
        config.setApiKey("id:key");
        config.setIgnoreTls(true);
        config.setTimeoutSeconds(42);
        config.getHeaders().put("X-Trace", "中文值");

        tools.jackson.databind.ObjectMapper mapper = com.elasticpanel.core.json.JsonUtil.mapper();
        String json = mapper.writeValueAsString(config);
        assertTrue(json.contains("\"authType\":\"BEARER\""), json);
        assertTrue(json.contains("\"timeoutSeconds\":42"), json);
        assertTrue(json.contains("\"ignoreTls\":true"), json);
        assertTrue(json.contains("\"X-Trace\":\"中文值\""), json);

        com.elasticpanel.core.model.DataSourceConfig roundTrip =
                mapper.readValue(json, com.elasticpanel.core.model.DataSourceConfig.class);
        assertEquals(config.getId(), roundTrip.getId());
        assertEquals(config.getName(), roundTrip.getName());
        assertEquals(config.getUrl(), roundTrip.getUrl());
        assertEquals(config.getAuthType(), roundTrip.getAuthType());
        assertEquals(config.getUsername(), roundTrip.getUsername());
        assertEquals(config.getPassword(), roundTrip.getPassword());
        assertEquals(config.getToken(), roundTrip.getToken());
        assertEquals(config.getApiKey(), roundTrip.getApiKey());
        assertEquals(config.getHeaders(), roundTrip.getHeaders());
        assertEquals(config.isIgnoreTls(), roundTrip.isIgnoreTls());
        assertEquals(config.getTimeoutSeconds(), roundTrip.getTimeoutSeconds());

        // 忽略未知属性，缺少的属性使用类中的默认值。
        com.elasticpanel.core.model.DataSourceConfig withUnknown =
                mapper.readValue("{\"id\":\"x\",\"futureField\":123,\"nested\":{\"a\":1}}",
                        com.elasticpanel.core.model.DataSourceConfig.class);
        assertEquals("x", withUnknown.getId());
        assertEquals(com.elasticpanel.core.model.AuthType.NONE, withUnknown.getAuthType());
        assertEquals(15, withUnknown.getTimeoutSeconds());
        assertTrue(withUnknown.getHeaders().isEmpty());
    }
}
