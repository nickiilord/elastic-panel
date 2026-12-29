package com.elasticpanel.core;

import com.elasticpanel.core.http.EsClient;
import com.elasticpanel.core.model.AuthType;
import com.elasticpanel.core.model.ConnectionTestResult;
import com.elasticpanel.core.model.DataSourceConfig;
import com.elasticpanel.core.model.IndexInfo;
import com.elasticpanel.core.model.QueryEndpoint;
import com.elasticpanel.core.model.QueryResponse;
import com.elasticpanel.core.model.SearchFilter;
import com.elasticpanel.core.model.SearchHit;
import com.elasticpanel.core.model.SearchRequest;
import com.elasticpanel.core.model.SearchResult;
import com.elasticpanel.core.json.JsonUtil;
import tools.jackson.databind.JsonNode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * EsClient 的单元测试，使用本地 HttpServer 模拟 Elasticsearch。
 */
class EsClientTest {

    private StubEsServer server;
    private EsClient client;

    @BeforeEach
    void setUp() throws IOException {
        server = StubEsServer.start();
        client = new EsClient();
    }

    @AfterEach
    void tearDown() {
        server.close();
    }

    private DataSourceConfig dataSource() {
        DataSourceConfig config = new DataSourceConfig();
        config.setId("ds-1");
        config.setName("本地测试");
        config.setUrl(server.baseUrl());
        return config;
    }

    // ------------------------------------------------------------------
    // testConnection
    // ------------------------------------------------------------------

    @Test
    void testConnection_successParsesClusterInfo() {
        server.respondFixed(200, "{\"name\":\"node-1\",\"cluster_name\":\"测试集群\",\"cluster_uuid\":\"uuid-123\","
                + "\"version\":{\"number\":\"8.14.0\",\"build_flavor\":\"default\"},\"tagline\":\"You Know, for Search\"}");
        ConnectionTestResult result = client.testConnection(dataSource());
        assertTrue(result.success());
        assertEquals("连接成功", result.message());
        assertEquals("测试集群", result.clusterName());
        assertEquals("8.14.0", result.version());
        assertEquals("uuid-123", result.clusterUuid());
        assertEquals(200, result.statusCode());
        assertTrue(result.durationMs() >= 0);

        var requests = server.requests();
        assertEquals(1, requests.size());
        assertEquals("GET", requests.get(0).method());
        assertEquals("/", requests.get(0).uri());
        assertEquals("elastic-panel/0.1.0", requests.get(0).header("User-Agent"));
        assertEquals("application/json", requests.get(0).header("Accept"));
        assertEquals("", requests.get(0).body());
        assertNull(requests.get(0).header("Authorization"));
        assertNull(requests.get(0).header("Content-Type"));
    }

    @Test
    void testConnection_toleratesMissingAndNullFields() {
        server.respondFixed(200, "{\"cluster_name\":\"only-name\"}");
        ConnectionTestResult partial = client.testConnection(dataSource());
        assertTrue(partial.success());
        assertEquals("only-name", partial.clusterName());
        assertEquals("", partial.version());
        assertEquals("", partial.clusterUuid());

        server.respondFixed(200, "{\"cluster_name\":null,\"version\":null,\"cluster_uuid\":null}");
        ConnectionTestResult nulls = client.testConnection(dataSource());
        assertTrue(nulls.success());
        assertEquals("", nulls.clusterName());
        assertEquals("", nulls.version());
        assertEquals("", nulls.clusterUuid());

    }

    @Test
    void testConnection_2xxWithNonJsonBodyIsReportedAsFailure() {
        server.respondFixed(200, "<html>not json</html>");
        ConnectionTestResult html = client.testConnection(dataSource());
        assertFalse(html.success());
        assertEquals(200, html.statusCode());
        assertEquals("", html.clusterName());
        assertEquals("", html.version());
        assertEquals("", html.clusterUuid());
        assertTrue(html.message().contains("JSON"), html.message());

        server.respondFixed(200, "");
        ConnectionTestResult empty = client.testConnection(dataSource());
        assertFalse(empty.success());
        assertEquals(200, empty.statusCode());

        server.respondFixed(200, "[]");
        assertFalse(client.testConnection(dataSource()).success());
    }

    @Test
    void testConnection_httpErrorIncludesStatusAndReason() {
        server.respondFixed(401, "{\"error\":{\"root_cause\":[{\"type\":\"security_exception\",\"reason\":\"missing authentication credentials\"}],"
                + "\"type\":\"security_exception\",\"reason\":\"missing authentication credentials\"},\"status\":401}");
        ConnectionTestResult result = client.testConnection(dataSource());
        assertFalse(result.success());
        assertEquals(401, result.statusCode());
        assertTrue(result.message().contains("401"), result.message());
        assertTrue(result.message().contains("missing authentication credentials"), result.message());
        assertEquals("", result.clusterName());
        assertEquals("", result.version());
        assertEquals("", result.clusterUuid());
        assertTrue(result.durationMs() >= 0);
    }

