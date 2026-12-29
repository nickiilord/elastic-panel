package com.elasticpanel.core.model;

/**
 * 允许调用的 Elasticsearch REST 端点白名单。
 *
 * <p>路径与默认 HTTP 方法都是固定值，界面只选择枚举项，不能自由输入路径。</p>
 */
public enum QueryEndpoint {
    SEARCH("_search", "POST", "搜索 _search"),
    COUNT("_count", "POST", "计数 _count"),
    MAPPING("_mapping", "GET", "映射 _mapping"),
    SETTINGS("_settings", "GET", "设置 _settings"),
    STATS("_stats", "GET", "统计 _stats"),
    VALIDATE_QUERY("_validate/query", "POST", "校验查询"),
    ANALYZE("_analyze", "POST", "分词分析 _analyze"),
    FIELD_CAPS("_field_caps", "GET", "字段类型 _field_caps");

    private final String path;
    private final String defaultMethod;
    private final String label;

    QueryEndpoint(String path, String defaultMethod, String label) {
        this.path = path;
        this.defaultMethod = defaultMethod;
        this.label = label;
    }

    /** 返回相对于索引的端点路径。 */
    public String getPath() {
        return path;
    }

    /** 返回默认 HTTP 方法。 */
    public String getDefaultMethod() {
        return defaultMethod;
    }

    /** 返回用于界面展示的名称。 */
    public String getLabel() {
        return label;
    }

    @Override
    public String toString() {
        return label;
    }
}
