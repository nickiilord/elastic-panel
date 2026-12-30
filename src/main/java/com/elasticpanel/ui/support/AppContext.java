package com.elasticpanel.ui.support;

import com.elasticpanel.core.http.EsClient;
import com.elasticpanel.core.model.DataSourceConfig;
import com.elasticpanel.core.store.DataSourceStore;
import com.elasticpanel.core.store.QueryHistoryStore;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * 界面共享状态：数据源列表、当前选择、导航回调、后端客户端与统一执行器。
 */
public final class AppContext {

    private final DataSourceStore store;
    private final QueryHistoryStore historyStore;
    private final EsClient client = new EsClient();
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    private final ObservableList<DataSourceConfig> dataSources = FXCollections.observableArrayList();
    private Consumer<Page> navigator = _ -> { };
    private String selectedDataSourceId;
    private String selectedIndex;
    private boolean readOnly;
    private String loadError = "";

    public AppContext(DataSourceStore store) {
        this.store = Objects.requireNonNull(store, "store");
        this.historyStore = new QueryHistoryStore(store.dataDir());
    }

    public DataSourceStore store() {
        return store;
    }

    public QueryHistoryStore historyStore() {
        return historyStore;
    }

    public EsClient client() {
        return client;
    }

    public ExecutorService executor() {
        return executor;
    }

    public ObservableList<DataSourceConfig> dataSources() {
        return dataSources;
    }

    public void setNavigator(Consumer<Page> navigator) {
        this.navigator = Objects.requireNonNull(navigator, "navigator");
    }

    public void navigate(Page page) {
        navigator.accept(page);
    }

    public void load() {
        readOnly = false;
        loadError = "";
        dataSources.setAll(store.load());
    }

    /**
     * 标记数据源加载失败。此后禁止保存，避免用空列表覆盖尚未读出的旧数据。
     */
    public void markLoadFailed(String message) {
        readOnly = true;
        loadError = message == null ? "" : message;
    }

    public boolean isReadOnly() {
        return readOnly;
    }

    public String loadError() {
        return loadError;
    }

    public void save() {
        if (readOnly) {
            throw new IllegalStateException("数据源加载失败，当前为只读状态，不能保存修改。请检查数据目录或密钥文件后重启应用。");
        }
        store.saveAll(new ArrayList<>(dataSources));
    }

    public DataSourceConfig findDataSource(String id) {
        if (id == null) {
            return null;
        }
        return dataSources.stream().filter(config -> id.equals(config.getId())).findFirst().orElse(null);
    }

    public DataSourceConfig selectedDataSource() {
        DataSourceConfig config = findDataSource(selectedDataSourceId);
        return config != null ? config : dataSources.isEmpty() ? null : dataSources.getFirst();
    }

    public String selectedDataSourceId() {
        DataSourceConfig config = selectedDataSource();
        return config == null ? null : config.getId();
    }

    public void selectDataSource(String id) {
        selectedDataSourceId = id;
    }

    public String selectedIndex() {
        return selectedIndex;
    }

    public void selectIndex(String index) {
        selectedIndex = index;
    }

    public void openIndex(String dataSourceId, String index) {
        selectDataSource(dataSourceId);
        selectIndex(index);
        navigate(Page.INDICES);
    }

    public void openQuery(String dataSourceId, String index) {
        selectDataSource(dataSourceId);
        selectIndex(index);
        navigate(Page.QUERY);
    }

    /**
     * 新增或更新数据源。保存失败时恢复内存列表，避免界面与磁盘不一致。
     */
    public void upsertDataSource(DataSourceConfig config) {
        if (readOnly) {
            throw new IllegalStateException("数据源加载失败，当前为只读状态，不能保存修改。请检查数据目录或密钥文件后重启应用。");
        }
        List<DataSourceConfig> before = List.copyOf(dataSources);
        int existing = -1;
        for (int i = 0; i < dataSources.size(); i++) {
            if (Objects.equals(dataSources.get(i).getId(), config.getId())) {
                existing = i;
                break;
            }
        }
        if (existing >= 0) {
            dataSources.set(existing, config);
        } else {
            dataSources.add(config);
        }
        try {
            save();
        } catch (RuntimeException e) {
            dataSources.setAll(before);
            throw e;
        }
        if (selectedDataSourceId == null) {
            selectedDataSourceId = config.getId();
        }
    }

    public void removeDataSource(String id) {
        if (readOnly) {
            throw new IllegalStateException("数据源加载失败，当前为只读状态，不能保存修改。请检查数据目录或密钥文件后重启应用。");
        }
        List<DataSourceConfig> before = List.copyOf(dataSources);
        dataSources.removeIf(config -> Objects.equals(config.getId(), id));
        try {
            save();
        } catch (RuntimeException e) {
            dataSources.setAll(before);
            throw e;
        }
        if (Objects.equals(selectedDataSourceId, id)) {
            selectedDataSourceId = dataSources.isEmpty() ? null : dataSources.getFirst().getId();
            selectedIndex = null;
        }
    }

    /**
     * 应用退出时关闭统一执行器，取消尚未完成的虚拟线程任务。
     */
    public void close() {
        executor.shutdownNow();
    }
}