    @Test
    void testConnection_httpErrorWithoutReasonFallsBackToTypeOrStatus() {
        server.respondFixed(503, "{\"error\":{\"type\":\"unavailable\"}}");
        ConnectionTestResult typeOnly = client.testConnection(dataSource());
        assertFalse(typeOnly.success());
        assertEquals(503, typeOnly.statusCode());
        assertTrue(typeOnly.message().contains("503"), typeOnly.message());
        assertTrue(typeOnly.message().contains("unavailable"), typeOnly.message());

        server.respondFixed(502, "<html>bad gateway</html>");
        ConnectionTestResult plain = client.testConnection(dataSource());
        assertFalse(plain.success());
        assertEquals(502, plain.statusCode());
        assertTrue(plain.message().contains("502"), plain.message());
    }

    @Test
    void testConnection_networkErrorReturnsFailureWithoutThrowing() throws IOException {
        int unusedPort;
        try (ServerSocket socket = new ServerSocket(0)) {
            unusedPort = socket.getLocalPort();
        }
        DataSourceConfig config = new DataSourceConfig();
        config.setUrl("http://127.0.0.1:" + unusedPort);
        config.setTimeoutSeconds(3);
        ConnectionTestResult result = client.testConnection(config);
        assertFalse(result.success());
        assertEquals(0, result.statusCode());
        assertEquals("", result.clusterName());
        assertEquals("", result.version());
        assertEquals("", result.clusterUuid());
        assertTrue(result.message().length() > 0);
        assertTrue(result.durationMs() >= 0);
    }

    @Test
    void testConnection_invalidConfigOrUrlReturnsFailure() {
        ConnectionTestResult nullConfig = client.testConnection(null);
        assertFalse(nullConfig.success());
        assertEquals(0, nullConfig.statusCode());

        DataSourceConfig badUrl = new DataSourceConfig();
        badUrl.setUrl("ftp://host:9200");
        assertFalse(client.testConnection(badUrl).success());

        DataSourceConfig missingUrl = new DataSourceConfig();
        assertFalse(client.testConnection(missingUrl).success());

        DataSourceConfig badHeader = dataSource();
        badHeader.getHeaders().put("Bad Header Name", "x");
        assertFalse(client.testConnection(badHeader).success());
        assertTrue(server.requests().isEmpty());
    }

    @Test
    void testConnection_usesPathPrefixAndConfiguredTimeout() {
        server.respondFixed(200, "{\"cluster_name\":\"c\",\"version\":{\"number\":\"7.17.0\"}}");
        DataSourceConfig config = dataSource();
        config.setUrl(server.baseUrl() + "/es/prefix/");
        ConnectionTestResult result = client.testConnection(config);
        assertTrue(result.success());
        assertEquals("/es/prefix/", server.requests().get(0).uri());
    }

    // ------------------------------------------------------------------
    // 认证与自定义请求头
    // ------------------------------------------------------------------

    @Test
    void auth_basicUsesUtf8Base64OfUsernameAndPassword() {
        server.respondFixed(200, "{}");
        DataSourceConfig config = dataSource();
        config.setAuthType(AuthType.BASIC);
        config.setUsername("elastic");
        config.setPassword("密码:with@chars");
        client.testConnection(config);
        String expected = "Basic " + Base64.getEncoder().encodeToString("elastic:密码:with@chars".getBytes(StandardCharsets.UTF_8));
        assertEquals(expected, server.requests().get(0).header("Authorization"));
    }

    @Test
    void auth_bearerSendsToken() {
        server.respondFixed(200, "{}");
        DataSourceConfig config = dataSource();
        config.setAuthType(AuthType.BEARER);
        config.setToken("token-abc");
        client.testConnection(config);
        assertEquals("Bearer token-abc", server.requests().get(0).header("Authorization"));
    }

    @Test
    void auth_apiKeyEncodesWhenItContainsColon() {
        server.respondFixed(200, "{}");
        DataSourceConfig config = dataSource();
        config.setAuthType(AuthType.API_KEY);
        config.setApiKey("id-1:secret-1");
        client.testConnection(config);
        String expected = "ApiKey " + Base64.getEncoder().encodeToString("id-1:secret-1".getBytes(StandardCharsets.UTF_8));
        assertEquals(expected, server.requests().get(0).header("Authorization"));
    }

    @Test
    void auth_apiKeyWithoutColonIsSentAsIs() {
        server.respondFixed(200, "{}");
        DataSourceConfig config = dataSource();
        config.setAuthType(AuthType.API_KEY);
        config.setApiKey("already-encoded-key==");
        client.testConnection(config);
        assertEquals("ApiKey already-encoded-key==", server.requests().get(0).header("Authorization"));
    }

