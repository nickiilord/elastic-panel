package com.elasticpanel.core.http;

import com.elasticpanel.core.model.DataSourceConfig;
import com.elasticpanel.core.model.QueryEndpoint;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Elasticsearch 请求 URL 的构造工具。
 *
 * <p>所有 URL 都由数据源基地址、经过校验的索引表达式和固定端点白名单拼接而成，
 * 不接受界面输入的任意路径或查询参数。</p>
 */
public final class EsUrls {

    /** 允许出现在索引表达式单个逗号段内的字符：字母、数字、*、-、_、. */
    private static final Pattern INDEX_SEGMENT = Pattern.compile("[A-Za-z0-9*\\-_.]+");

    private EsUrls() {
    }

    /**
     * 规范化数据源基地址。
     *
     * <p>处理内容：去除首尾空白；要求 http 或 https；要求主机名有效；拒绝查询参数、片段和
     * 内嵌的用户名密码；允许路径前缀；去掉路径末尾的全部斜杠；协议名转为小写。</p>
     *
     * @throws IllegalArgumentException URL 为空或不符合要求
     */
    public static String normalizeBaseUrl(String rawUrl) {
        if (rawUrl == null) {
            throw new IllegalArgumentException("数据源 URL 不能为空");
        }
        String trimmed = rawUrl.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException("数据源 URL 不能为空");
        }
        String lower = trimmed.toLowerCase(Locale.ROOT);
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            throw new IllegalArgumentException("数据源 URL 必须以 http:// 或 https:// 开头");
        }
        URI uri;
        try {
            uri = new URI(trimmed);
        } catch (URISyntaxException e) {
            throw new IllegalArgumentException("数据源 URL 格式非法: " + e.getMessage());
        }
        String scheme = uri.getScheme();
        if (scheme == null) {
            throw new IllegalArgumentException("数据源 URL 必须以 http:// 或 https:// 开头");
        }
        scheme = scheme.toLowerCase(Locale.ROOT);
        if (!scheme.equals("http") && !scheme.equals("https")) {
            throw new IllegalArgumentException("数据源 URL 只支持 http 或 https 协议");
        }
        if (uri.getRawQuery() != null || uri.getRawFragment() != null) {
            throw new IllegalArgumentException("数据源 URL 不能包含查询参数（?）或片段（#）");
        }
        if (uri.getRawUserInfo() != null) {
            throw new IllegalArgumentException("数据源 URL 不能包含用户名或密码，请在认证配置中填写");
        }
        if (uri.getPort() == 0 || uri.getPort() > 65535) {
            throw new IllegalArgumentException("数据源 URL 的端口必须在 1 到 65535 之间: " + trimmed);
        }
        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            throw new IllegalArgumentException("数据源 URL 缺少有效的主机名: " + trimmed);
        }
        String authority = uri.getRawAuthority();
        if (authority == null || authority.isBlank()) {
            throw new IllegalArgumentException("数据源 URL 缺少有效的主机名: " + trimmed);
        }
        String path = uri.getRawPath() == null ? "" : uri.getRawPath();
        // 合并路径中连续的斜杠，例如 //es//prefix 规范化为 /es/prefix。
        path = path.replaceAll("/{2,}", "/");
        while (path.endsWith("/")) {
            path = path.substring(0, path.length() - 1);
        }
        return scheme + "://" + authority + path;
    }

    /**
     * 校验并返回索引表达式。
     *
     * <p>先去首尾空白；允许 {@code _all}、用逗号分隔的多个索引以及 {@code *} 通配符。
     * 每个逗号段只允许字母、数字、{@code *}、{@code -}、{@code _}、{@code .}；
     * 拒绝空段、{@code .}、{@code ..}、包含 {@code ..} 的段、空白和所有其他字符
     * （例如 {@code /}、{@code ?}、{@code #}、{@code %}）。合法字符在 URL 路径中都是安全字符，
     * 因此原样保留，不做额外的百分号编码。</p>
     *
     * @throws IllegalArgumentException 索引为空或不合法
     */
    public static String encodeIndex(String index) {
        if (index == null) {
            throw new IllegalArgumentException("索引不能为空");
        }
        String trimmed = index.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException("索引不能为空");
        }
        String[] segments = trimmed.split(",", -1);
        for (String segment : segments) {
            if (segment.isEmpty()) {
                throw new IllegalArgumentException("索引表达式包含空的索引段: " + trimmed);
            }
            if (!INDEX_SEGMENT.matcher(segment).matches()) {
                throw new IllegalArgumentException("索引段包含不允许的字符: " + segment);
            }
            if (segment.equals(".") || segment.contains("..")) {
                throw new IllegalArgumentException("索引段不能是 . 或包含 ..: " + segment);
            }
        }
        return trimmed;
    }

    /**
     * 构造数据源根地址，末尾带一个斜杠，例如 {@code http://localhost:9200/}。
     */
    public static String buildRootUrl(DataSourceConfig ds) {
        requireDataSource(ds);
        return normalizeBaseUrl(ds.getUrl()) + "/";
    }

    /**
     * 构造“基础地址/索引/端点路径”形式的请求 URL。
     */
    public static String buildIndexUrl(DataSourceConfig ds, String index, QueryEndpoint endpoint) {
        requireDataSource(ds);
        return buildIndexUrl(ds.getUrl(), index, endpoint);
    }

    /**
     * 使用原始基地址字符串构造“基础地址/索引/端点路径”形式的请求 URL。
     */
    public static String buildIndexUrl(String baseUrl, String index, QueryEndpoint endpoint) {
        String base = normalizeBaseUrl(baseUrl);
        String encodedIndex = encodeIndex(index);
        if (endpoint == null) {
            throw new IllegalArgumentException("查询端点不能为空");
        }
        return base + "/" + encodedIndex + "/" + endpoint.getPath();
    }

    /**
     * 构造索引列表 URL。查询参数是固定白名单：
     * {@code format=json&bytes=b&h=index,health,status,docs.count,store.size&s=index}。
     */
    public static String buildCatIndicesUrl(DataSourceConfig ds) {
        requireDataSource(ds);
        return normalizeBaseUrl(ds.getUrl())
                + "/_cat/indices?format=json&bytes=b&h=index,health,status,docs.count,store.size&s=index";
    }

    private static void requireDataSource(DataSourceConfig ds) {
        if (ds == null) {
            throw new IllegalArgumentException("数据源配置不能为空");
        }
    }
}
