package com.elasticpanel.core;

import com.elasticpanel.core.http.EsUrls;
import com.elasticpanel.core.model.DataSourceConfig;
import com.elasticpanel.core.model.QueryEndpoint;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * EsUrls 的单元测试：基地址规范化、索引表达式编码和端点 URL 拼接。
 */
class EsUrlsTest {

    private static DataSourceConfig ds(String url) {
        DataSourceConfig config = new DataSourceConfig();
        config.setUrl(url);
        return config;
    }

    // ------------------------------------------------------------------
    // normalizeBaseUrl
    // ------------------------------------------------------------------

    @Test
    void normalize_removesTrailingSlashesAndWhitespace() {
        assertEquals("http://localhost:9200", EsUrls.normalizeBaseUrl("  http://localhost:9200///  "));
        assertEquals("https://es.example.com", EsUrls.normalizeBaseUrl("https://es.example.com"));
    }

    @Test
    void normalize_keepsPathPrefixWithoutTrailingSlash() {
        assertEquals("http://host:9200/es", EsUrls.normalizeBaseUrl("http://host:9200/es/"));
        assertEquals("https://host/es/prod", EsUrls.normalizeBaseUrl("https://host/es/prod"));
        assertEquals("http://host:9200/es/prefix", EsUrls.normalizeBaseUrl("http://host:9200//es//prefix//"));
        assertEquals("http://host:9200/es", EsUrls.normalizeBaseUrl("http://host:9200///es"));
    }

    @Test
    void normalize_lowercasesScheme() {
        assertEquals("http://host:9200", EsUrls.normalizeBaseUrl("HTTP://host:9200"));
        assertEquals("https://host", EsUrls.normalizeBaseUrl("HtTpS://host"));
    }

    @Test
    void normalize_supportsIpv6AndExplicitPort() {
        assertEquals("http://[::1]:9200", EsUrls.normalizeBaseUrl("http://[::1]:9200/"));
        assertEquals("http://127.0.0.1:9200", EsUrls.normalizeBaseUrl("http://127.0.0.1:9200/"));
    }

    @Test
    void normalize_rejectsMissingOrWrongScheme() {
        assertThrows(IllegalArgumentException.class, () -> EsUrls.normalizeBaseUrl("localhost:9200"));
        assertThrows(IllegalArgumentException.class, () -> EsUrls.normalizeBaseUrl("ftp://host:9200"));
        assertThrows(IllegalArgumentException.class, () -> EsUrls.normalizeBaseUrl("host:9200"));
        assertThrows(IllegalArgumentException.class, () -> EsUrls.normalizeBaseUrl("http:/host"));
        assertThrows(IllegalArgumentException.class, () -> EsUrls.normalizeBaseUrl("httpss://host"));
    }

    @Test
    void normalize_rejectsEmptyAndNull() {
        assertThrows(IllegalArgumentException.class, () -> EsUrls.normalizeBaseUrl(null));
        assertThrows(IllegalArgumentException.class, () -> EsUrls.normalizeBaseUrl(""));
        assertThrows(IllegalArgumentException.class, () -> EsUrls.normalizeBaseUrl("   "));
    }

    @Test
    void normalize_rejectsQueryAndFragment() {
        assertThrows(IllegalArgumentException.class, () -> EsUrls.normalizeBaseUrl("http://host:9200/es?pretty=true"));
        assertThrows(IllegalArgumentException.class, () -> EsUrls.normalizeBaseUrl("http://host:9200/es?"));
        assertThrows(IllegalArgumentException.class, () -> EsUrls.normalizeBaseUrl("http://host:9200/#frag"));
        assertThrows(IllegalArgumentException.class, () -> EsUrls.normalizeBaseUrl("http://host:9200/es#section"));
    }