    @Test
    void auth_noneSendsNoAuthorization() {
        server.respondFixed(200, "{}");
        DataSourceConfig config = dataSource();
        config.setAuthType(AuthType.NONE);
        config.setPassword("ignored");
        client.testConnection(config);
        assertNull(server.requests().get(0).header("Authorization"));
    }

    @Test
    void customHeaders_areAddedLastAndOverrideDefaults() {
        server.respondFixed(200, "{}");
        DataSourceConfig config = dataSource();
        config.setAuthType(AuthType.BEARER);
        config.setToken("t");
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("X-Trace-Id", "trace-1");
        // HTTP 头值的文本传输受 JDK HttpClient 限制，只允许 ASCII 可见字符，这里使用 ASCII 值；
        // 非 ASCII 头值会被 JDK 拒绝，属于 JDK 的行为，不在客户端层做额外编码。
        headers.put("X-Custom", "custom-value");
        headers.put("User-Agent", "my-agent/1.0");
        headers.put("Accept", "application/vnd.custom+json");
        headers.put("Authorization", "Bearer override");
        headers.put("x-trace-id", "case-insensitive-override");
        config.setHeaders(headers);
        client.testConnection(config);
        StubEsServer.RecordedRequest req = server.requests().get(0);
        assertEquals("my-agent/1.0", req.header("User-Agent"));
        assertEquals("application/vnd.custom+json", req.header("Accept"));
        assertEquals("Bearer override", req.header("Authorization"));
        assertEquals("case-insensitive-override", req.header("x-trace-id"));
        assertEquals("custom-value", req.header("X-Custom"));
        assertEquals(1, req.headers().get("x-trace-id").size(), "同名头不应重复添加");
    }

    @Test
    void customHeaders_nullOrBlankNameIsIgnored() {
        server.respondFixed(200, "{}");
        DataSourceConfig config = dataSource();
        config.getHeaders().put("X-Ok", "1");
        config.getHeaders().put("", "ignored");
        config.getHeaders().put("  ", "ignored");
        ConnectionTestResult result = client.testConnection(config);
        assertTrue(result.success());
        assertEquals("1", server.requests().get(0).header("X-Ok"));
    }

    // ------------------------------------------------------------------
    // listIndices
    // ------------------------------------------------------------------

    @Test
    void listIndices_parsesFormatsAndSortsByName() {
        server.respondFixed(200, "["
                + "{\"index\":\"z-logs\",\"health\":\"green\",\"status\":\"open\",\"docs.count\":\"5\",\"store.size\":\"1258291\"},"
                + "{\"index\":\"a-metrics\",\"health\":\"yellow\",\"status\":\"open\",\"docs.count\":\"1234567\",\"store.size\":\"1073741824\"},"
                + "{\"index\":\"m-empty\",\"health\":\"red\",\"status\":\"close\",\"docs.count\":\"0\",\"store.size\":\"0\"},"
                + "{\"index\":\"b-missing\",\"health\":null,\"status\":null,\"docs.count\":null,\"store.size\":null}"
                + "]");
        List<IndexInfo> indices = client.listIndices(dataSource());
        assertEquals(List.of("a-metrics", "b-missing", "m-empty", "z-logs"), indices.stream().map(IndexInfo::name).toList());

        IndexInfo metrics = indices.get(0);
        assertEquals("yellow", metrics.health());
        assertEquals("open", metrics.status());
        assertEquals(1234567L, metrics.docsCount());
        assertEquals("1.0 GB", metrics.storeSize());

        IndexInfo missing = indices.get(1);
        assertEquals("", missing.health());
        assertEquals("", missing.status());
        assertEquals(0L, missing.docsCount());
        assertEquals("0 B", missing.storeSize());

        IndexInfo empty = indices.get(2);
        assertEquals(0L, empty.docsCount());
        assertEquals("0 B", empty.storeSize());

        IndexInfo logs = indices.get(3);
        assertEquals(5L, logs.docsCount());
        assertEquals("1.2 MB", logs.storeSize());

        assertThrows(UnsupportedOperationException.class, indices::clear);
        StubEsServer.RecordedRequest req = server.requests().get(0);
        assertEquals("GET", req.method());
        assertEquals("/_cat/indices?format=json&bytes=b&h=index,health,status,docs.count,store.size&s=index", req.uri());
    }

    @Test
    void listIndices_emptyArrayReturnsEmptyImmutableList() {
        server.respondFixed(200, "[]");
        List<IndexInfo> indices = client.listIndices(dataSource());
        assertTrue(indices.isEmpty());
        assertThrows(UnsupportedOperationException.class, indices::clear);
    }

