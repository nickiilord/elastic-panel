package com.elasticpanel.ui.dialog;

import com.elasticpanel.core.model.DataSourceConfig;
import com.elasticpanel.core.model.QueryDraft;
import com.elasticpanel.core.model.QueryHistoryEntry;
import com.elasticpanel.core.model.SavedQuery;
import com.elasticpanel.ui.support.AppContext;
import com.elasticpanel.ui.support.Formatters;
import com.elasticpanel.ui.support.UiNodes;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * 查询历史与收藏面板：支持过滤、回填、收藏命名、重命名、删除和清空历史。
 */
public final class QueryLibraryDialog extends Dialog<Void> {

    private static final DateTimeFormatter TIME_FORMAT =
            DateTimeFormatter.ofPattern("MM-dd HH:mm:ss").withZone(ZoneId.systemDefault());

    private final AppContext context;
    private final Consumer<QueryDraft> onUse;
    private final TextField searchField = UiNodes.input("搜索历史或收藏…");
    private final Label messageLabel = UiNodes.label("", "muted", "query-library-message");
    private final Label historyCount = UiNodes.label("", "muted");
    private final Label savedCount = UiNodes.label("", "muted");
    private final Button historyTab = new Button("历史");
    private final Button savedTab = new Button("收藏");
    private final Button clearHistoryButton = UiNodes.button("清空历史", "trash", "btn-sm", "btn-ghost");
    private final VBox historyList = new VBox(8);
    private final VBox savedList = new VBox(8);
    private final ScrollPane historyScroll = new ScrollPane(historyList);
    private final ScrollPane savedScroll = new ScrollPane(savedList);
    private final VBox historyPane = new VBox(8);
    private final VBox savedPane = new VBox(8);
    private final StackPane listArea = new StackPane();

    private List<QueryHistoryEntry> history = List.of();
    private List<SavedQuery> saved = List.of();

    public QueryLibraryDialog(Window owner, AppContext context, Consumer<QueryDraft> onUse) {
        this.context = context;
        this.onUse = onUse;
        UiNodes.styleDialog(this, owner, "查询历史与收藏");
        setResizable(true);
        getDialogPane().getButtonTypes().add(new ButtonType("关闭", ButtonBar.ButtonData.CANCEL_CLOSE));

        searchField.textProperty().addListener((_, _, _) -> render());
        historyTab.getStyleClass().addAll("tab-button", "tab-button-active");
        savedTab.getStyleClass().add("tab-button");
        historyTab.setOnAction(_ -> showHistory());
        savedTab.setOnAction(_ -> showSaved());
        clearHistoryButton.setOnAction(_ -> clearHistory());
        UiNodes.setVisibleManaged(messageLabel, false);

        var tabs = new HBox(4, historyTab, savedTab);
        tabs.setAlignment(Pos.CENTER_LEFT);

        historyList.setFillWidth(true);
        savedList.setFillWidth(true);
        configureScroll(historyScroll);
        configureScroll(savedScroll);
        VBox.setVgrow(historyScroll, Priority.ALWAYS);
        VBox.setVgrow(savedScroll, Priority.ALWAYS);

        var historyHeader = new HBox(8, historyCount, UiNodes.spacer(), clearHistoryButton);
        historyHeader.setAlignment(Pos.CENTER_LEFT);
        historyPane.getChildren().addAll(historyHeader, historyScroll);
        historyPane.setFillWidth(true);
        historyPane.setMinWidth(0);
        historyPane.setMaxHeight(Double.MAX_VALUE);

        var savedHeader = new HBox(8, savedCount);
        savedHeader.setAlignment(Pos.CENTER_LEFT);
        savedPane.getChildren().addAll(savedHeader, savedScroll);
        savedPane.setFillWidth(true);
        savedPane.setMinWidth(0);
        savedPane.setMaxHeight(Double.MAX_VALUE);

        listArea.getChildren().addAll(historyPane, savedPane);
        listArea.setMinHeight(300);
        listArea.setMaxHeight(Double.MAX_VALUE);
        VBox.setVgrow(listArea, Priority.ALWAYS);

        var root = new VBox(12, searchField, tabs, messageLabel, listArea);
        root.getStyleClass().add("query-library-root");
        root.setPrefSize(640, 540);
        getDialogPane().setContent(root);

        showHistory();
        reload();
        setOnShown(_ -> reload());
    }

    private static void configureScroll(ScrollPane scroll) {
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        scroll.setMinHeight(260);
        scroll.setMaxHeight(Double.MAX_VALUE);
        scroll.getStyleClass().add("query-library-scroll");
    }

    private void reload() {
        try {
            history = context.historyStore().history();
            saved = context.historyStore().savedQueries();
        } catch (RuntimeException e) {
            history = List.of();
            saved = List.of();
            setMessage("读取查询历史失败：" + Formatters.messageOf(e));
        }
        render();
    }

