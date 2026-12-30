package com.elasticpanel.ui.view;

import com.elasticpanel.core.model.AuthType;
import com.elasticpanel.core.model.ConnectionTestResult;
import com.elasticpanel.core.model.DataSourceConfig;
import com.elasticpanel.ui.dialog.DataSourceDialog;
import com.elasticpanel.ui.component.Toast;
import com.elasticpanel.ui.support.Animations;
import com.elasticpanel.ui.support.AppContext;
import com.elasticpanel.ui.support.Formatters;
import com.elasticpanel.ui.support.Icons;
import com.elasticpanel.ui.support.UiNodes;
import javafx.application.Platform;
import javafx.collections.ListChangeListener;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * 数据源管理页面：展示连接列表，提供新建、编辑、删除、测试连接与浏览索引的入口。
 */
public final class DataSourceView extends BorderPane {

    private final AppContext context;
    private final VBox cardsBox = new VBox(12);
    private final TextField searchField = UiNodes.input("搜索数据源…");
    private final Label totalValue = new Label();
    private final Label onlineValue = new Label();
    private final Label offlineValue = new Label();
    private final HBox onlinePill;
    private final HBox offlinePill;
    /** 本页面会话内的连接状态，key 为数据源 id。 */
    private final Map<String, ConnectionState> testResults = new HashMap<>();
    /** 进行中的测试，key 为数据源 id，value 为本次测试的标识。 */
    private final Map<String, Object> runningTests = new HashMap<>();

    public DataSourceView(AppContext context) {
        this.context = Objects.requireNonNull(context, "context");
        getStyleClass().add("page");

        var newButton = UiNodes.button("新建数据源", "plus", "btn-primary");
        newButton.setDisable(context.isReadOnly());
        newButton.setOnAction(_ -> openCreateDialog());
        searchField.setPrefWidth(200);
        searchField.setMaxWidth(200);
        searchField.textProperty().addListener((_, _, _) -> refresh());

        var heading = new VBox(4,
                UiNodes.label("数据源", "page-title"),
                UiNodes.label("管理 Elasticsearch 连接，选择数据源后即可浏览索引或编写查询。", "page-subtitle"));
        var header = UiNodes.hbox(12, heading, UiNodes.spacer(), searchField, newButton);
        header.getStyleClass().add("page-header");
        header.setMaxWidth(Double.MAX_VALUE);

        onlinePill = statPill(onlineValue, "在线");
        offlinePill = statPill(offlineValue, "离线");
        var statsRow = UiNodes.hbox(8,
                statPill(totalValue, "数据源"),
                onlinePill,
                offlinePill);
        statsRow.getStyleClass().add("stat-pills");
        statsRow.setMaxWidth(Double.MAX_VALUE);

        var content = new VBox(14, header, statsRow, cardsBox);
        content.setFillWidth(true);

        var scroll = new ScrollPane(content);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.getStyleClass().add("page-scroll");
        setCenter(scroll);

        context.dataSources().addListener((ListChangeListener<DataSourceConfig>) _ -> runOnFxThread(this::refresh));
        refresh();
    }

    /**
     * Ctrl+K 聚焦数据源搜索框。
     */
    public void focusSearch() {
        searchField.requestFocus();
        searchField.selectAll();
    }

    /**
     * 按当前数据源列表和本页面的测试结果重建卡片与统计信息。
     */
    public void refresh() {
        if (!Platform.isFxApplicationThread()) {
            Platform.runLater(this::refresh);
            return;
        }
        testResults.keySet().removeIf(id -> context.findDataSource(id) == null);

        String selectedId = context.selectedDataSourceId();
        cardsBox.getChildren().clear();
        List<DataSourceConfig> allSources = context.dataSources();
        String query = searchField.getText() == null ? "" : searchField.getText().trim().toLowerCase(Locale.ROOT);
        List<DataSourceConfig> sources = allSources.stream()
                .filter(config -> query.isEmpty()
                        || Formatters.text(config.getName()).toLowerCase(Locale.ROOT).contains(query)
                        || Formatters.text(config.getUrl()).toLowerCase(Locale.ROOT).contains(query))
                .toList();
        if (allSources.isEmpty()) {
            cardsBox.getChildren().add(buildEmptyState());
        } else if (sources.isEmpty()) {
            cardsBox.getChildren().add(buildNoMatchState());
        } else {
            sources.stream().map(config -> buildCard(config, selectedId)).forEach(cardsBox.getChildren()::add);
        }
        updateStats();
    }