    @Test
    void listIndices_formatsBytesHumanReadable() {
        server.respondFixed(200, "["
                + "{\"index\":\"i1\",\"health\":\"green\",\"status\":\"open\",\"docs.count\":\"1\",\"store.size\":\"1023\"},"
                + "{\"index\":\"i2\",\"health\":\"green\",\"status\":\"open\",\"docs.count\":\"1\",\"store.size\":\"1024\"},"
                + "{\"index\":\"i3\",\"health\":\"green\",\"status\":\"open\",\"docs.count\":\"1\",\"store.size\":\"1572864\"},"
                + "{\"index\":\"i4\",\"health\":\"green\",\"status\":\"open\",\"docs.count\":\"1\",\"store.size\":\"1099511627776\"}"
                + "]");
        Map<String, String> sizes = new LinkedHashMap<>();
        for (IndexInfo info : client.listIndices(dataSource())) {
            sizes.put(info.name(), info.storeSize());
        }
        assertEquals("1023 B", sizes.get("i1"));
        assertEquals("1.0 KB", sizes.get("i2"));
        assertEquals("1.5 MB", sizes.get("i3"));
        assertEquals("1.0 TB", sizes.get("i4"));

        assertEquals("0 B", EsClient.formatBytes(0));
        assertEquals("0 B", EsClient.formatBytes(-1));
        assertEquals("512 B", EsClient.formatBytes(512));
    }

    @Test
    void listIndices_non2xxThrowsWithStatusAndReason() {
        server.respondFixed(403, "{\"error\":{\"type\":\"security_exception\",\"reason\":\"action is unauthorized\"},\"status\":403}");
        EsClientException e = assertThrows(EsClientException.class, () -> client.listIndices(dataSource()));
        assertEquals(403, e.getStatusCode());
        assertTrue(e.getMessage().contains("403"), e.getMessage());
        assertTrue(e.getMessage().contains("action is unauthorized"), e.getMessage());

        server.respondFixed(500, "{\"error\":{\"type\":\"internal_error\"}}");
        EsClientException typeOnly = assertThrows(EsClientException.class, () -> client.listIndices(dataSource()));
        assertEquals(500, typeOnly.getStatusCode());
        assertTrue(typeOnly.getMessage().contains("internal_error"), typeOnly.getMessage());

        server.respondFixed(504, "upstream timeout");
        EsClientException plain = assertThrows(EsClientException.class, () -> client.listIndices(dataSource()));
        assertEquals(504, plain.getStatusCode());
        assertTrue(plain.getMessage().contains("504"), plain.getMessage());
    }

    @Test
    void listIndices_invalidResponseShapeThrowsEsClientException() {
        server.respondFixed(200, "{\"not\":\"an array\"}");
        EsClientException e = assertThrows(EsClientException.class, () -> client.listIndices(dataSource()));
        assertEquals(200, e.getStatusCode());

        server.respondFixed(200, "not json at all");
        assertThrows(EsClientException.class, () -> client.listIndices(dataSource()));

        server.respondFixed(200, "");
        assertThrows(EsClientException.class, () -> client.listIndices(dataSource()));
    }

    // ------------------------------------------------------------------
    // search
    // ------------------------------------------------------------------

    @Test
    void search_parsesTotalObjectHitsAndMissingSource() {
        String response = "{\"took\":12,\"timed_out\":false,\"hits\":{\"total\":{\"value\":10000,\"relation\":\"gte\"},\"max_score\":1.0,"
                + "\"hits\":["
                + "{\"_index\":\"logs-2025\",\"_id\":\"doc-1\",\"_score\":1.5,\"_source\":{\"message\":\"中文 内容\",\"level\":\"ERROR\",\"nested\":{\"a\":[1,2]}}},"
                + "{\"_index\":\"logs-2025\",\"_id\":\"doc-2\",\"_score\":1.0},"
                + "{\"_index\":\"logs-2025\",\"_id\":\"doc-3\",\"_score\":0.5,\"_source\":null}"
                + "]}}";
        server.respondFixed(200, response);
        SearchRequest request = new SearchRequest("logs-2025", "错误", List.of(
                new SearchFilter("level", com.elasticpanel.core.model.FilterOperator.TERM, "ERROR")), 1, 20);
        SearchResult result = client.search(dataSource(), request);

        assertEquals(10000L, result.total());
        assertEquals(12L, result.tookMs());
        assertFalse(result.timedOut());
        assertEquals(3, result.hits().size());

        SearchHit first = result.hits().get(0);
        assertEquals("doc-1", first.id());
        assertEquals("logs-2025", first.index());
        assertEquals("ERROR", first.source().get("level").asString());
        assertEquals("{\"message\":\"中文 内容\",\"level\":\"ERROR\",\"nested\":{\"a\":[1,2]}}", first.sourceJson());
        assertFalse(first.sourceJson().contains("\n"));
        assertFalse(first.sourceJson().contains("\\u"));

        SearchHit second = result.hits().get(1);
        assertEquals("doc-2", second.id());
        assertTrue(second.source().isObject());
        assertEquals(0, second.source().size());
        assertEquals("{}", second.sourceJson());

        SearchHit third = result.hits().get(2);
        assertEquals("doc-3", third.id());
        assertTrue(third.source().isObject());
        assertEquals("{}", third.sourceJson());

        StubEsServer.RecordedRequest req = server.requests().get(0);
        assertEquals("POST", req.method());
        assertEquals("/logs-2025/_search", req.uri());
        assertEquals("application/json", req.header("Content-Type"));
        assertEquals("application/json", req.header("Accept"));
        assertEquals("elastic-panel/0.1.0", req.header("User-Agent"));
        JsonNode sent = JsonUtil.parse(req.body());
        assertEquals(20, sent.get("from").asInt());
        assertEquals(20, sent.get("size").asInt());
        assertTrue(sent.get("track_total_hits").asBoolean());
        assertEquals("错误", sent.get("query").get("bool").get("must").get(0).get("simple_query_string").get("query").asString());
        assertEquals("ERROR", sent.get("query").get("bool").get("filter").get(0).get("term").get("level").get("value").asString());
    }