    @Test
    void normalize_rejectsMissingHostOrInvalidPort() {
        assertThrows(IllegalArgumentException.class, () -> EsUrls.normalizeBaseUrl("http://"));
        assertThrows(IllegalArgumentException.class, () -> EsUrls.normalizeBaseUrl("http:///es"));
        assertThrows(IllegalArgumentException.class, () -> EsUrls.normalizeBaseUrl("http://host:notaport"));
        assertThrows(IllegalArgumentException.class, () -> EsUrls.normalizeBaseUrl("http://host:99999"));
        assertThrows(IllegalArgumentException.class, () -> EsUrls.normalizeBaseUrl("http://host:0"));
    }

    @Test
    void normalize_rejectsEmbeddedCredentials() {
        assertThrows(IllegalArgumentException.class, () -> EsUrls.normalizeBaseUrl("http://user:pass@host:9200"));
    }

    @Test
    void normalize_rejectsMalformedSyntax() {
        assertThrows(IllegalArgumentException.class, () -> EsUrls.normalizeBaseUrl("http://host:9200/带 空格"));
        assertThrows(IllegalArgumentException.class, () -> EsUrls.normalizeBaseUrl("http://ho st:9200"));
    }

    // ------------------------------------------------------------------
    // encodeIndex
    // ------------------------------------------------------------------

    @Test
    void encodeIndex_acceptsSingleIndexAndAll() {
        assertEquals("logs-2025.01", EsUrls.encodeIndex("logs-2025.01"));
        assertEquals("_all", EsUrls.encodeIndex("_all"));
        assertEquals("logs", EsUrls.encodeIndex("  logs  "));
    }

    @Test
    void encodeIndex_acceptsCommaSeparatedAndWildcard() {
        assertEquals("logs-*,metrics-*", EsUrls.encodeIndex("logs-*,metrics-*"));
        assertEquals("a,b,c", EsUrls.encodeIndex("a,b,c"));
        assertEquals("logs_*", EsUrls.encodeIndex("logs_*"));
        assertEquals("UpperCase123", EsUrls.encodeIndex("UpperCase123"));
    }

    @Test
    void encodeIndex_rejectsEmptyAndNull() {
        assertThrows(IllegalArgumentException.class, () -> EsUrls.encodeIndex(null));
        assertThrows(IllegalArgumentException.class, () -> EsUrls.encodeIndex(""));
        assertThrows(IllegalArgumentException.class, () -> EsUrls.encodeIndex("   "));
    }

    @Test
    void encodeIndex_rejectsEmptySegments() {
        assertThrows(IllegalArgumentException.class, () -> EsUrls.encodeIndex("a,,b"));
        assertThrows(IllegalArgumentException.class, () -> EsUrls.encodeIndex(",a"));
        assertThrows(IllegalArgumentException.class, () -> EsUrls.encodeIndex("a,"));
        assertThrows(IllegalArgumentException.class, () -> EsUrls.encodeIndex(","));
    }

    @Test
    void encodeIndex_rejectsPathTraversalAndDotSegments() {
        assertThrows(IllegalArgumentException.class, () -> EsUrls.encodeIndex("."));
        assertThrows(IllegalArgumentException.class, () -> EsUrls.encodeIndex(".."));
        assertThrows(IllegalArgumentException.class, () -> EsUrls.encodeIndex("a..b"));
        assertThrows(IllegalArgumentException.class, () -> EsUrls.encodeIndex("a,.."));
        assertThrows(IllegalArgumentException.class, () -> EsUrls.encodeIndex("../secret"));
    }

    @Test
    void encodeIndex_rejectsUrlAndWhitespaceCharacters() {
        for (String bad : new String[]{"a/b", "a?b", "a#b", "a b", "a\tb", "a\nb", "a+b", "a%2Fb", "a&b", "a=b",
                "中文", "a;b", "a@b", "a:b"}) {
            assertThrows(IllegalArgumentException.class, () -> EsUrls.encodeIndex(bad), "应拒绝: " + bad);
        }
    }

    // ------------------------------------------------------------------
    // 组装 URL
    // ------------------------------------------------------------------

    @Test
    void buildRootUrl_endsWithSlashAndUsesPathPrefix() {
        assertEquals("http://host:9200/", EsUrls.buildRootUrl(ds("http://host:9200")));
        assertEquals("http://host:9200/es/", EsUrls.buildRootUrl(ds("http://host:9200/es///")));
    }

