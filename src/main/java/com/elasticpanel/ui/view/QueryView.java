package com.elasticpanel.ui.view;

import com.elasticpanel.core.http.EsUrls;
import com.elasticpanel.core.json.JsonUtil;
import com.elasticpanel.core.model.DataSourceConfig;
import com.elasticpanel.core.model.IndexInfo;
import com.elasticpanel.core.model.QueryDraft;
import com.elasticpanel.core.model.QueryEndpoint;
import com.elasticpanel.core.model.QueryResponse;
import com.elasticpanel.ui.component.ResponseFindBar;
import com.elasticpanel.ui.component.Toast;
import com.elasticpanel.ui.dialog.QueryLibraryDialog;
import com.elasticpanel.ui.support.Animations;
import com.elasticpanel.ui.support.AppContext;
import com.elasticpanel.ui.support.Formatters;
import com.elasticpanel.ui.support.Icons;
import com.elasticpanel.ui.support.JsonHighlighter;
import com.elasticpanel.ui.support.JsonExporter;
import com.elasticpanel.ui.support.LatestTask;
import com.elasticpanel.ui.support.UiNodes;
import javafx.collections.FXCollections;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.OverrunStyle;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Rectangle;
import javafx.scene.text.Text;
import javafx.scene.text.TextAlignment;
import javafx.scene.text.TextFlow;
import javafx.stage.Window;
import javafx.util.StringConverter;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.time.Instant;

/**
 * 查询控制台：用户只编写查询 JSON，URL 由数据源、索引和端点自动拼接。
 */
public final class QueryView extends BorderPane {

    private static final String TEMPLATE_MATCH_ALL = """
            {
              "query": {
                "match_all": {}
              },
              "size": 10
            }
            """;

    private static final String TEMPLATE_FULL_TEXT = """
            {
              "query": {
                "simple_query_string": {
                  "query": "error timeout",
                  "fields": ["message", "service"],
                  "default_operator": "and"
                }
              },
              "size": 10
            }
            """;

    private static final String TEMPLATE_RANGE = """
            {
              "query": {
                "range": {
                  "@timestamp": {
                    "gte": "now-24h",
                    "lte": "now"
                  }
                }
              },
              "size": 10,
              "sort": [
                { "@timestamp": { "order": "desc" } }
              ]
            }
            """;

    private static final String TEMPLATE_AGGREGATION = """
            {
              "size": 0,
              "aggs": {
                "by_level": {
                  "terms": {
                    "field": "level.keyword",
                    "size": 10
                  }
                }
              }
            }
            """;

    /** 超过该字符数的响应跳过逐 token 语法着色，避免在 JavaFX 线程创建过多文本节点。 */
    private static final int MAX_HIGHLIGHT_CHARS = 300_000;

    private enum ResponseTab {
        FORMATTED, PLAIN, RAW
    }

    private final AppContext context;
    private final LatestTask indicesTask;
    private final LatestTask queryTask;

    private final ComboBox<DataSourceConfig> dataSourceCombo = new ComboBox<>();
    private final ComboBox<String> indexCombo = new ComboBox<>();
    private final ComboBox<QueryEndpoint> endpointCombo = new ComboBox<>();
    private final Label methodBadge = new Label("—");
    private final Label urlText = new Label("请选择数据源和索引");
    private final Button copyUrlButton = UiNodes.iconButton("copy", "复制 URL");
    private final Label endpointHint = UiNodes.label("", "form-hint");
    private final Label indexError = UiNodes.label("", "form-error");
    private final Button retryIndexButton = UiNodes.button("重试加载索引", "refresh", "btn-sm");

    private final TextArea editor = new TextArea();
    private final Label lineNumbers = new Label();
    private final HBox editorWrap = new HBox();
    private final Label editorStatus = UiNodes.label("", "muted", "editor-status");
    private final Label inlineError = UiNodes.label("", "inline-error");
    private final Button formatButton = UiNodes.button("格式化", "braces", "btn-sm");
    private final Button clearButton = UiNodes.button("清空", "trash", "btn-sm", "btn-ghost");
    private final Button sendButton = UiNodes.button("发送请求", "play", "btn-primary");

    private final Label statusBadge = UiNodes.label("", "badge");
    private final Label responseMeta = UiNodes.label("", "muted");
    private final Button copyResponseButton = UiNodes.button("复制响应", "copy", "btn-sm");
    private final Button exportResponseButton = UiNodes.button("导出 JSON", "download", "btn-sm");
    private final Button formattedTab = new Button("格式化");
    private final Button plainTab = new Button("纯文本");
    private final Button rawTab = new Button("原始");
    private final ScrollPane formattedScroll = new ScrollPane();
    private final TextArea plainArea = new TextArea();
    private final TextArea rawArea = new TextArea();
    private final VBox emptyBox = new VBox();
    private final VBox loadingOverlay = new VBox();
    private final StackPane responseBodyArea = new StackPane();
    private final ResponseFindBar findBar;

    private QueryResponse currentResponse;
    private String currentUrl;
    private boolean hasResponseContent;
    private ResponseTab activeResponseTab = ResponseTab.FORMATTED;
    private boolean updatingDataSourceCombo;
    private boolean updatingIndexCombo;
    private String loadedDsId;

