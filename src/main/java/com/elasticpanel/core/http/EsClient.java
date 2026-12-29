package com.elasticpanel.core.http;

import com.elasticpanel.AppVersion;
import com.elasticpanel.core.EsClientException;
import com.elasticpanel.core.JsonFormatException;
import com.elasticpanel.core.json.JsonUtil;
import com.elasticpanel.core.model.AuthType;
import com.elasticpanel.core.model.ConnectionTestResult;
import com.elasticpanel.core.model.DataSourceConfig;
import com.elasticpanel.core.model.IndexInfo;
import com.elasticpanel.core.model.QueryEndpoint;
import com.elasticpanel.core.model.QueryResponse;
import com.elasticpanel.core.model.SearchHit;
import com.elasticpanel.core.model.SearchRequest;
import com.elasticpanel.core.model.SearchResult;
import com.elasticpanel.core.query.SearchQueryBuilder;
import com.elasticpanel.core.util.ByteSizes;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509ExtendedTrustManager;
import java.io.IOException;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Elasticsearch HTTP 客户端，基于 JDK {@link HttpClient} 与 Jackson。
 *
 * <p>本类没有共享可变状态，每次调用独立创建并关闭 {@link HttpClient}，
 * 因此可以由多个后台线程同时调用。请求 URL 只能通过 {@link EsUrls} 由数据源地址、
 * 校验过的索引表达式和端点白名单拼接得到。</p>
 */
public class EsClient {

    /** 未指定或非法超时值时使用的连接超时秒数。 */
    public static final int DEFAULT_TIMEOUT_SECONDS = 15;

    /** 单次请求的超时是连接超时的倍数，用于容纳返回较慢的长查询。 */
    public static final int REQUEST_TIMEOUT_MULTIPLIER = 2;

    /** 请求头 User-Agent 的值。 */
    public static final String USER_AGENT = AppVersion.USER_AGENT;

    private static final ObjectMapper MAPPER = JsonUtil.mapper();

    /**
     * 信任所有证书并跳过主机名校验的 TrustManager，只在数据源开启 ignoreTls 时使用。
     *
     * <p>JDK 的 HttpClient 会强制把 SSLParameters 的端点识别算法设为 HTTPS，
     * 因此这里直接继承 {@link X509ExtendedTrustManager} 并空实现所有校验方法，
     * 而不是依赖 setEndpointIdentificationAlgorithm("") 生效。</p>
     */
    private static final X509ExtendedTrustManager INSECURE_TRUST_MANAGER = new X509ExtendedTrustManager() {
        @Override
        public void checkClientTrusted(X509Certificate[] chain, String authType, Socket socket) {
        }

        @Override
        public void checkServerTrusted(X509Certificate[] chain, String authType, Socket socket) {
        }

        @Override
        public void checkClientTrusted(X509Certificate[] chain, String authType, SSLEngine engine) {
        }

        @Override
        public void checkServerTrusted(X509Certificate[] chain, String authType, SSLEngine engine) {
        }

        @Override
        public void checkClientTrusted(X509Certificate[] chain, String authType) {
        }

        @Override
        public void checkServerTrusted(X509Certificate[] chain, String authType) {
        }

        @Override
        public X509Certificate[] getAcceptedIssuers() {
            return new X509Certificate[0];
        }
    };