    private HBox statPill(Label valueLabel, String caption) {
        valueLabel.getStyleClass().add("stat-pill-value");
        var pill = new HBox(6, UiNodes.label(caption, "stat-pill-label"), valueLabel);
        pill.getStyleClass().add("stat-pill");
        pill.setAlignment(Pos.CENTER_LEFT);
        return pill;
    }

    private void updateStats() {
        int online = 0;
        int offline = 0;
        for (DataSourceConfig config : context.dataSources()) {
            ConnectionState state = testResults.getOrDefault(config.getId(), new ConnectionState.Untested());
            switch (state) {
                case ConnectionState.Online _ -> online++;
                case ConnectionState.Offline _ -> offline++;
                case ConnectionState.Untested _, ConnectionState.Testing _ -> {
                }
            }
        }
        totalValue.setText(Formatters.formatCount(context.dataSources().size()));
        onlineValue.setText(Formatters.formatCount(online));
        offlineValue.setText(Formatters.formatCount(offline));
        boolean hasTested = online + offline > 0;
        UiNodes.setVisibleManaged(onlinePill, hasTested);
        UiNodes.setVisibleManaged(offlinePill, hasTested);
    }

    private VBox buildEmptyState() {
        VBox emptyState;
        if (context.isReadOnly()) {
            var errorText = UiNodes.label("数据源加载失败：" + context.loadError()
                    + "。当前为只读状态，请检查数据目录或密钥文件后重启应用。", "empty-text");
            errorText.setWrapText(true);
            errorText.setMaxWidth(560);
            emptyState = new VBox(10,
                    Icons.icon("alert", 44, "#DC2626"),
                    UiNodes.label("数据源加载失败", "empty-title"),
                    errorText);
        } else {
            var createButton = UiNodes.button("新建数据源", "plus", "btn-primary");
            createButton.setOnAction(_ -> openCreateDialog());
            emptyState = new VBox(10,
                    Icons.icon("database", 44, "#94A3B8"),
                    UiNodes.label("还没有数据源", "empty-title"),
                    UiNodes.label("添加一个 Elasticsearch 地址，开始浏览索引和查询数据。", "empty-text"),
                    createButton);
        }
        emptyState.getStyleClass().add("empty-state");
        emptyState.setAlignment(Pos.CENTER);

        var card = new VBox(emptyState);
        card.getStyleClass().add("card");
        card.setMaxWidth(Double.MAX_VALUE);
        return card;
    }

    private VBox buildNoMatchState() {
        var clearButton = UiNodes.button("清除搜索", "x", "btn-sm");
        clearButton.setOnAction(_ -> searchField.clear());
        var emptyState = new VBox(10,
                Icons.icon("search", 44, "#94A3B8"),
                UiNodes.label("没有匹配的数据源", "empty-title"),
                UiNodes.label("尝试其他名称或地址关键词。", "empty-text"),
                clearButton);
        emptyState.getStyleClass().add("empty-state");
        emptyState.setAlignment(Pos.CENTER);
        var card = new VBox(emptyState);
        card.getStyleClass().add("card");
        card.setMaxWidth(Double.MAX_VALUE);
        return card;
    }