    @Test
    void search_parsesNumericTotalFromEs7() {
        server.respondFixed(200, "{\"took\":3,\"timed_out\":true,\"hits\":{\"total\":7,\"hits\":[]}}");
        SearchResult result = client.search(dataSource(), new SearchRequest("logs", null, null, 0, 10));
        assertEquals(7L, result.total());
        assertEquals(3L, result.tookMs());
        assertTrue(result.timedOut());
        assertTrue(result.hits().isEmpty());
        assertThrows(UnsupportedOperationException.class, result.hits()::clear);
    }

    @Test
    void search_defaultsWhenOptionalFieldsMissing() {
        server.respondFixed(200, "{\"hits\":{\"hits\":[{\"_id\":\"1\"}]}}");
        SearchResult result = client.search(dataSource(), new SearchRequest("logs", null, null, 0, 10));
        assertEquals(0L, result.total());
        assertEquals(0L, result.tookMs());
        assertFalse(result.timedOut());
        assertEquals(1, result.hits().size());
        assertEquals("1", result.hits().get(0).id());
        assertEquals("", result.hits().get(0).index());
        assertEquals("{}", result.hits().get(0).sourceJson());
    }

    @Test
    void search_emptyResponseBodyDefaults() {
        server.respondFixed(200, "{}");
        SearchResult result = client.search(dataSource(), new SearchRequest("logs", null, null, 0, 10));
        assertEquals(0L, result.total());
        assertTrue(result.hits().isEmpty());
    }

    @Test
    void search_non2xxThrowsWithStatusAndReason() {
        server.respondFixed(400, "{\"error\":{\"type\":\"parsing_exception\",\"reason\":\"unknown query [bad]\"},\"status\":400}");
        EsClientException e = assertThrows(EsClientException.class,
                () -> client.search(dataSource(), new SearchRequest("logs", null, null, 0, 10)));
        assertEquals(400, e.getStatusCode());
        assertTrue(e.getMessage().contains("unknown query [bad]"), e.getMessage());
        assertTrue(e.getMessage().contains("400"), e.getMessage());
    }

    @Test
    void search_invalidSuccessBodyThrowsEsClientException() {
        server.respondFixed(200, "not json");
        assertThrows(EsClientException.class,
                () -> client.search(dataSource(), new SearchRequest("logs", null, null, 0, 10)));
        server.respondFixed(200, "[]");
        assertThrows(EsClientException.class,
                () -> client.search(dataSource(), new SearchRequest("logs", null, null, 0, 10)));
    }

    @Test
    void search_networkErrorThrowsEsClientExceptionWithZeroStatus() throws IOException {
        int unusedPort;
        try (ServerSocket socket = new ServerSocket(0)) {
            unusedPort = socket.getLocalPort();
        }
        DataSourceConfig config = dataSource();
        config.setUrl("http://127.0.0.1:" + unusedPort);
        config.setTimeoutSeconds(3);
        EsClientException e = assertThrows(EsClientException.class,
                () -> client.search(config, new SearchRequest("logs", null, null, 0, 10)));
        assertEquals(0, e.getStatusCode());
        assertTrue(e.getMessage().length() > 0);
    }

    @Test
    void search_rejectsNullRequestAndInvalidArguments() {
        assertThrows(IllegalArgumentException.class, () -> client.search(dataSource(), null));
        assertThrows(IllegalArgumentException.class, () -> client.search(null, new SearchRequest("logs", null, null, 0, 10)));
        assertThrows(IllegalArgumentException.class, () -> client.search(dataSource(), new SearchRequest("bad/index", null, null, 0, 10)));
        assertTrue(server.requests().isEmpty());
    }

    // ------------------------------------------------------------------
    // executeQuery
    // ------------------------------------------------------------------

