package com.elasticpanel.core.model;

/**
 * 连接 Elasticsearch 时使用的认证方式。
 */
public enum AuthType {
    /** 不认证。 */
    NONE("无认证"),
    /** HTTP Basic 认证，使用用户名和密码。 */
    BASIC("Basic 认证"),
    /** Bearer Token 认证。 */
    BEARER("Bearer Token"),
    /** Elasticsearch API Key 认证。 */
    API_KEY("API Key");

    private final String label;

    AuthType(String label) {
        this.label = label;
    }

    /** 返回用于界面展示的中文名称。 */
    public String getLabel() {
        return label;
    }
}