    private HBox buildCard(DataSourceConfig config, String selectedId) {
        String id = config.getId();
        ConnectionState state = id == null
                ? new ConnectionState.Untested()
                : testResults.getOrDefault(id, new ConnectionState.Untested());

        AuthType authType = config.getAuthType() == null ? AuthType.NONE : config.getAuthType();
        var titleRow = UiNodes.hbox(8,
                UiNodes.statusDot(dotStyleClass(state)),
                UiNodes.label(Formatters.text(config.getName()), "ds-name"),
                authBadge(authType));
        if (id != null && id.equals(selectedId)) {
            titleRow.getChildren().add(UiNodes.badge("当前选中", "badge-teal"));
        }

        String url = Formatters.text(config.getUrl());
        var copyButton = UiNodes.iconButton("copy", "复制地址");
        copyButton.setMinSize(32, 32);
        copyButton.setOnAction(_ -> {
            if (UiNodes.copy(url)) {
                Toast.show(window(), "地址已复制");
            } else {
                Toast.show(window(), "复制失败，请检查剪贴板权限");
            }
        });
        var urlLabel = UiNodes.label(url, "ds-url");
        urlLabel.setWrapText(true);
        var urlRow = UiNodes.hbox(6, urlLabel, copyButton);

        var metaLabel = UiNodes.label(connectionSummary(state), "ds-meta");
        metaLabel.setWrapText(true);
        UiNodes.setVisibleManaged(metaLabel, !metaLabel.getText().isEmpty());
        var metaRow = new FlowPane(Orientation.HORIZONTAL, 10, 6,
                metaLabel,
                UiNodes.label("超时 " + config.getTimeoutSeconds() + " 秒", "ds-meta"));
        if (config.isIgnoreTls()) {
            metaRow.getChildren().add(UiNodes.badge("忽略 TLS 校验", "badge-amber"));
        }
        metaRow.setAlignment(Pos.CENTER_LEFT);
        metaRow.setMaxWidth(Double.MAX_VALUE);

        var info = new VBox(7, titleRow, urlRow, metaRow);
        info.setMinWidth(0);
        HBox.setHgrow(info, Priority.ALWAYS);

        boolean testing = id != null && runningTests.containsKey(id);
        var testButton = UiNodes.button(testing ? "测试中…" : "测试连接", "zap", "btn-sm");
        testButton.setMinHeight(32);
        testButton.setDisable(testing);
        testButton.setOnAction(_ -> testConnection(config));

        var browseButton = UiNodes.button("浏览索引", "database", "btn-sm", "btn-primary");
        browseButton.setMinHeight(32);
        browseButton.setOnAction(_ -> context.openIndex(config.getId(), null));

        var queryButton = UiNodes.button("查询控制台", "terminal", "btn-sm");
        queryButton.setMinHeight(32);
        queryButton.setOnAction(_ -> context.openQuery(config.getId(), null));

        var editButton = UiNodes.iconButton("edit", "编辑数据源");
        editButton.setMinSize(32, 32);
        editButton.setPrefSize(32, 32);
        editButton.setOnAction(_ -> editDataSource(config));

        var deleteButton = UiNodes.iconButton("trash", "删除数据源", "btn-danger");
        deleteButton.setMinSize(32, 32);
        deleteButton.setPrefSize(32, 32);
        deleteButton.setOnAction(_ -> deleteDataSource(config));

        var primaryActions = UiNodes.hbox(8, testButton, browseButton, queryButton);
        primaryActions.setAlignment(Pos.CENTER_RIGHT);
        primaryActions.setMaxWidth(Double.MAX_VALUE);
        var secondaryActions = UiNodes.hbox(8, editButton, deleteButton);
        secondaryActions.setAlignment(Pos.CENTER_RIGHT);
        secondaryActions.setMaxWidth(Double.MAX_VALUE);
        var actions = new VBox(8, primaryActions, secondaryActions);
        actions.setAlignment(Pos.TOP_RIGHT);
        actions.setFillWidth(true);

        var card = new HBox(12, info, actions);
        card.getStyleClass().add("ds-card");
        card.setAlignment(Pos.TOP_LEFT);
        card.setMaxWidth(Double.MAX_VALUE);
        card.setOnMouseClicked(event -> {
            if (id != null && !UiNodes.isInsideButton(event.getTarget())) {
                context.selectDataSource(id);
                refresh();
            }
        });
        return card;
    }

    private static Label authBadge(AuthType authType) {
        return UiNodes.badge(authType.getLabel(), authType == AuthType.NONE ? "badge-gray" : "badge-teal");
    }

    private static String dotStyleClass(ConnectionState state) {
        return switch (state) {
            case ConnectionState.Untested _ -> "status-untested";
            case ConnectionState.Testing _ -> "status-warning";
            case ConnectionState.Online _ -> "status-online";
            case ConnectionState.Offline _ -> "status-offline";
        };
    }

    private static String connectionSummary(ConnectionState state) {
        return switch (state) {
            case ConnectionState.Untested _ -> "";
            case ConnectionState.Testing _ -> "正在测试连接…";
            case ConnectionState.Online(var version, var cluster, var durationMs) ->
                    "Elasticsearch " + version + " · " + cluster + " · " + Formatters.formatDuration(durationMs);
            case ConnectionState.Offline(var message) ->
                    "连接失败：" + Formatters.truncate(Formatters.failureDetail(message), 90);
        };
    }

