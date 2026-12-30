package com.elasticpanel.core;

import com.elasticpanel.core.model.AuthType;
import com.elasticpanel.core.model.DataSourceConfig;
import com.elasticpanel.core.model.QueryEndpoint;
import com.elasticpanel.core.model.QueryHistoryEntry;
import com.elasticpanel.core.model.SavedQuery;
import com.elasticpanel.core.store.DataSourceStore;
import com.elasticpanel.core.store.QueryHistoryStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * QueryHistoryStore 的 H2 持久化测试。
 */
class QueryHistoryStoreTest {

    @TempDir
    Path tempDir;

    private static QueryHistoryStore store(Path dir) {
        return new QueryHistoryStore(dir);
    }

    @Test
    void history_isTrimmedToDefaultLimitAndOrderedNewestFirst() {
        QueryHistoryStore store = store(tempDir);
        Instant base = Instant.parse("2026-12-30T00:00:00Z");
        for (int i = 0; i < 55; i++) {
            store.addHistory("ds-1", "logs", QueryEndpoint.SEARCH, "{\"n\":" + i + "}", 200, i, base.plusSeconds(i));
        }

        List<QueryHistoryEntry> history = store.history();
        assertEquals(QueryHistoryStore.DEFAULT_HISTORY_LIMIT, history.size());
        assertEquals(base.plusSeconds(54), history.getFirst().executedAt());
        assertEquals(base.plusSeconds(5), history.getLast().executedAt());
        assertEquals("{\"n\":54}", history.getFirst().requestBody());
        assertEquals(200, history.getFirst().statusCode());
        assertEquals(54, history.getFirst().durationMs());

        List<QueryHistoryEntry> newestFive = store.history(5);
        assertEquals(5, newestFive.size());
        assertEquals(base.plusSeconds(54), newestFive.getFirst().executedAt());
        assertEquals(base.plusSeconds(50), newestFive.getLast().executedAt());
    }

    @Test
    void history_deleteSingleAndClearAll() {
        QueryHistoryStore store = store(tempDir);
        Instant base = Instant.parse("2026-12-30T00:00:00Z");
        long first = store.addHistory("ds-1", "logs", QueryEndpoint.SEARCH, "{}", 200, 10, base);
        store.addHistory("ds-1", "logs", QueryEndpoint.COUNT, "{}", 200, 20, base.plusSeconds(1));
        store.addHistory("ds-1", "logs", QueryEndpoint.MAPPING, "", 200, 30, base.plusSeconds(2));

        store.deleteHistory(first);
        assertEquals(2, store.history().size());
        assertTrue(store.history().stream().noneMatch(entry -> entry.id() == first));

        store.clearHistory();
        assertTrue(store.history().isEmpty());
    }

    @Test
    void savedQueries_createReadUpdateDelete() {
        QueryHistoryStore store = store(tempDir);
        Instant base = Instant.parse("2026-12-30T00:00:00Z");
        long first = store.saveQuery("错误日志", "ds-1", "logs", QueryEndpoint.SEARCH,
                "{\"query\":{\"match_all\":{}}}", base);
        long second = store.saveQuery("计数", "ds-1", "logs", QueryEndpoint.COUNT,
                "{\"query\":{\"match_all\":{}}}", base.plusSeconds(1));

        List<SavedQuery> saved = store.savedQueries();
        assertEquals(2, saved.size());
        assertEquals(second, saved.getFirst().id());
        assertEquals("计数", saved.getFirst().name());
        assertEquals(QueryEndpoint.COUNT, saved.getFirst().endpoint());

        store.updateSavedQuery(first, "错误日志（已更新）", "ds-2", "logs-*", QueryEndpoint.SEARCH,
                "{\"size\":20}");
        SavedQuery updated = store.savedQueries().stream()
                .filter(query -> query.id() == first)
                .findFirst()
                .orElseThrow();
        assertEquals("错误日志（已更新）", updated.name());
        assertEquals("ds-2", updated.dataSourceId());
        assertEquals("logs-*", updated.index());
        assertEquals("{\"size\":20}", updated.requestBody());
        assertEquals(base, updated.createdAt());

        store.deleteSavedQuery(second);
        assertEquals(1, store.savedQueries().size());
        assertEquals(first, store.savedQueries().getFirst().id());
    }

    @Test
    void sharesDatabaseWithDataSourceStoreWithoutChangingDatasources() {
        DataSourceStore dataSourceStore = new DataSourceStore(tempDir);
        DataSourceConfig config = new DataSourceConfig();
        config.setId("ds-1");
        config.setName("测试集群");
        config.setUrl("http://localhost:9200");
        config.setAuthType(AuthType.NONE);
        dataSourceStore.saveAll(List.of(config));

        QueryHistoryStore historyStore = store(tempDir);
        historyStore.addHistory("ds-1", "logs", QueryEndpoint.SEARCH, "{}", 200, 12, Instant.now());
        historyStore.saveQuery("常用查询", "ds-1", "logs", QueryEndpoint.SEARCH, "{}", Instant.now());

        List<DataSourceConfig> loaded = dataSourceStore.load();
        assertEquals(1, loaded.size());
        assertEquals("ds-1", loaded.getFirst().getId());
        assertEquals("测试集群", loaded.getFirst().getName());
        assertEquals(1, historyStore.history().size());
        assertEquals(1, historyStore.savedQueries().size());
    }

    @Test
    void missingDatabaseReturnsEmptyListsAndDeleteIsNoOp() {
        QueryHistoryStore store = store(tempDir.resolve("not-created"));
        assertTrue(store.history().isEmpty());
        assertTrue(store.savedQueries().isEmpty());
        store.deleteHistory(1);
        store.clearHistory();
        store.deleteSavedQuery(1);
    }

    @Test
    void persistsAcrossStoreInstances() {
        QueryHistoryStore first = store(tempDir);
        first.addHistory("ds-1", "logs", QueryEndpoint.SEARCH, "{\"size\":10}", 200, 5,
                Instant.parse("2026-12-30T00:00:00Z"));
        first.saveQuery("收藏", "ds-1", "logs", QueryEndpoint.SEARCH, "{\"size\":10}",
                Instant.parse("2026-12-30T00:00:01Z"));

        QueryHistoryStore second = store(tempDir);
        assertEquals(1, second.history().size());
        assertEquals(1, second.savedQueries().size());
    }

    @Test
    void rejectsBlankSavedQueryNameAndNonPositiveHistoryLimit() {
        QueryHistoryStore store = store(tempDir);
        assertThrows(StoreException.class, () -> store.saveQuery("  ", "ds-1", "logs",
                QueryEndpoint.SEARCH, "{}", Instant.now()));
        assertThrows(StoreException.class, () -> store.updateSavedQuery(1, "", "ds-1", "logs",
                QueryEndpoint.SEARCH, "{}"));
        assertThrows(IllegalArgumentException.class, () -> store.history(0));
    }
}