    @Test
    void executeQuery_postWithBodyReturnsSuccessResponse() {
        String response = "{\"acknowledged\":true,\"结果\":\"中文\"}";
        server.respondFixed(200, response);
        String body = "{\"query\":{\"match_all\":{}}}";
        QueryResponse result = client.executeQuery(dataSource(), "logs-*", QueryEndpoint.SEARCH, body);

        assertEquals(200, result.statusCode());
        assertEquals(response, result.body());
        assertEquals("POST", result.method());
        assertEquals(server.baseUrl() + "/logs-*/_search", result.requestUrl());
        assertTrue(result.durationMs() >= 0);
        assertEquals(response.getBytes(StandardCharsets.UTF_8).length, result.responseBytes());

        StubEsServer.RecordedRequest req = server.requests().get(0);
        assertEquals("POST", req.method());
        assertEquals("/logs-*/_search", req.uri(), "不应自动附加查询参数");
        assertEquals(body, req.body());
        assertEquals("application/json", req.header("Content-Type"));
    }

    @Test
    void executeQuery_getEndpointWithoutBodySendsNoBodyAndNoContentType() {
        server.respondFixed(200, "{\"logs\":{}}");
        QueryResponse result = client.executeQuery(dataSource(), "logs", QueryEndpoint.MAPPING, "");
        assertEquals(200, result.statusCode());
        assertEquals("GET", result.method());
        assertEquals(server.baseUrl() + "/logs/_mapping", result.requestUrl());
        StubEsServer.RecordedRequest req = server.requests().get(0);
        assertEquals("GET", req.method());
        assertEquals("/logs/_mapping", req.uri());
        assertEquals("", req.body());
        assertNull(req.header("Content-Type"));

        client.executeQuery(dataSource(), "logs", QueryEndpoint.SETTINGS, null);
        assertEquals("", server.requests().get(1).body());
        assertNull(server.requests().get(1).header("Content-Type"));
    }

    @Test
    void executeQuery_getEndpointWithBodySendsBody() {
        server.respondFixed(200, "{\"valid\":true}");
        String body = "{\"query\":{\"range\":{\"@timestamp\":{\"gte\":\"now-1h\"}}}}";
        QueryResponse result = client.executeQuery(dataSource(), "logs", QueryEndpoint.FIELD_CAPS, body);
        assertEquals(200, result.statusCode());
        assertEquals("GET", result.method());
        StubEsServer.RecordedRequest req = server.requests().get(0);
        assertEquals("GET", req.method());
        assertEquals("/logs/_field_caps", req.uri());
        assertEquals(body, req.body());
        assertEquals("application/json", req.header("Content-Type"));
    }

    @Test
    void executeQuery_httpErrorStatusIsReturnedNormally() {
        String errorBody = "{\"error\":{\"type\":\"parsing_exception\",\"reason\":\"bad json\"},\"status\":400}";
        server.respondFixed(400, errorBody);
        QueryResponse result = client.executeQuery(dataSource(), "logs", QueryEndpoint.SEARCH, "{\"query\":{}}");
        assertEquals(400, result.statusCode());
        assertEquals(errorBody, result.body());
        assertEquals("POST", result.method());

        server.respondFixed(500, "{\"error\":\"server error\"}");
        QueryResponse serverError = client.executeQuery(dataSource(), "logs", QueryEndpoint.COUNT, "{}");
        assertEquals(500, serverError.statusCode());
        assertEquals("{\"error\":\"server error\"}", serverError.body());
    }

    @Test
    void executeQuery_redirectStatusIsReturnedNormallyWithoutFollowing() {
        server.respondFixed(302, "{\"message\":\"redirected\"}");
        QueryResponse result = client.executeQuery(dataSource(), "logs", QueryEndpoint.SEARCH, "{}");
        assertEquals(302, result.statusCode());
        assertEquals("{\"message\":\"redirected\"}", result.body());
        assertEquals(1, server.requests().size(), "客户端不应自动跟随重定向");
    }

    @Test
    void executeQuery_invalidJsonBodyThrowsEsClientExceptionWithoutSendingRequest() {
        for (String bad : new String[]{"{bad", "{\"a\":}", "[1,2", "{}{}", "   x   "}) {
            EsClientException e = assertThrows(EsClientException.class,
                    () -> client.executeQuery(dataSource(), "logs", QueryEndpoint.SEARCH, bad), bad);
            assertEquals(0, e.getStatusCode());
            assertTrue(e.getMessage().startsWith("请求体不是合法的 JSON"), e.getMessage());
        }
        assertTrue(server.requests().isEmpty(), "非法请求体不应发出网络请求");
    }

