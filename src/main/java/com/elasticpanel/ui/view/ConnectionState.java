package com.elasticpanel.ui.view;

import com.elasticpanel.core.model.ConnectionTestResult;

/**
 * 数据源连接状态。使用 sealed interface + record 建模，渲染时用 switch 模式匹配解构。
 */
public sealed interface ConnectionState
        permits ConnectionState.Untested, ConnectionState.Testing, ConnectionState.Online, ConnectionState.Offline {

    record Untested() implements ConnectionState {
    }

    record Testing() implements ConnectionState {
    }

    record Online(String version, String cluster, long durationMs) implements ConnectionState {
    }

    record Offline(String message) implements ConnectionState {
    }

    static ConnectionState from(ConnectionTestResult result) {
        if (result == null) {
            return new Untested();
        }
        if (result.success()) {
            return new Online(
                    result.version() == null ? "" : result.version(),
                    result.clusterName() == null ? "" : result.clusterName(),
                    result.durationMs());
        }
        return new Offline(result.message() == null ? "" : result.message());
    }
}