    /**
     * 测试连接状态。发送 GET 请求到数据源根地址，解析 cluster_name、version.number、cluster_uuid。
     * 非 2xx 响应或网络异常都会返回 success=false，不抛出异常。
     */
    public ConnectionTestResult testConnection(DataSourceConfig ds) {
        long start = System.nanoTime();
        if (ds == null) {
            return failure("连接失败：数据源配置不能为空", 0, elapsedMs(start));
        }
        String url;
        try {
            url = EsUrls.buildRootUrl(ds);
        } catch (IllegalArgumentException e) {
            return failure("连接失败：" + e.getMessage(), 0, elapsedMs(start));
        }
        HttpRequest request;
        try {
            request = buildRequest(ds, url, "GET", null);
        } catch (IllegalArgumentException e) {
            return failure("连接失败：" + e.getMessage(), 0, elapsedMs(start));
        }
        try (HttpClient client = createClient(ds)) {
            HttpResponse<String> response = client.send(request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            long durationMs = elapsedMs(start);
            String body = response.body() == null ? "" : response.body();
            int status = response.statusCode();
            if (status < 200 || status >= 300) {
                return failure("HTTP " + status + detailSuffix(body), status, durationMs);
            }
            JsonNode root = parseLenient(body);
            if (root == null || !root.isObject()) {
                return failure("连接失败：响应不是合法的 JSON 对象，请确认地址指向 Elasticsearch", status, durationMs);
            }
            String clusterName = text(root.get("cluster_name"));
            JsonNode versionNode = root.get("version");
            String version = text(versionNode == null ? null : versionNode.get("number"));
            String clusterUuid = text(root.get("cluster_uuid"));
            return new ConnectionTestResult(true, "连接成功", clusterName, version, clusterUuid, durationMs, status);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return failure("连接被中断：" + exceptionMessage(e), 0, elapsedMs(start));
        } catch (IOException | RuntimeException e) {
            return failure("连接失败：" + exceptionMessage(e), 0, elapsedMs(start));
        }
    }

    /**
     * 列出全部索引，按名称排序，返回不可变列表。
     *
     * <p>非 2xx 响应、响应不是合法 JSON 数组、或缺少 index 字段时抛出 {@link EsClientException}。</p>
     */
    public List<IndexInfo> listIndices(DataSourceConfig ds) {
        requireDataSource(ds);
        String url = EsUrls.buildCatIndicesUrl(ds);
        try (HttpClient client = createClient(ds)) {
            HttpRequest request = buildRequest(ds, url, "GET", null);
            HttpResponse<String> response = send(client, request);
            String body = bodyText(response);
            if (!isSuccess(response.statusCode())) {
                throw httpError(response.statusCode(), body);
            }
            JsonNode root = parseResponseJson(body, "索引列表");
            if (!root.isArray()) {
                throw new EsClientException("索引列表响应格式错误：顶层应为 JSON 数组", response.statusCode());
            }
            List<IndexInfo> indices = new ArrayList<>();
            for (JsonNode item : root) {
                if (item == null || !item.isObject()) {
                    continue;
                }
                JsonNode indexNode = item.get("index");
                if (indexNode == null || indexNode.isNull()) {
                    continue;
                }
                String name = indexNode.asString();
                String health = text(item.get("health"));
                String status = text(item.get("status"));
                long docsCount = parseLong(item.get("docs.count"));
                String storeSize = formatBytes(parseLong(item.get("store.size")));
                indices.add(new IndexInfo(name, health, status, docsCount, storeSize));
            }
            indices.sort(Comparator.comparing(IndexInfo::name));
            return List.copyOf(indices);
        } catch (EsClientException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new EsClientException("请求被中断：" + exceptionMessage(e), e);
        } catch (IOException e) {
            throw new EsClientException("请求索引列表失败：" + exceptionMessage(e), e);
        } catch (RuntimeException e) {
            throw new EsClientException("请求索引列表失败：" + exceptionMessage(e), e);
        }
    }

    /**
     * 按条件搜索指定索引。
     *
     * <p>请求体由 {@link SearchQueryBuilder} 生成；同时兼容 ES 7/8 的
     * {@code hits.total} 对象形式与纯数字形式。非 2xx 响应抛出 {@link EsClientException}。</p>
     */
    public SearchResult search(DataSourceConfig ds, SearchRequest request) {
        requireDataSource(ds);
        if (request == null) {
            throw new IllegalArgumentException("搜索请求不能为空");
        }
        String body = SearchQueryBuilder.buildJson(request);
        String url = EsUrls.buildIndexUrl(ds, request.index(), QueryEndpoint.SEARCH);
        try (HttpClient client = createClient(ds)) {
            HttpRequest httpRequest = buildRequest(ds, url, QueryEndpoint.SEARCH.getDefaultMethod(), body);
            HttpResponse<String> response = send(client, httpRequest);
            String responseBody = bodyText(response);
            if (!isSuccess(response.statusCode())) {
                throw httpError(response.statusCode(), responseBody);
            }
            JsonNode root = parseResponseJson(responseBody, "搜索");
            if (!root.isObject()) {
                throw new EsClientException("搜索响应格式错误：顶层应为 JSON 对象", response.statusCode());
            }
            JsonNode hitsNode = root.path("hits");
            long total = 0;
            JsonNode totalNode = hitsNode.get("total");
            if (totalNode != null && !totalNode.isNull()) {
                if (totalNode.isObject()) {
                    total = parseLong(totalNode.get("value"));
                } else {
                    total = parseLong(totalNode);
                }
            }
            List<SearchHit> hits = new ArrayList<>();
            JsonNode hitArray = hitsNode.get("hits");
            if (hitArray != null && hitArray.isArray()) {
                for (JsonNode hitNode : hitArray) {
                    if (hitNode == null || !hitNode.isObject()) {
                        continue;
                    }
                    String id = text(hitNode.get("_id"));
                    String index = text(hitNode.get("_index"));
                    JsonNode source = hitNode.get("_source");
                    if (source == null || source.isNull()) {
                        source = MAPPER.createObjectNode();
                    }
                    hits.add(new SearchHit(id, index, source, JsonUtil.compact(source)));
                }
            }
            long took = parseLong(root.get("took"));
            boolean timedOut = root.path("timed_out").asBoolean(false);
            return new SearchResult(total, hits, took, timedOut);
        } catch (EsClientException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new EsClientException("请求被中断：" + exceptionMessage(e), e);
        } catch (IOException e) {
            throw new EsClientException("搜索请求失败：" + exceptionMessage(e), e);
        } catch (RuntimeException e) {
            throw new EsClientException("搜索请求失败：" + exceptionMessage(e), e);
        }
    }

    /**
     * 执行任意白名单端点查询，返回原始响应，HTTP 4xx/5xx 也会作为正常结果返回。
     *
     * <p>索引会先经 {@link EsUrls#encodeIndex} 校验，端点来自固定枚举，URL 上不添加任何查询参数。
     * body 非空时必须是合法 JSON，否则抛出 {@link EsClientException}；网络异常同样抛出
     * {@link EsClientException}，此时状态码为 0。GET 端点也允许携带请求体。</p>
     */
    public QueryResponse executeQuery(DataSourceConfig ds, String index, QueryEndpoint endpoint, String body) {
        requireDataSource(ds);
        if (endpoint == null) {
            throw new EsClientException("查询端点不能为空");
        }
        String url = EsUrls.buildIndexUrl(ds, index, endpoint);
        boolean hasBody = body != null && !body.isBlank();
        if (hasBody) {
            try {
                JsonUtil.parse(body);
            } catch (JsonFormatException e) {
                throw new EsClientException("请求体不是合法的 JSON: " + e.getMessage());
            }
        }
        String method = endpoint.getDefaultMethod();
        HttpRequest request;
        try {
            request = buildRequest(ds, url, method, hasBody ? body : null);
        } catch (IllegalArgumentException e) {
            throw new EsClientException(e.getMessage());
        }
        long start = System.nanoTime();
        try (HttpClient client = createClient(ds)) {
            HttpResponse<String> response = send(client, request);
            long durationMs = elapsedMs(start);
            String responseBody = bodyText(response);
            return new QueryResponse(response.statusCode(), responseBody, durationMs, url, method,
                    responseBody.getBytes(StandardCharsets.UTF_8).length);
        } catch (EsClientException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new EsClientException("请求被中断：" + exceptionMessage(e), e);
        } catch (IOException e) {
            throw new EsClientException("请求失败：" + exceptionMessage(e), e);
        }
    }

    /**
     * 将字节数格式化为可读文本，单位依次为 B、KB、MB、GB、TB，保留一位小数。
     * 0 输出 "0 B"，负数按 0 处理。
     */
    public static String formatBytes(long bytes) {
        return ByteSizes.format(bytes);
    }

    // ------------------------------------------------------------------
    // HTTP 客户端、请求与认证
    // ------------------------------------------------------------------

    /**
     * 按数据源配置创建 HttpClient。每次调用都会创建一个新实例，调用方负责关闭。
     */
    private HttpClient createClient(DataSourceConfig ds) {
        int timeoutSeconds = timeoutSeconds(ds);
        HttpClient.Builder builder = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(timeoutSeconds))
                .followRedirects(HttpClient.Redirect.NEVER);
        if (ds.isIgnoreTls()) {
            SSLContext context = trustAllSslContext();
            SSLParameters parameters = new SSLParameters();
            parameters.setEndpointIdentificationAlgorithm("");
            builder.sslContext(context).sslParameters(parameters);
        }
        return builder.build();
    }