    @Test
    void buildRootUrl_rejectsNullConfig() {
        assertThrows(IllegalArgumentException.class, () -> EsUrls.buildRootUrl(null));
    }

    @Test
    void buildIndexUrl_joinsBaseIndexAndEndpointPath() {
        assertEquals("http://host:9200/logs/_search", EsUrls.buildIndexUrl(ds("http://host:9200/"), "logs", QueryEndpoint.SEARCH));
        assertEquals("http://host:9200/es/logs-*/_validate/query",
                EsUrls.buildIndexUrl(ds("http://host:9200/es"), "logs-*", QueryEndpoint.VALIDATE_QUERY));
        assertEquals("https://host/logs,a,b/_field_caps",
                EsUrls.buildIndexUrl(ds("https://host/"), "logs,a,b", QueryEndpoint.FIELD_CAPS));
    }

    @Test
    void buildIndexUrl_usesEveryEndpointPathAndMethod() {
        DataSourceConfig config = ds("http://host:9200");
        assertEquals("http://host:9200/i/_search", EsUrls.buildIndexUrl(config, "i", QueryEndpoint.SEARCH));
        assertEquals("POST", QueryEndpoint.SEARCH.getDefaultMethod());
        assertEquals("http://host:9200/i/_count", EsUrls.buildIndexUrl(config, "i", QueryEndpoint.COUNT));
        assertEquals("http://host:9200/i/_mapping", EsUrls.buildIndexUrl(config, "i", QueryEndpoint.MAPPING));
        assertEquals("http://host:9200/i/_settings", EsUrls.buildIndexUrl(config, "i", QueryEndpoint.SETTINGS));
        assertEquals("http://host:9200/i/_stats", EsUrls.buildIndexUrl(config, "i", QueryEndpoint.STATS));
        assertEquals("http://host:9200/i/_analyze", EsUrls.buildIndexUrl(config, "i", QueryEndpoint.ANALYZE));
        assertEquals("http://host:9200/i/_field_caps", EsUrls.buildIndexUrl(config, "i", QueryEndpoint.FIELD_CAPS));
        assertEquals("GET", QueryEndpoint.MAPPING.getDefaultMethod());
    }

    @Test
    void buildIndexUrl_rejectsInvalidArguments() {
        assertThrows(IllegalArgumentException.class, () -> EsUrls.buildIndexUrl(ds("http://host:9200"), "logs", null));
        assertThrows(IllegalArgumentException.class, () -> EsUrls.buildIndexUrl(ds("http://host:9200"), "bad/index", QueryEndpoint.SEARCH));
        assertThrows(IllegalArgumentException.class, () -> EsUrls.buildIndexUrl(ds("http://host:9200/?pretty"), "logs", QueryEndpoint.SEARCH));
        assertThrows(IllegalArgumentException.class, () -> EsUrls.buildIndexUrl((DataSourceConfig) null, "logs", QueryEndpoint.SEARCH));
        assertThrows(IllegalArgumentException.class, () -> EsUrls.buildIndexUrl("ftp://host", "logs", QueryEndpoint.SEARCH));
    }

    @Test
    void buildIndexUrl_stringOverloadNormalizesBaseUrl() {
        assertEquals("http://host:9200/es/logs/_mapping",
                EsUrls.buildIndexUrl("  http://host:9200/es/  ", "logs", QueryEndpoint.MAPPING));
    }

    @Test
    void buildCatIndicesUrl_usesFixedQueryParametersAndPathPrefix() {
        assertEquals("http://host:9200/_cat/indices?format=json&bytes=b&h=index,health,status,docs.count,store.size&s=index",
                EsUrls.buildCatIndicesUrl(ds("http://host:9200/")));
        assertEquals("https://host/es/_cat/indices?format=json&bytes=b&h=index,health,status,docs.count,store.size&s=index",
                EsUrls.buildCatIndicesUrl(ds("https://host/es")));
        assertThrows(IllegalArgumentException.class, () -> EsUrls.buildCatIndicesUrl(null));
    }
}