    public QueryView(AppContext context) {
        this.context = context;
        this.indicesTask = new LatestTask(context.executor());
        this.queryTask = new LatestTask(context.executor());
        this.findBar = new ResponseFindBar(this::findTargetArea);
        getStyleClass().add("page");
        buildLayout();
        addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.F && (event.isControlDown() || event.isMetaDown())) {
                if (hasResponseContent) {
                    findBar.open();
                    event.consume();
                }
            } else if (event.getCode() == KeyCode.ESCAPE && findBar.isOpen()) {
                findBar.close();
                event.consume();
            }
        });
        refresh();
    }

    /**
     * 页面显示时调用，刷新数据源与索引选项。
     */
    public void refresh() {
        // 页面重新显示时作废在途请求并清空旧响应，避免旧目标的结果出现在新选择下。
        queryTask.cancel();
        showEmptyResponse();
        updatingDataSourceCombo = true;
        dataSourceCombo.setItems(FXCollections.observableArrayList(context.dataSources()));
        dataSourceCombo.setValue(context.selectedDataSource());
        updatingDataSourceCombo = false;

        DataSourceConfig selected = dataSourceCombo.getValue();
        if (selected == null) {
            indicesTask.cancel();
            loadedDsId = null;
            updatingIndexCombo = true;
            indexCombo.setItems(FXCollections.observableArrayList());
            indexCombo.setValue(null);
            updatingIndexCombo = false;
            updateUrlPreview();
            return;
        }
        loadIndices(selected);
    }

    private void buildLayout() {
        VBox titleBox = new VBox(4,
                UiNodes.label("查询控制台", "page-title"),
                UiNodes.label("只写查询 JSON，URL 自动拼接。", "page-subtitle"));
        Button libraryButton = UiNodes.button("历史 / 收藏", "clock", "btn-sm");
        libraryButton.setOnAction(_ -> openQueryLibrary());
        Button favoriteCurrentButton = UiNodes.button("收藏当前", "star", "btn-sm");
        favoriteCurrentButton.setOnAction(_ -> favoriteCurrentQuery());
        HBox header = new HBox(12, titleBox, UiNodes.spacer(), favoriteCurrentButton, libraryButton);
        header.getStyleClass().add("page-header");

        dataSourceCombo.setPromptText("选择数据源");
        dataSourceCombo.setMaxWidth(Double.MAX_VALUE);
        dataSourceCombo.setConverter(new StringConverter<>() {
            @Override
            public String toString(DataSourceConfig config) {
                return config == null ? "" : config.getName();
            }

            @Override
            public DataSourceConfig fromString(String text) {
                return null;
            }
        });
        dataSourceCombo.valueProperty().addListener((_, _, selected) -> {
            if (updatingDataSourceCombo || selected == null) {
                return;
            }
            queryTask.cancel();
            showEmptyResponse();
            context.selectDataSource(selected.getId());
            context.selectIndex(null);
            loadIndices(selected);
        });

        indexCombo.setPromptText("选择索引");
        indexCombo.setMaxWidth(Double.MAX_VALUE);
        indexCombo.setConverter(new StringConverter<>() {
            @Override
            public String toString(String value) {
                if (value == null) {
                    return "";
                }
                return "*".equals(value) ? "全部索引 (*)" : value;
            }

            @Override
            public String fromString(String text) {
                return text;
            }
        });
        indexCombo.valueProperty().addListener((_, _, value) -> {
            if (updatingIndexCombo || value == null) {
                return;
            }
            queryTask.cancel();
            showEmptyResponse();
            context.selectIndex(value);
            updateUrlPreview();
        });

        endpointCombo.setItems(FXCollections.observableArrayList(QueryEndpoint.values()));
        endpointCombo.setValue(QueryEndpoint.SEARCH);
        UiNodes.configureEnumCombo(endpointCombo,
                endpoint -> endpoint.getDefaultMethod() + "  " + endpoint.getPath());
        endpointCombo.setMaxWidth(Double.MAX_VALUE);
        endpointCombo.valueProperty().addListener((_, _, _) -> {
            queryTask.cancel();
            showEmptyResponse();
            updateUrlPreview();
            updateEndpointHint();
        });

        GridPane fieldsPane = new GridPane();
        fieldsPane.setHgap(10);
        fieldsPane.setVgap(8);
        for (int i = 0; i < 3; i++) {
            ColumnConstraints column = new ColumnConstraints();
            column.setPercentWidth(100.0 / 3);
            column.setHgrow(Priority.ALWAYS);
            fieldsPane.getColumnConstraints().add(column);
        }
        VBox dataSourceField = fieldBox("数据源", dataSourceCombo);
        VBox indexField = fieldBox("索引", indexCombo);
        VBox endpointField = fieldBox("端点", endpointCombo);
        fieldsPane.add(dataSourceField, 0, 0);
        fieldsPane.add(indexField, 1, 0);
        fieldsPane.add(endpointField, 2, 0);
        GridPane.setHgrow(dataSourceField, Priority.ALWAYS);
        GridPane.setHgrow(indexField, Priority.ALWAYS);
        GridPane.setHgrow(endpointField, Priority.ALWAYS);

        methodBadge.getStyleClass().add("method-badge");
        methodBadge.setMinWidth(Region.USE_PREF_SIZE);
        urlText.getStyleClass().add("url-text");
        urlText.setMinWidth(0);
        urlText.setMaxWidth(Double.MAX_VALUE);
        urlText.setTextOverrun(OverrunStyle.ELLIPSIS);
        HBox.setHgrow(urlText, Priority.ALWAYS);
        copyUrlButton.setOnAction(_ -> copyUrl());
        HBox urlPreview = new HBox(9, Icons.icon("lock", 14, "#64748B"), methodBadge, urlText, copyUrlButton);
        urlPreview.getStyleClass().add("url-preview");
        urlPreview.setAlignment(Pos.CENTER_LEFT);

        indexError.setWrapText(true);
        UiNodes.setVisibleManaged(indexError, false);
        UiNodes.setVisibleManaged(retryIndexButton, false);
        retryIndexButton.setOnAction(_ -> {
            DataSourceConfig selected = dataSourceCombo.getValue();
            if (selected != null) {
                loadIndices(selected);
            }
        });
        HBox indexErrorRow = new HBox(8, indexError, retryIndexButton);
        indexErrorRow.setAlignment(Pos.CENTER_LEFT);

        VBox builderCard = new VBox(10,
                UiNodes.label("请求目标", "section-title"),
                fieldsPane,
                urlPreview,
                indexErrorRow,
                endpointHint);
        builderCard.getStyleClass().add("card");

        editor.getStyleClass().add("json-editor");
        editor.setWrapText(false);
        editor.setPrefRowCount(14);
        editor.setMinHeight(160);
        editor.setMaxHeight(Double.MAX_VALUE);
        editor.setPromptText("在这里编写查询 JSON…");
        HBox.setHgrow(editor, Priority.ALWAYS);

        lineNumbers.getStyleClass().add("line-numbers");
        lineNumbers.setFocusTraversable(false);
        lineNumbers.setMouseTransparent(true);
        lineNumbers.setWrapText(false);
        lineNumbers.setMinWidth(40);
        lineNumbers.setPrefWidth(40);
        lineNumbers.setMaxWidth(40);
        lineNumbers.setMinHeight(0);
        lineNumbers.setMaxHeight(Double.MAX_VALUE);
        lineNumbers.setAlignment(Pos.TOP_RIGHT);
        lineNumbers.setTextAlignment(TextAlignment.RIGHT);
        // 行号与编辑器使用相同的等宽字体、字号和顶部 12px 内边距，行距设为 0 才能逐行对齐。
        lineNumbers.setLineSpacing(0.0);
        lineNumbers.translateYProperty().bind(editor.scrollTopProperty().negate());

        Pane lineNumberPane = new Pane(lineNumbers);
        lineNumberPane.getStyleClass().add("line-number-pane");
        lineNumberPane.setMinWidth(40);
        lineNumberPane.setPrefWidth(40);
        lineNumberPane.setMaxWidth(40);
        lineNumberPane.setMinHeight(160);
        lineNumberPane.setMaxHeight(Double.MAX_VALUE);
        Rectangle lineClip = new Rectangle();
        lineClip.widthProperty().bind(lineNumberPane.widthProperty());
        lineClip.heightProperty().bind(lineNumberPane.heightProperty());
        lineNumberPane.setClip(lineClip);

        editorWrap.getChildren().addAll(lineNumberPane, editor);
        editorWrap.getStyleClass().add("editor-wrap");
        editorWrap.setMinHeight(160);
        editorWrap.setMaxHeight(Double.MAX_VALUE);
        HBox.setHgrow(editor, Priority.ALWAYS);
        VBox.setVgrow(editorWrap, Priority.ALWAYS);

        FlowPane templateChips = new FlowPane(6, 6);
        templateChips.getChildren().addAll(
                templateButton("match_all", () -> applyTemplate(TEMPLATE_MATCH_ALL)),
                templateButton("全文检索", () -> applyTemplate(TEMPLATE_FULL_TEXT)),
                templateButton("范围查询", () -> applyTemplate(TEMPLATE_RANGE)),
                templateButton("聚合统计", () -> applyTemplate(TEMPLATE_AGGREGATION)));

        inlineError.setWrapText(true);
        inlineError.setMaxWidth(Double.MAX_VALUE);
        UiNodes.setVisibleManaged(inlineError, false);

        formatButton.setOnAction(_ -> formatEditor());
        clearButton.setOnAction(_ -> clearEditor());
        sendButton.setOnAction(_ -> send());
        Label shortcutHint = UiNodes.label("Ctrl/⌘ + Enter 发送", "muted", "shortcut-hint");
        HBox toolbar = new HBox(8, shortcutHint, UiNodes.spacer(), formatButton, clearButton, sendButton);
        toolbar.setAlignment(Pos.CENTER_LEFT);

        HBox editorHeader = new HBox(8, UiNodes.label("查询 JSON", "section-title"), UiNodes.spacer(),
                editorStatus);
        editorHeader.setAlignment(Pos.CENTER_LEFT);

        VBox editorCard = new VBox(10, editorHeader, templateChips, editorWrap, inlineError, toolbar);
        editorCard.getStyleClass().add("card");
        editorCard.setMaxHeight(Double.MAX_VALUE);
        VBox.setVgrow(editorWrap, Priority.ALWAYS);

        VBox left = new VBox(12, builderCard, editorCard);
        left.getStyleClass().add("query-left");
        left.setMinWidth(0);
        left.setPrefWidth(600);
        left.setMaxHeight(Double.MAX_VALUE);
        VBox.setVgrow(editorCard, Priority.ALWAYS);

        statusBadge.setVisible(false);
        statusBadge.setManaged(false);
        responseMeta.setMinWidth(0);
        responseMeta.setMaxWidth(Double.MAX_VALUE);
        responseMeta.setTextOverrun(OverrunStyle.ELLIPSIS);
        copyResponseButton.setDisable(true);
        copyResponseButton.setMinWidth(Region.USE_PREF_SIZE);
        copyResponseButton.setOnAction(_ -> copyResponse());
        exportResponseButton.setDisable(true);
        exportResponseButton.setMinWidth(Region.USE_PREF_SIZE);
        exportResponseButton.setOnAction(_ -> exportResponse());
        statusBadge.setMinWidth(Region.USE_PREF_SIZE);
        Label responseTitle = UiNodes.label("响应", "section-title");
        responseTitle.setMinWidth(Region.USE_PREF_SIZE);
        HBox responseTitleRow = new HBox(8, responseTitle, statusBadge, UiNodes.spacer(),
                exportResponseButton, copyResponseButton);
        responseTitleRow.getStyleClass().add("response-title-row");
        responseTitleRow.setAlignment(Pos.CENTER_LEFT);
        VBox responseHeader = new VBox(4, responseTitleRow, responseMeta);
        responseHeader.getStyleClass().add("response-header");
        responseHeader.setAlignment(Pos.CENTER_LEFT);

        formattedTab.getStyleClass().addAll("tab-button", "tab-button-active");
        plainTab.getStyleClass().add("tab-button");
        rawTab.getStyleClass().add("tab-button");
        formattedTab.setOnAction(_ -> setActiveTab(ResponseTab.FORMATTED));
        plainTab.setOnAction(_ -> setActiveTab(ResponseTab.PLAIN));
        rawTab.setOnAction(_ -> setActiveTab(ResponseTab.RAW));
        HBox tabsRow = new HBox(4, formattedTab, plainTab, rawTab);
        tabsRow.setAlignment(Pos.CENTER_LEFT);

        formattedScroll.getStyleClass().add("response-body");
        formattedScroll.setFitToWidth(true);
        formattedScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        formattedScroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        formattedScroll.setMinHeight(180);
        formattedScroll.setMaxHeight(Double.MAX_VALUE);

        plainArea.getStyleClass().add("response-code-area");
        plainArea.setEditable(false);
        plainArea.setWrapText(false);
        plainArea.setPrefRowCount(14);
        plainArea.setMinHeight(180);
        plainArea.setMaxHeight(Double.MAX_VALUE);
        UiNodes.setVisibleManaged(plainArea, false);

        rawArea.getStyleClass().add("response-code-area");
        rawArea.setEditable(false);
        rawArea.setWrapText(false);
        rawArea.setPrefRowCount(14);
        rawArea.setMinHeight(180);
        rawArea.setMaxHeight(Double.MAX_VALUE);
        UiNodes.setVisibleManaged(rawArea, false);

        emptyBox.getStyleClass().add("empty-state");
        emptyBox.setAlignment(Pos.CENTER);
        emptyBox.setMaxWidth(420);
        Label emptyText = UiNodes.label("在左侧编写查询 JSON，点击“发送请求”查看结果。", "empty-text");
        emptyText.setMaxWidth(360);
        emptyBox.getChildren().addAll(Icons.icon("terminal", 38, "#94A3B8"),
                UiNodes.label("还没有响应", "empty-title"), emptyText);

        ProgressIndicator indicator = new ProgressIndicator();
        indicator.setPrefSize(28, 28);
        loadingOverlay.getStyleClass().add("loading-overlay");
        loadingOverlay.setAlignment(Pos.CENTER);
        loadingOverlay.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
        loadingOverlay.getChildren().addAll(indicator, UiNodes.label("正在发送请求…", "muted"));
        UiNodes.setVisibleManaged(loadingOverlay, false);

        responseBodyArea.setMinHeight(180);
        responseBodyArea.setMaxHeight(Double.MAX_VALUE);
        responseBodyArea.getChildren().addAll(formattedScroll, plainArea, rawArea, emptyBox, loadingOverlay);
        VBox.setVgrow(responseBodyArea, Priority.ALWAYS);

        VBox responsePanel = new VBox(10, responseHeader, tabsRow, findBar, responseBodyArea);
        responsePanel.getStyleClass().add("response-panel");
        responsePanel.setMaxHeight(Double.MAX_VALUE);
        VBox.setVgrow(responseBodyArea, Priority.ALWAYS);

        VBox right = new VBox(12, responsePanel);
        right.getStyleClass().add("query-right");
        right.setMinWidth(0);
        right.setPrefWidth(560);
        right.setMaxHeight(Double.MAX_VALUE);
        VBox.setVgrow(responsePanel, Priority.ALWAYS);

        SplitPane querySplit = new SplitPane(left, right);
        querySplit.getStyleClass().add("query-split");
        querySplit.setDividerPositions(0.52);
        querySplit.setMinWidth(0);
        querySplit.setMaxHeight(Double.MAX_VALUE);
        VBox.setVgrow(querySplit, Priority.ALWAYS);

        VBox rootBox = new VBox(16, header, querySplit);
        rootBox.setFillWidth(true);
        rootBox.setMinWidth(0);
        rootBox.setMaxHeight(Double.MAX_VALUE);
        VBox.setVgrow(querySplit, Priority.ALWAYS);
        setCenter(rootBox);

        editor.setText(TEMPLATE_MATCH_ALL.stripTrailing());
        updateEditorStatus(updateLineNumbers());
        editor.textProperty().addListener((_, _, _) -> {
            updateEditorStatus(updateLineNumbers());
            hideInlineError();
        });
        editor.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ENTER && (event.isControlDown() || event.isMetaDown())) {
                send();
                event.consume();
            } else if (event.getCode() == KeyCode.TAB) {
                editor.replaceSelection("  ");
                event.consume();
            }
        });

        showEmptyResponse();
        updateUrlPreview();
        updateEndpointHint();
    }

    private VBox fieldBox(String label, Node control) {
        VBox box = new VBox(5, UiNodes.formLabel(label), control);
        box.getStyleClass().add("form-field");
        box.setMaxWidth(Double.MAX_VALUE);
        return box;
    }

    private Button templateButton(String text, Runnable action) {
        Button button = new Button(text);
        button.setMnemonicParsing(false);
        button.getStyleClass().add("template-chip");
        button.setOnAction(_ -> action.run());
        return button;
    }

    private void loadIndices(DataSourceConfig dataSource) {
        boolean sameSource = Objects.equals(loadedDsId, dataSource.getId());
        UiNodes.setVisibleManaged(indexError, false);
        UiNodes.setVisibleManaged(retryIndexButton, false);
        if (!sameSource) {
            updatingIndexCombo = true;
            indexCombo.setItems(FXCollections.observableArrayList());
            indexCombo.setValue(null);
            updatingIndexCombo = false;
        }
        updateUrlPreview();

        indicesTask.run(
                () -> context.client().listIndices(dataSource),
                result -> {
                    UiNodes.setVisibleManaged(indexError, false);
                    UiNodes.setVisibleManaged(retryIndexButton, false);
                    List<String> options = new ArrayList<>();
                    options.add("*");
                    for (IndexInfo info : result) {
                        options.add(info.name());
                    }
                    loadedDsId = dataSource.getId();
                    updatingIndexCombo = true;
                    indexCombo.setItems(FXCollections.observableArrayList(options));
                    String wanted = context.selectedIndex();
                    String chosen = wanted != null && options.contains(wanted)
                            ? wanted : (options.size() > 1 ? options.get(1) : "*");
                    indexCombo.setValue(chosen);
                    updatingIndexCombo = false;
                    context.selectIndex(chosen);
                    updateUrlPreview();
                },
                error -> {
                    if (!sameSource) {
                        updatingIndexCombo = true;
                        indexCombo.setItems(FXCollections.observableArrayList());
                        indexCombo.setValue(null);
                        updatingIndexCombo = false;
                    }
                    String message = Formatters.errorMessage(error);
                    indexError.setText("加载索引失败：" + Formatters.truncate(message, 140));
                    UiNodes.setVisibleManaged(indexError, true);
                    UiNodes.setVisibleManaged(retryIndexButton, true);
                    toast("加载索引失败：" + Formatters.truncate(message, 80));
                    updateUrlPreview();
                });
    }

    private void updateUrlPreview() {
        DataSourceConfig dataSource = dataSourceCombo.getValue();
        String index = indexCombo.getValue();
        QueryEndpoint endpoint = endpointCombo.getValue();
        if (dataSource == null || index == null || index.isBlank() || endpoint == null) {
            methodBadge.setText("—");
            urlText.setText("请选择数据源和索引");
            urlText.setTooltip(null);
            currentUrl = null;
            sendButton.setDisable(true);
            return;
        }
        try {
            String url = EsUrls.buildIndexUrl(dataSource, index, endpoint);
            currentUrl = url;
            methodBadge.setText(endpoint.getDefaultMethod());
            urlText.setText(url);
            urlText.setTooltip(new Tooltip(url));
            sendButton.setDisable(false);
        } catch (IllegalArgumentException e) {
            methodBadge.setText("—");
            urlText.setText("无法拼接 URL：" + e.getMessage());
            urlText.setTooltip(null);
            currentUrl = null;
            sendButton.setDisable(true);
        }
    }

    private void updateEndpointHint() {
        QueryEndpoint endpoint = endpointCombo.getValue();
        boolean getEndpoint = isGetEndpoint(endpoint);
        endpointHint.setText(getEndpoint ? "当前为 GET 端点，无需请求体。" : switch (endpoint) {
            case SEARCH -> "在 _search 端点执行查询 DSL。";
            case COUNT -> "统计匹配文档数量，可携带查询体。";
            case VALIDATE_QUERY -> "校验查询 DSL 是否合法。";
            case ANALYZE -> "分析文本分词，需要请求体。";
            case MAPPING, SETTINGS, STATS, FIELD_CAPS -> "";
        });
        updateEditorForEndpoint(getEndpoint);
    }

    private boolean isGetEndpoint(QueryEndpoint endpoint) {
        return switch (endpoint) {
            case MAPPING, SETTINGS, STATS, FIELD_CAPS -> true;
            case SEARCH, COUNT, VALIDATE_QUERY, ANALYZE -> false;
        };
    }

    private void updateEditorForEndpoint(boolean getEndpoint) {
        editor.setDisable(getEndpoint);
        formatButton.setDisable(getEndpoint);
        clearButton.setDisable(getEndpoint);
        lineNumbers.setOpacity(getEndpoint ? 0.45 : 1.0);
        UiNodes.toggleStyleClass(editorWrap, "editor-disabled", getEndpoint);
        updateEditorStatus(updateLineNumbers());
    }

    private void send() {
        if (currentUrl == null) {
            toast("请先选择数据源和索引");
            return;
        }
        DataSourceConfig dataSource = dataSourceCombo.getValue();
        String index = indexCombo.getValue();
        QueryEndpoint endpoint = endpointCombo.getValue();
        boolean getEndpoint = isGetEndpoint(endpoint);
        String body = getEndpoint ? "" : (editor.getText() == null ? "" : editor.getText().trim());
        if (!body.isEmpty()) {
            try {
                JsonUtil.parseObject(body);
            } catch (RuntimeException e) {
                showInlineError("请求体不是合法的 JSON 对象：" + e.getMessage());
                return;
            }
        }
        hideInlineError();
        setSending(true);
        long startedAt = System.nanoTime();

        queryTask.run(
                () -> context.client().executeQuery(dataSource, index, endpoint, body),
                response -> {
                    setSending(false);
                    renderResponse(response);
                    recordHistory(dataSource, index, endpoint, body, response.statusCode(), response.durationMs());
                },
                error -> {
                    setSending(false);
                    long durationMs = (System.nanoTime() - startedAt) / 1_000_000;
                    String message = Formatters.errorMessage(error);
                    renderNetworkError(message);
                    recordHistory(dataSource, index, endpoint, body, 0, durationMs);
                    toast("请求失败：" + Formatters.truncate(message, 80));
                });
    }

    private void setSending(boolean sending) {
        sendButton.setDisable(sending || currentUrl == null);
        sendButton.setText(sending ? "发送中…" : "发送请求");
        sendButton.setGraphic(Icons.icon("play", 15, "#FFFFFF"));
        showLoading(sending);
    }

    private void showLoading(boolean show) {
        UiNodes.setVisibleManaged(loadingOverlay, show);
        if (show) {
            UiNodes.setVisibleManaged(emptyBox, false);
            UiNodes.setVisibleManaged(formattedScroll, false);
            UiNodes.setVisibleManaged(plainArea, false);
            UiNodes.setVisibleManaged(rawArea, false);
            Animations.animateFade(loadingOverlay);
        }
    }

    private void renderResponse(QueryResponse response) {
        findBar.close();
        currentResponse = response;
        hasResponseContent = true;
        UiNodes.setVisibleManaged(loadingOverlay, false);
        UiNodes.setVisibleManaged(emptyBox, false);
        UiNodes.setVisibleManaged(statusBadge, true);
        boolean success = response.statusCode() >= 200 && response.statusCode() < 300;
        UiNodes.toggleStyleClass(statusBadge, "status-ok", success);
        UiNodes.toggleStyleClass(statusBadge, "status-error", !success);
        statusBadge.setText(response.statusCode() + " " + reasonPhrase(response.statusCode()));

        StringBuilder meta = new StringBuilder("耗时 ").append(Formatters.formatDuration(response.durationMs()))
                .append(" · 大小 ").append(Formatters.formatBytes(response.responseBytes()));
        String hits = extractHitTotal(response.body());
        if (hits != null) {
            meta.append(" · 命中 ").append(hits).append(" 条");
        }
        responseMeta.setText(meta.toString());
        responseMeta.setTooltip(new Tooltip(response.method() + " " + response.requestUrl() + "\n" + meta));
        copyResponseButton.setDisable(false);
        exportResponseButton.setDisable(false);

        if (response.body().length() > MAX_HIGHLIGHT_CHARS) {
            // 大响应只做纯文本展示，避免逐 token 生成大量 Text 节点阻塞界面。
            Text largeText = new Text("响应较大，已跳过语法着色；可切换到“原始”视图查看。\n\n"
                    + response.body());
            largeText.getStyleClass().add("large-response-text");
            TextFlow largeFlow = new TextFlow(largeText);
            largeFlow.setLineSpacing(3);
            formattedScroll.setContent(largeFlow);
        } else {
            formattedScroll.setContent(JsonHighlighter.highlight(response.body()));
        }
        String prettyText;
        try {
            prettyText = JsonUtil.pretty(response.body());
        } catch (RuntimeException _) {
            prettyText = response.body();
        }
        plainArea.setText(prettyText);
        plainArea.positionCaret(0);
        rawArea.setText(response.body());
        rawArea.positionCaret(0);
        setActiveTab(ResponseTab.FORMATTED);
    }

    private void renderNetworkError(String message) {
        findBar.close();
        currentResponse = null;
        hasResponseContent = true;
        UiNodes.setVisibleManaged(loadingOverlay, false);
        UiNodes.setVisibleManaged(emptyBox, false);
        UiNodes.setVisibleManaged(statusBadge, true);
        UiNodes.toggleStyleClass(statusBadge, "status-ok", false);
        UiNodes.toggleStyleClass(statusBadge, "status-error", true);
        statusBadge.setText("请求失败");
        responseMeta.setText("网络错误或请求未完成");
        responseMeta.setTooltip(null);
        copyResponseButton.setDisable(true);
        exportResponseButton.setDisable(true);

        TextFlow flow = new TextFlow();
        Text text = new Text(message);
        text.getStyleClass().add("network-error-text");
        flow.getChildren().add(text);
        flow.setLineSpacing(3);
        formattedScroll.setContent(flow);
        plainArea.setText(message);
        plainArea.positionCaret(0);
        rawArea.setText(message);
        rawArea.positionCaret(0);
        setActiveTab(ResponseTab.FORMATTED);
    }

    private void showEmptyResponse() {
        findBar.close();
        currentResponse = null;
        hasResponseContent = false;
        // 切换目标会作废在途请求；这里同步恢复发送按钮文案，避免残留“发送中…”。
        sendButton.setText("发送请求");
        sendButton.setGraphic(Icons.icon("play", 15, "#FFFFFF"));
        UiNodes.setVisibleManaged(statusBadge, false);
        responseMeta.setText("");
        responseMeta.setTooltip(null);
        copyResponseButton.setDisable(true);
        exportResponseButton.setDisable(true);
        UiNodes.setVisibleManaged(formattedScroll, false);
        UiNodes.setVisibleManaged(plainArea, false);
        UiNodes.setVisibleManaged(rawArea, false);
        UiNodes.setVisibleManaged(emptyBox, true);
        UiNodes.setVisibleManaged(loadingOverlay, false);
        UiNodes.toggleStyleClass(formattedTab, "tab-button-active", true);
        UiNodes.toggleStyleClass(plainTab, "tab-button-active", false);
        UiNodes.toggleStyleClass(rawTab, "tab-button-active", false);
        activeResponseTab = ResponseTab.FORMATTED;
    }

    private void setActiveTab(ResponseTab tab) {
        if (!hasResponseContent) {
            return;
        }
        activeResponseTab = tab;
        UiNodes.setVisibleManaged(formattedScroll, tab == ResponseTab.FORMATTED);
        UiNodes.setVisibleManaged(plainArea, tab == ResponseTab.PLAIN);
        UiNodes.setVisibleManaged(rawArea, tab == ResponseTab.RAW);
        UiNodes.toggleStyleClass(formattedTab, "tab-button-active", tab == ResponseTab.FORMATTED);
        UiNodes.toggleStyleClass(plainTab, "tab-button-active", tab == ResponseTab.PLAIN);
        UiNodes.toggleStyleClass(rawTab, "tab-button-active", tab == ResponseTab.RAW);
        Node target = switch (tab) {
            case FORMATTED -> formattedScroll;
            case PLAIN -> plainArea;
            case RAW -> rawArea;
        };
        Animations.animateFade(target);
    }

    private void copyResponse() {
        if (currentResponse != null) {
            if (UiNodes.copy(currentResponse.body())) {
                toast("响应已复制");
            } else {
                toast("复制失败，请检查剪贴板权限");
            }
        }
    }

    private void copyUrl() {
        if (currentUrl != null) {
            if (UiNodes.copy(currentUrl)) {
                toast("URL 已复制");
            } else {
                toast("复制失败，请检查剪贴板权限");
            }
        }
    }

    private void formatEditor() {
        String text = editor.getText();
        if (text == null || text.isBlank()) {
            return;
        }
        try {
            editor.setText(JsonUtil.pretty(text));
            hideInlineError();
        } catch (RuntimeException e) {
            showInlineError("JSON 格式错误：" + e.getMessage());
        }
    }

    private void clearEditor() {
        editor.clear();
        hideInlineError();
    }

    private void applyTemplate(String template) {
        editor.setText(template.stripTrailing());
        editor.positionCaret(0);
        hideInlineError();
        updateEditorStatus(updateLineNumbers());
    }

    private void showInlineError(String message) {
        inlineError.setText(message);
        UiNodes.setVisibleManaged(inlineError, true);
    }

    private void hideInlineError() {
        UiNodes.setVisibleManaged(inlineError, false);
    }

    private int updateLineNumbers() {
        String text = editor.getText() == null ? "" : editor.getText();
        int lines = 1;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '\n') {
                lines++;
            }
        }
        StringBuilder numbers = new StringBuilder();
        for (int i = 1; i <= lines; i++) {
            if (i > 1) {
                numbers.append('\n');
            }
            numbers.append(i);
        }
        lineNumbers.setText(numbers.toString());
        return lines;
    }

    private void updateEditorStatus(int lines) {
        QueryEndpoint endpoint = endpointCombo.getValue();
        if (endpoint != null && isGetEndpoint(endpoint)) {
            editorStatus.setText("GET 端点 · 无需请求体");
            UiNodes.toggleStyleClass(editorStatus, "editor-status-error", false);
            return;
        }
        String text = editor.getText() == null ? "" : editor.getText();
        if (text.isBlank()) {
            editorStatus.setText(lines + " 行 · JSON 为空");
            UiNodes.toggleStyleClass(editorStatus, "editor-status-error", false);
            return;
        }
        try {
            JsonUtil.parseObject(text);
            editorStatus.setText(lines + " 行 · JSON 合法");
            UiNodes.toggleStyleClass(editorStatus, "editor-status-error", false);
        } catch (RuntimeException _) {
            editorStatus.setText(lines + " 行 · JSON 有误");
            UiNodes.toggleStyleClass(editorStatus, "editor-status-error", true);
        }
    }

    private void openQueryLibrary() {
        var dialog = new QueryLibraryDialog(window(), context, this::applyDraft);
        Animations.animateDialog(dialog);
        dialog.showAndWait();
    }

    private void applyDraft(QueryDraft draft) {
        DataSourceConfig dataSource = context.findDataSource(draft.dataSourceId());
        if (dataSource == null) {
            toast("数据源不存在，无法回填");
            return;
        }
        context.selectDataSource(dataSource.getId());
        context.selectIndex(draft.index());
        boolean sameSource = dataSourceCombo.getValue() != null
                && Objects.equals(dataSourceCombo.getValue().getId(), dataSource.getId());
        if (!sameSource) {
            queryTask.cancel();
            showEmptyResponse();
            updatingDataSourceCombo = true;
            dataSourceCombo.setValue(dataSource);
            updatingDataSourceCombo = false;
            context.selectIndex(draft.index());
            loadIndices(dataSource);
        } else if (draft.index() != null && !draft.index().isBlank()) {
            if (!indexCombo.getItems().contains(draft.index())) {
                loadIndices(dataSource);
            } else {
                indexCombo.setValue(draft.index());
            }
        }
        if (draft.endpoint() != null) {
            endpointCombo.setValue(draft.endpoint());
        }
        editor.setText(draft.requestBody() == null ? "" : draft.requestBody());
        editor.positionCaret(0);
        hideInlineError();
        updateEditorStatus(updateLineNumbers());
    }

    private void favoriteCurrentQuery() {
        DataSourceConfig dataSource = dataSourceCombo.getValue();
        String index = indexCombo.getValue();
        QueryEndpoint endpoint = endpointCombo.getValue();
        if (dataSource == null || index == null || index.isBlank() || endpoint == null) {
            toast("请先选择数据源和索引");
            return;
        }
        boolean getEndpoint = isGetEndpoint(endpoint);
        String body = getEndpoint ? "" : (editor.getText() == null ? "" : editor.getText().trim());
        if (!getEndpoint && !body.isEmpty()) {
            try {
                JsonUtil.parseObject(body);
            } catch (RuntimeException _) {
                toast("当前 JSON 有误，无法收藏");
                return;
            }
        }
        String defaultName = index + " " + endpoint.getPath();
        UiNodes.promptText(window(), "收藏当前查询", "为当前查询命名", defaultName).ifPresent(name -> {
            try {
                context.historyStore().saveQuery(name, dataSource.getId(), index, endpoint, body, Instant.now());
                toast("已收藏：" + name.trim());
            } catch (RuntimeException e) {
                toast("收藏失败：" + Formatters.messageOf(e));
            }
        });
    }

    private void recordHistory(DataSourceConfig dataSource, String index, QueryEndpoint endpoint, String body,
                               int statusCode, long durationMs) {
        String dataSourceId = dataSource == null ? null : dataSource.getId();
        Instant executedAt = Instant.now();
        try {
            context.executor().execute(() -> {
                try {
                    context.historyStore().addHistory(dataSourceId, index, endpoint, body,
                            statusCode, durationMs, executedAt);
                } catch (RuntimeException _) {
                    // 历史写入失败不影响查询结果展示。
                }
            });
        } catch (RuntimeException _) {
            // 应用退出或执行器关闭时忽略历史写入。
        }
    }

    private void exportResponse() {
        QueryResponse response = currentResponse;
        if (response == null) {
            return;
        }
        JsonExporter.exportJson(window(), context.executor(), "导出当前响应", "elastic-panel-response.json",
                () -> {
                    String body = Formatters.text(response.body());
                    try {
                        return JsonUtil.pretty(body);
                    } catch (RuntimeException _) {
                        return body;
                    }
                },
                _ -> toast("响应已导出"),
                message -> toast("导出失败：" + message));
    }

    private TextArea findTargetArea() {
        if (activeResponseTab == ResponseTab.RAW) {
            return rawArea;
        }
        if (activeResponseTab == ResponseTab.FORMATTED) {
            setActiveTab(ResponseTab.PLAIN);
        }
        return plainArea;
    }

    private Window window() {
        return getScene() == null ? null : getScene().getWindow();
    }

    /**
     * Ctrl+K 聚焦当前页的主要输入区；GET 端点下编辑器被禁用，则聚焦数据源选择器。
     */
    public void focusSearch() {
        if (editor.isDisabled()) {
            dataSourceCombo.requestFocus();
        } else {
            editor.requestFocus();
        }
    }

    /**
     * 提取命中总数。ES 7 的 hits.total 可能是数字或 {value, relation}；
     * relation 为 gte 时表示下限，界面用“≥”提示，避免把 10,000 误认为精确总数。
     */
    private String extractHitTotal(String body) {
        try {
            JsonNode root = JsonUtil.parseObject(body);
            JsonNode hits = root.get("hits");
            if (hits == null) {
                return null;
            }
            JsonNode total = hits.get("total");
            if (total == null) {
                return null;
            }
            if (total.isNumber()) {
                return Formatters.formatCount(total.asLong());
            }
            if (total.isObject() && total.has("value")) {
                long value = total.get("value").asLong();
                String relation = total.has("relation") ? total.get("relation").asString("eq") : "eq";
                return ("gte".equals(relation) ? "≥ " : "") + Formatters.formatCount(value);
            }
            return null;
        } catch (RuntimeException _) {
            return null;
        }
    }

    private String reasonPhrase(int statusCode) {
        return switch (statusCode) {
            case 200 -> "OK";
            case 201 -> "Created";
            case 400 -> "Bad Request";
            case 401 -> "Unauthorized";
            case 403 -> "Forbidden";
            case 404 -> "Not Found";
            case 405 -> "Method Not Allowed";
            case 408 -> "Request Timeout";
            case 409 -> "Conflict";
            case 413 -> "Payload Too Large";
            case 429 -> "Too Many Requests";
            case 500 -> "Internal Server Error";
            case 502 -> "Bad Gateway";
            case 503 -> "Service Unavailable";
            case 504 -> "Gateway Timeout";
            default -> "HTTP " + statusCode;
        };
    }

    private void toast(String message) {
        if (getScene() != null && getScene().getWindow() != null) {
            Toast.show(getScene().getWindow(), message);
        }
    }
}