    /**
     * 构造请求，依次添加默认头、认证头，最后添加自定义头（同名时覆盖前面的值）。
     */
    private HttpRequest buildRequest(DataSourceConfig ds, String url, String method, String body) {
        int timeoutSeconds = timeoutSeconds(ds);
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds((long) timeoutSeconds * REQUEST_TIMEOUT_MULTIPLIER))
                .header("Accept", "application/json")
                .header("User-Agent", USER_AGENT);
        if (body != null) {
            builder.header("Content-Type", "application/json");
        }
        Map<String, String> headers = new LinkedHashMap<>();
        String authorization = authorizationHeader(ds);
        if (authorization != null) {
            headers.put("Authorization", authorization);
        }
        Map<String, String> customHeaders = ds.getHeaders();
        if (customHeaders != null) {
            for (Map.Entry<String, String> entry : customHeaders.entrySet()) {
                if (entry.getKey() == null || entry.getKey().isBlank()) {
                    continue;
                }
                // 自定义头中与已有头同名的项覆盖已有值，比较时不区分大小写。
                headers.keySet().removeIf(existing -> existing.equalsIgnoreCase(entry.getKey()));
                headers.put(entry.getKey(), entry.getValue() == null ? "" : entry.getValue());
            }
        }
        // 前面已经按“自定义头最后添加、同名覆盖”的规则合并成一个 Map，
        // 这里必须用 setHeader（同名覆盖）而不是 header（同名追加）。
        for (Map.Entry<String, String> entry : headers.entrySet()) {
            builder.setHeader(entry.getKey(), entry.getValue());
        }
        if (body == null) {
            builder.method(method, HttpRequest.BodyPublishers.noBody());
        } else {
            builder.method(method, HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
        }
        return builder.build();
    }