    private void render() {
        String query = searchField.getText() == null
                ? "" : searchField.getText().trim().toLowerCase(Locale.ROOT);
        List<QueryHistoryEntry> visibleHistory = history.stream()
                .filter(entry -> matches(query,
                        dataSourceName(entry.dataSourceId()),
                        entry.index(),
                        entry.endpoint().getPath(),
                        entry.endpoint().getLabel(),
                        entry.requestBody(),
                        String.valueOf(entry.statusCode())))
                .toList();
        List<SavedQuery> visibleSaved = saved.stream()
                .filter(item -> matches(query,
                        item.name(),
                        dataSourceName(item.dataSourceId()),
                        item.index(),
                        item.endpoint().getPath(),
                        item.endpoint().getLabel(),
                        item.requestBody()))
                .toList();

        historyCount.setText("共 " + visibleHistory.size() + " 条");
        savedCount.setText("共 " + visibleSaved.size() + " 条");
        clearHistoryButton.setDisable(history.isEmpty());

        historyList.getChildren().clear();
        if (visibleHistory.isEmpty()) {
            historyList.getChildren().add(UiNodes.label(
                    history.isEmpty() ? "暂无查询历史" : "没有匹配的历史记录", "muted"));
        } else {
            visibleHistory.forEach(entry -> historyList.getChildren().add(buildHistoryItem(entry)));
        }

        savedList.getChildren().clear();
        if (visibleSaved.isEmpty()) {
            savedList.getChildren().add(UiNodes.label(
                    saved.isEmpty() ? "暂无收藏查询" : "没有匹配的收藏查询", "muted"));
        } else {
            visibleSaved.forEach(item -> savedList.getChildren().add(buildSavedItem(item)));
        }
    }

    private VBox buildHistoryItem(QueryHistoryEntry entry) {
        var item = new VBox(6);
        item.getStyleClass().add("query-library-item");
        item.setMaxWidth(Double.MAX_VALUE);

        var endpointBadge = UiNodes.badge(
                entry.endpoint().getDefaultMethod() + " " + entry.endpoint().getPath(), "badge-teal");
        var title = UiNodes.label(Formatters.text(entry.index()), "query-library-title");
        title.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(title, Priority.ALWAYS);
        var duration = UiNodes.label(Formatters.formatDuration(entry.durationMs()), "muted");
        var titleRow = new HBox(8, endpointBadge, title, duration);
        titleRow.setAlignment(Pos.CENTER_LEFT);

        var meta = UiNodes.label(dataSourceName(entry.dataSourceId())
                + " · 状态 " + entry.statusCode() + " · " + TIME_FORMAT.format(entry.executedAt()),
                "query-library-meta");
        meta.setWrapText(true);
        String bodyText = Formatters.text(entry.requestBody()).replace('\n', ' ').trim();
        var body = UiNodes.label(Formatters.truncate(bodyText, 180), "query-library-body");
        body.setWrapText(true);
        body.setMaxWidth(Double.MAX_VALUE);
        UiNodes.setVisibleManaged(body, !bodyText.isEmpty());

        var useButton = UiNodes.button("回填", "play", "btn-sm");
        useButton.setOnAction(_ -> useDraft(entry.toDraft()));
        var favoriteButton = UiNodes.button("收藏", "star", "btn-sm");
        favoriteButton.setOnAction(_ -> favoriteHistory(entry));
        var deleteButton = UiNodes.iconButton("trash", "删除历史", "btn-danger");
        deleteButton.setOnAction(_ -> deleteHistory(entry));
        var actions = new HBox(6, useButton, favoriteButton, deleteButton);
        actions.setAlignment(Pos.CENTER_RIGHT);

        item.getChildren().addAll(titleRow, meta, body, actions);
        return item;
    }