    @Test
    void executeQuery_blankBodyIsTreatedAsNoBody() {
        server.respondFixed(200, "{}");
        client.executeQuery(dataSource(), "logs", QueryEndpoint.COUNT, "   ");
        StubEsServer.RecordedRequest req = server.requests().get(0);
        assertEquals("", req.body());
        assertNull(req.header("Content-Type"));
    }

    @Test
    void executeQuery_networkErrorThrowsEsClientExceptionWithZeroStatus() throws IOException {
        int unusedPort;
        try (ServerSocket socket = new ServerSocket(0)) {
            unusedPort = socket.getLocalPort();
        }
        DataSourceConfig config = dataSource();
        config.setUrl("http://127.0.0.1:" + unusedPort);
        config.setTimeoutSeconds(3);
        EsClientException e = assertThrows(EsClientException.class,
                () -> client.executeQuery(config, "logs", QueryEndpoint.SEARCH, "{}"));
        assertEquals(0, e.getStatusCode());
        assertTrue(e.getMessage().length() > 0);
    }

    @Test
    void executeQuery_rejectsNullEndpointAndInvalidIndexOrBaseUrl() {
        assertThrows(EsClientException.class, () -> client.executeQuery(dataSource(), "logs", null, ""));
        assertThrows(IllegalArgumentException.class, () -> client.executeQuery(dataSource(), "a/b", QueryEndpoint.SEARCH, ""));
        assertThrows(IllegalArgumentException.class, () -> client.executeQuery(dataSource(), "../x", QueryEndpoint.SEARCH, ""));
        assertThrows(IllegalArgumentException.class, () -> client.executeQuery(null, "logs", QueryEndpoint.SEARCH, ""));
        DataSourceConfig bad = dataSource();
        bad.setUrl("http://host:9200/?query=1");
        assertThrows(IllegalArgumentException.class, () -> client.executeQuery(bad, "logs", QueryEndpoint.SEARCH, ""));
        assertTrue(server.requests().isEmpty());
    }

    @Test
    void executeQuery_usesPathPrefixAndAllEndpoints() {
        server.respondFixed(200, "{}");
        DataSourceConfig config = dataSource();
        config.setUrl(server.baseUrl() + "/es/");
        for (QueryEndpoint endpoint : QueryEndpoint.values()) {
            QueryResponse response = client.executeQuery(config, "logs", endpoint, "");
            assertEquals(200, response.statusCode());
            assertEquals(endpoint.getDefaultMethod(), response.method());
            assertEquals(server.baseUrl() + "/es/logs/" + endpoint.getPath(), response.requestUrl());
        }
        assertEquals(QueryEndpoint.values().length, server.requests().size());
        for (StubEsServer.RecordedRequest req : server.requests()) {
            assertFalse(req.uri().contains("?"), "查询端点不应自动附加查询参数: " + req.uri());
        }
    }

    @Test
    void executeQuery_reportsUtf8ResponseByteLength() {
        String response = "{\"msg\":\"中文内容\"}";
        server.respondFixed(200, response);
        QueryResponse result = client.executeQuery(dataSource(), "logs", QueryEndpoint.SEARCH, "{}");
        int expected = response.getBytes(StandardCharsets.UTF_8).length;
        assertTrue(expected > response.length());
        assertEquals(expected, result.responseBytes());
        assertEquals(response, result.body());
    }

    // ------------------------------------------------------------------
    // 超时、连接与并发
    // ------------------------------------------------------------------

    @Test
    void executeQuery_requestTimeoutThrowsEsClientException() {
        // 请求超时为 timeoutSeconds * 2，这里设为 1 秒即请求超时 2 秒；模拟服务延迟 5 秒后再返回。
        server.handle(exchange -> StubEsServer.respondAfter(exchange, Duration.ofMillis(5000), 200, "{}"));
        DataSourceConfig config = dataSource();
        config.setTimeoutSeconds(1);
        EsClientException e = assertThrows(EsClientException.class,
                () -> client.executeQuery(config, "logs", QueryEndpoint.SEARCH, "{}"));
        assertEquals(0, e.getStatusCode());
        assertTrue(e.getMessage().toLowerCase().contains("timed out"), e.getMessage());
    }

    @Test
    void testConnection_requestTimeoutIsBoundedByConfiguredSeconds() throws Exception {
        // 用本地模拟服务延迟响应验证 testConnection 的请求超时受 timeoutSeconds 限制，
        // 不依赖外部网络或不可路由地址（那些地址在部分环境中会被代理或立即连上）。
        server.handle(exchange -> StubEsServer.respondAfter(exchange, Duration.ofMillis(5000), 200, "{}"));
        DataSourceConfig config = dataSource();
        config.setTimeoutSeconds(1);
        long start = System.nanoTime();
        ConnectionTestResult result = client.testConnection(config);
        long elapsedMs = (System.nanoTime() - start) / 1_000_000L;
        assertFalse(result.success());
        assertEquals(0, result.statusCode());
        assertTrue(elapsedMs >= 1500, "应等待请求超时（timeoutSeconds * 2 = 2 秒）后才返回，实际 " + elapsedMs + " ms");
        assertTrue(elapsedMs < 4500, "请求超时为 timeoutSeconds * 2，实际耗时 " + elapsedMs + " ms");
    }