    private void testConnection(DataSourceConfig config) {
        String id = config.getId();
        if (id == null || runningTests.containsKey(id)) {
            return;
        }
        DataSourceConfig current = context.findDataSource(id);
        if (current == null) {
            return;
        }
        DataSourceConfig snapshot = current.copy();
        ConnectionState previousState = testResults.get(id);
        Object token = new Object();
        runningTests.put(id, token);
        testResults.put(id, new ConnectionState.Testing());
        refresh();

        try {
            context.executor().submit(() -> {
                ConnectionTestResult result;
                try {
                    result = context.client().testConnection(snapshot);
                } catch (RuntimeException e) {
                    result = new ConnectionTestResult(false, "连接失败：" + Formatters.messageOf(e), "", "", "", 0L, 0);
                }
                ConnectionTestResult finalResult = result == null
                        ? new ConnectionTestResult(false, "连接失败：返回结果为空", "", "", "", 0L, 0)
                        : result;
                ConnectionState state = ConnectionState.from(finalResult);
                Platform.runLater(() -> onTestFinished(id, token, state));
            });
        } catch (RuntimeException e) {
            runningTests.remove(id, token);
            restoreTestState(id, previousState);
            refresh();
            UiNodes.error(window(), "测试连接失败", Formatters.messageOf(e));
        }
    }

    private void restoreTestState(String id, ConnectionState previousState) {
        if (previousState == null) {
            testResults.remove(id);
        } else {
            testResults.put(id, previousState);
        }
    }

    /**
     * 测试完成后的界面更新，总是在 FX 线程调用。
     */
    private void onTestFinished(String id, Object token, ConnectionState state) {
        if (runningTests.get(id) != token) {
            return;
        }
        runningTests.remove(id);
        if (context.findDataSource(id) == null) {
            return;
        }
        testResults.put(id, state);
        refresh();

        switch (state) {
            case ConnectionState.Offline(var detail) ->
                    Toast.show(window(), "连接失败：" + Formatters.truncate(Formatters.failureDetail(detail), 80));
            case ConnectionState.Online _, ConnectionState.Testing _, ConnectionState.Untested _ -> {
            }
        }
    }

    /**
     * 让指定数据源正在进行的测试失效并移除旧结果，通常在编辑或删除后调用。
     */
    private void invalidateTest(String id) {
        runningTests.remove(id);
        testResults.remove(id);
    }

    private void openCreateDialog() {
        if (context.isReadOnly()) {
            UiNodes.error(window(), "当前为只读状态", context.loadError());
            return;
        }
        Window owner = window();
        var dialog = new DataSourceDialog(owner, null, context);
        Animations.animateDialog(dialog);
        dialog.showAndWait().ifPresent(config -> {
            if (config.getId() == null || config.getId().isBlank()) {
                config.setId(UUID.randomUUID().toString());
            }
            try {
                context.upsertDataSource(config);
            } catch (RuntimeException e) {
                UiNodes.error(owner, "创建数据源失败", Formatters.messageOf(e));
                return;
            }
            refresh();
            Toast.show(owner, "数据源已创建");
        });
    }

    private void editDataSource(DataSourceConfig config) {
        if (context.isReadOnly()) {
            UiNodes.error(window(), "当前为只读状态", context.loadError());
            return;
        }
        Window owner = window();
        String id = config.getId();
        DataSourceConfig current = context.findDataSource(id);
        DataSourceConfig source = current == null ? config : current;
        var dialog = new DataSourceDialog(owner, source.copy(), context);
        Animations.animateDialog(dialog);
        dialog.showAndWait().ifPresent(edited -> {
            edited.setId(id);
            try {
                context.upsertDataSource(edited);
            } catch (RuntimeException e) {
                UiNodes.error(owner, "更新数据源失败", Formatters.messageOf(e));
                return;
            }
            invalidateTest(id);
            refresh();
            Toast.show(owner, "数据源已更新");
        });
    }

    private void deleteDataSource(DataSourceConfig config) {
        if (context.isReadOnly()) {
            UiNodes.error(window(), "当前为只读状态", context.loadError());
            return;
        }
        Window owner = window();
        String name = Formatters.text(config.getName()).isBlank() ? "未命名数据源" : config.getName();
        boolean confirmed = UiNodes.confirm(owner, "删除数据源",
                "确定删除“" + name + "”吗？已保存的连接信息会一并移除。");
        if (!confirmed) {
            return;
        }
        try {
            context.removeDataSource(config.getId());
        } catch (RuntimeException e) {
            UiNodes.error(owner, "删除数据源失败", Formatters.messageOf(e));
            return;
        }
        invalidateTest(config.getId());
        refresh();
        Toast.show(owner, "数据源已删除");
    }

    private Window window() {
        Scene scene = getScene();
        return scene == null ? null : scene.getWindow();
    }

    private static void runOnFxThread(Runnable action) {
        if (Platform.isFxApplicationThread()) {
            action.run();
        } else {
            Platform.runLater(action);
        }
    }
}