    /**
     * 根据认证方式返回 Authorization 头的值；未启用认证时返回 null。
     */
    private String authorizationHeader(DataSourceConfig ds) {
        AuthType authType = ds.getAuthType() == null ? AuthType.NONE : ds.getAuthType();
        return switch (authType) {
            case NONE -> null;
            case BASIC -> {
                String username = ds.getUsername() == null ? "" : ds.getUsername();
                String password = ds.getPassword() == null ? "" : ds.getPassword();
                yield "Basic " + Base64.getEncoder()
                        .encodeToString((username + ":" + password).getBytes(StandardCharsets.UTF_8));
            }
            case BEARER -> "Bearer " + (ds.getToken() == null ? "" : ds.getToken());
            case API_KEY -> {
                String apiKey = ds.getApiKey() == null ? "" : ds.getApiKey();
                if (apiKey.indexOf(':') >= 0) {
                    yield "ApiKey " + Base64.getEncoder().encodeToString(apiKey.getBytes(StandardCharsets.UTF_8));
                }
                yield "ApiKey " + apiKey;
            }
        };
    }

    private static int timeoutSeconds(DataSourceConfig ds) {
        int configured = ds.getTimeoutSeconds();
        return configured > 0 ? configured : DEFAULT_TIMEOUT_SECONDS;
    }

    /**
     * 创建信任所有证书的 SSLContext。证书校验和主机名校验都由上面的
     * {@link #INSECURE_TRUST_MANAGER} 跳过。
     */
    private static SSLContext trustAllSslContext() {
        try {
            SSLContext context = SSLContext.getInstance("TLS");
            context.init(null, new TrustManager[]{INSECURE_TRUST_MANAGER}, new SecureRandom());
            return context;
        } catch (GeneralSecurityException e) {
            throw new EsClientException("初始化 TLS 配置失败：" + exceptionMessage(e), e);
        }
    }

    // ------------------------------------------------------------------
    // 发送请求与错误处理
    // ------------------------------------------------------------------