    @Test
    void timeoutSeconds_nonPositiveFallsBackToDefault() {
        server.respondFixed(200, "{}");
        DataSourceConfig config = dataSource();
        config.setTimeoutSeconds(0);
        assertTrue(client.testConnection(config).success());
        config.setTimeoutSeconds(-5);
        assertTrue(client.testConnection(config).success());
        assertNotEquals(0, EsClient.DEFAULT_TIMEOUT_SECONDS);
    }

    @Test
    void client_hasNoSharedMutableStateAndCanBeCalledConcurrently() throws Exception {
        server.respondFixed(200, "{\"took\":1,\"timed_out\":false,\"hits\":{\"total\":{\"value\":1},\"hits\":[{\"_id\":\"x\",\"_index\":\"logs\"}]}}");
        int tasks = 8;
        try (ExecutorService pool = Executors.newFixedThreadPool(tasks)) {
            List<Callable<SearchResult>> calls = new ArrayList<>();
            for (int i = 0; i < tasks; i++) {
                calls.add(() -> client.search(dataSource(), new SearchRequest("logs", null, null, 0, 10)));
            }
            List<Future<SearchResult>> futures = pool.invokeAll(calls);
            for (Future<SearchResult> future : futures) {
                SearchResult result = future.get();
                assertEquals(1L, result.total());
                assertEquals(1, result.hits().size());
            }
        }
        assertEquals(tasks, server.requests().size());
    }

    @Test
    void client_keepsAuthenticationAcrossDifferentCalls() {
        // 按请求路径返回不同响应：根路径是集群信息，_cat/indices 是数组，其他查询返回对象。
        server.handle(exchange -> {
            String path = exchange.getRequestURI().getPath();
            if (path.equals("/_cat/indices")) {
                StubEsServer.respond(exchange, 200,
                        "[{\"index\":\"logs\",\"health\":\"green\",\"status\":\"open\",\"docs.count\":\"1\",\"store.size\":\"1\"}]");
            } else if (path.equals("/")) {
                StubEsServer.respond(exchange, 200,
                        "{\"cluster_name\":\"c\",\"version\":{\"number\":\"8.0.0\"},\"cluster_uuid\":\"u\"}");
            } else {
                StubEsServer.respond(exchange, 200, "{\"logs\":{}}");
            }
        });
        DataSourceConfig config = dataSource();
        config.setAuthType(AuthType.API_KEY);
        config.setApiKey("id:key");
        client.testConnection(config);
        client.listIndices(config);
        client.executeQuery(config, "logs", QueryEndpoint.MAPPING, "");
        assertEquals(3, server.requests().size());
        String expected = "ApiKey " + Base64.getEncoder().encodeToString("id:key".getBytes(StandardCharsets.UTF_8));
        for (StubEsServer.RecordedRequest req : server.requests()) {
            assertEquals(expected, req.header("Authorization"));
        }
    }

    // ------------------------------------------------------------------
    // ignoreTls（使用本地 HTTPS 自签证书模拟）
    // ------------------------------------------------------------------

    @Test
    void ignoreTls_trueAcceptsSelfSignedCertificateAndWrongHostName() {
        try (TlsStubServer tls = TlsStubServer.start()) {
            DataSourceConfig config = new DataSourceConfig();
            // 证书签发给 localhost，这里改用 127.0.0.1 访问，确保证书与主机名都不匹配。
            config.setUrl("https://127.0.0.1:" + tls.port());
            config.setIgnoreTls(true);
            ConnectionTestResult result = client.testConnection(config);
            assertTrue(result.success(), result.message());
            assertEquals("tls-cluster", result.clusterName());
            assertEquals("8.15.0", result.version());
            QueryResponse query = client.executeQuery(config, "logs", QueryEndpoint.MAPPING, "");
            assertEquals(200, query.statusCode());
            assertEquals("{\"logs\":{}}", query.body());
        }
    }

    @Test
    void ignoreTls_falseRejectsSelfSignedCertificate() {
        try (TlsStubServer tls = TlsStubServer.start()) {
            DataSourceConfig config = new DataSourceConfig();
            config.setUrl("https://127.0.0.1:" + tls.port());
            config.setIgnoreTls(false);
            ConnectionTestResult result = client.testConnection(config);
            assertFalse(result.success());
            assertEquals(0, result.statusCode());
            EsClientException e = assertThrows(EsClientException.class,
                    () -> client.executeQuery(config, "logs", QueryEndpoint.MAPPING, ""));
            assertEquals(0, e.getStatusCode());
        }
    }
}
