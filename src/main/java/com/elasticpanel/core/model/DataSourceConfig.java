package com.elasticpanel.core.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 数据源连接配置，可被 Jackson 序列化为 JSON。
 *
 * <p>password、token、apiKey 属于敏感字段，持久化时由
 * {@link com.elasticpanel.core.store.DataSourceStore} 负责加密。</p>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class DataSourceConfig {

    private String id;
    private String name;
    private String url;
    private AuthType authType = AuthType.NONE;
    private String username;
    private String password;
    private String token;
    private String apiKey;
    private Map<String, String> headers = new LinkedHashMap<>();
    private boolean ignoreTls;
    private int timeoutSeconds = 15;

    public DataSourceConfig() {
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getUrl() {
        return url;
    }

    public void setUrl(String url) {
        this.url = url;
    }

    public AuthType getAuthType() {
        return authType;
    }

    public void setAuthType(AuthType authType) {
        this.authType = authType == null ? AuthType.NONE : authType;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }

    public String getToken() {
        return token;
    }

    public void setToken(String token) {
        this.token = token;
    }

    public String getApiKey() {
        return apiKey;
    }

    public void setApiKey(String apiKey) {
        this.apiKey = apiKey;
    }

    public Map<String, String> getHeaders() {
        return headers;
    }

    public void setHeaders(Map<String, String> headers) {
        if (headers == null) {
            this.headers = new LinkedHashMap<>();
        } else {
            // 使用新的 LinkedHashMap，避免外部修改传入的 Map。
            this.headers = new LinkedHashMap<>(headers);
        }
    }

    public boolean isIgnoreTls() {
        return ignoreTls;
    }

    public void setIgnoreTls(boolean ignoreTls) {
        this.ignoreTls = ignoreTls;
    }

    public int getTimeoutSeconds() {
        return timeoutSeconds;
    }

    public void setTimeoutSeconds(int timeoutSeconds) {
        this.timeoutSeconds = timeoutSeconds;
    }

    /**
     * 返回深拷贝，修改副本不会影响原对象。
     */
    public DataSourceConfig copy() {
        DataSourceConfig copy = new DataSourceConfig();
        copy.id = id;
        copy.name = name;
        copy.url = url;
        copy.authType = authType;
        copy.username = username;
        copy.password = password;
        copy.token = token;
        copy.apiKey = apiKey;
        copy.headers = headers == null ? new LinkedHashMap<>() : new LinkedHashMap<>(headers);
        copy.ignoreTls = ignoreTls;
        copy.timeoutSeconds = timeoutSeconds;
        return copy;
    }
}