    private static HttpResponse<String> send(HttpClient client, HttpRequest request)
            throws IOException, InterruptedException {
        return client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private static String bodyText(HttpResponse<String> response) {
        return response.body() == null ? "" : response.body();
    }

    private static boolean isSuccess(int statusCode) {
        return statusCode >= 200 && statusCode < 300;
    }

    private static long elapsedMs(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000L;
    }

    private static ConnectionTestResult failure(String message, int statusCode, long durationMs) {
        return new ConnectionTestResult(false, message, "", "", "", durationMs, statusCode);
    }

    /**
     * 解析响应 JSON；解析失败时包装成带 HTTP 状态码的 EsClientException。
     */
    private static JsonNode parseResponseJson(String body, String action) {
        try {
            return JsonUtil.parse(body);
        } catch (JsonFormatException e) {
            throw new EsClientException(action + "响应不是合法的 JSON: " + e.getMessage(), e);
        }
    }

    private static JsonNode parseLenient(String body) {
        if (body == null || body.isBlank()) {
            return null;
        }
        try {
            return JsonUtil.parse(body);
        } catch (JsonFormatException e) {
            return null;
        }
    }

    /**
     * 从错误响应体中提取 error.reason 或 error.type，构造包含状态码与原因的异常。
     */
    private static EsClientException httpError(int statusCode, String body) {
        String reason = errorReason(body);
        String message = "Elasticsearch 返回 HTTP " + statusCode + (reason.isEmpty() ? "" : ": " + reason);
        return new EsClientException(message, statusCode);
    }

    /**
     * 从响应体中提取错误说明，优先 error.reason，其次 error.type，最后 error 文本。
     * 响应不是 JSON 时返回空字符串。
     */
    private static String errorReason(String body) {
        JsonNode root = parseLenient(body);
        if (root == null || !root.isObject()) {
            return "";
        }
        JsonNode error = root.get("error");
        if (error == null || error.isNull()) {
            return "";
        }
        if (error.isObject()) {
            String reason = text(error.get("reason"));
            if (!reason.isEmpty()) {
                return reason;
            }
            String type = text(error.get("type"));
            if (!type.isEmpty()) {
                return type;
            }
        }
        return error.asString("");
    }

    /**
     * 连接测试失败时追加的说明，形如 “，error.reason” 或 “，错误类型”；
     * 响应中没有可提取的错误信息时返回空字符串。
     */
    private static String detailSuffix(String body) {
        JsonNode root = parseLenient(body);
        String reason = "";
        String type = "";
        if (root != null && root.isObject()) {
            JsonNode error = root.get("error");
            if (error != null && !error.isNull()) {
                if (error.isObject()) {
                    reason = text(error.get("reason"));
                    type = text(error.get("type"));
                } else {
                    reason = error.asString("");
                }
            }
        }
        if (!reason.isEmpty()) {
            return "：" + reason;
        }
        if (!type.isEmpty()) {
            return "：" + type;
        }
        return "";
    }

    private static String text(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode() || node.isContainer()) {
            return "";
        }
        return node.asString("");
    }

    /**
     * 将 JSON 节点解析为非负 long，兼容数字和数字字符串；null、缺失、非数字或负数都按 0 处理。
     */
    private static long parseLong(JsonNode node) {
        if (node == null || node.isNull() || node.isContainer()) {
            return 0L;
        }
        if (node.isNumber()) {
            long value = node.asLong();
            return Math.max(value, 0L);
        }
        String raw = node.asString("").trim();
        if (raw.isEmpty()) {
            return 0L;
        }
        try {
            long value = Long.parseLong(raw);
            return Math.max(value, 0L);
        } catch (NumberFormatException e) {
            return 0L;
        }
    }

    private static void requireDataSource(DataSourceConfig ds) {
        if (ds == null) {
            throw new IllegalArgumentException("数据源配置不能为空");
        }
    }

    /**
     * 提取异常消息，消息为空时使用异常类名。
     */
    private static String exceptionMessage(Throwable e) {
        String message = e.getMessage();
        if (message == null || message.isBlank()) {
            return e.getClass().getSimpleName();
        }
        return message;
    }
}