    private VBox buildSavedItem(SavedQuery savedQuery) {
        var item = new VBox(6);
        item.getStyleClass().add("query-library-item");
        item.setMaxWidth(Double.MAX_VALUE);

        var title = UiNodes.label(Formatters.text(savedQuery.name()), "query-library-title");
        title.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(title, Priority.ALWAYS);
        var created = UiNodes.label(TIME_FORMAT.format(savedQuery.createdAt()), "muted");
        var titleRow = new HBox(8, title, created);
        titleRow.setAlignment(Pos.CENTER_LEFT);

        var meta = UiNodes.label(dataSourceName(savedQuery.dataSourceId())
                + " · " + savedQuery.endpoint().getDefaultMethod() + " " + savedQuery.endpoint().getPath()
                + " · " + Formatters.text(savedQuery.index()), "query-library-meta");
        meta.setWrapText(true);
        String bodyText = Formatters.text(savedQuery.requestBody()).replace('\n', ' ').trim();
        var body = UiNodes.label(Formatters.truncate(bodyText, 180), "query-library-body");
        body.setWrapText(true);
        body.setMaxWidth(Double.MAX_VALUE);
        UiNodes.setVisibleManaged(body, !bodyText.isEmpty());

        var useButton = UiNodes.button("回填", "play", "btn-sm");
        useButton.setOnAction(_ -> useDraft(savedQuery.toDraft()));
        var renameButton = UiNodes.button("重命名", "edit", "btn-sm");
        renameButton.setOnAction(_ -> renameSaved(savedQuery));
        var deleteButton = UiNodes.iconButton("trash", "删除收藏", "btn-danger");
        deleteButton.setOnAction(_ -> deleteSaved(savedQuery));
        var actions = new HBox(6, useButton, renameButton, deleteButton);
        actions.setAlignment(Pos.CENTER_RIGHT);

        item.getChildren().addAll(titleRow, meta, body, actions);
        return item;
    }

    private void favoriteHistory(QueryHistoryEntry entry) {
        String defaultName = Formatters.text(entry.index()) + " " + entry.endpoint().getPath();
        UiNodes.promptText(window(), "收藏查询", "为这条查询命名", defaultName).ifPresent(name -> {
            try {
                context.historyStore().saveQuery(name, entry.dataSourceId(), entry.index(),
                        entry.endpoint(), entry.requestBody(), Instant.now());
                reload();
                setMessage("已收藏：" + name.trim());
            } catch (RuntimeException e) {
                setMessage("收藏失败：" + Formatters.messageOf(e));
            }
        });
    }

    private void renameSaved(SavedQuery savedQuery) {
        UiNodes.promptText(window(), "重命名收藏", "修改收藏名称", savedQuery.name()).ifPresent(name -> {
            try {
                context.historyStore().updateSavedQuery(savedQuery.id(), name, savedQuery.dataSourceId(),
                        savedQuery.index(), savedQuery.endpoint(), savedQuery.requestBody());
                reload();
                setMessage("已重命名：" + name.trim());
            } catch (RuntimeException e) {
                setMessage("重命名失败：" + Formatters.messageOf(e));
            }
        });
    }

    private void deleteHistory(QueryHistoryEntry entry) {
        try {
            context.historyStore().deleteHistory(entry.id());
            reload();
            setMessage("已删除一条历史");
        } catch (RuntimeException e) {
            setMessage("删除失败：" + Formatters.messageOf(e));
        }
    }

    private void deleteSaved(SavedQuery savedQuery) {
        try {
            context.historyStore().deleteSavedQuery(savedQuery.id());
            reload();
            setMessage("已删除收藏：" + savedQuery.name());
        } catch (RuntimeException e) {
            setMessage("删除失败：" + Formatters.messageOf(e));
        }
    }

    private void clearHistory() {
        if (history.isEmpty()) {
            return;
        }
        if (!UiNodes.confirm(window(), "清空历史", "确定清空全部查询历史吗？")) {
            return;
        }
        try {
            context.historyStore().clearHistory();
            reload();
            setMessage("查询历史已清空");
        } catch (RuntimeException e) {
            setMessage("清空失败：" + Formatters.messageOf(e));
        }
    }

    private void useDraft(QueryDraft draft) {
        onUse.accept(draft);
        close();
    }

    private void showHistory() {
        UiNodes.setVisibleManaged(historyPane, true);
        UiNodes.setVisibleManaged(savedPane, false);
        UiNodes.toggleStyleClass(historyTab, "tab-button-active", true);
        UiNodes.toggleStyleClass(savedTab, "tab-button-active", false);
    }

    private void showSaved() {
        UiNodes.setVisibleManaged(historyPane, false);
        UiNodes.setVisibleManaged(savedPane, true);
        UiNodes.toggleStyleClass(historyTab, "tab-button-active", false);
        UiNodes.toggleStyleClass(savedTab, "tab-button-active", true);
    }

    private void setMessage(String message) {
        messageLabel.setText(message);
        UiNodes.setVisibleManaged(messageLabel, message != null && !message.isBlank());
    }

    private String dataSourceName(String id) {
        DataSourceConfig config = context.findDataSource(id);
        return config == null ? Formatters.text(id) : Formatters.text(config.getName());
    }

    private static boolean matches(String query, String... values) {
        if (query.isEmpty()) {
            return true;
        }
        for (String value : values) {
            if (value != null && value.toLowerCase(Locale.ROOT).contains(query)) {
                return true;
            }
        }
        return false;
    }

    private Window window() {
        return getDialogPane().getScene() == null ? null : getDialogPane().getScene().getWindow();
    }
}
