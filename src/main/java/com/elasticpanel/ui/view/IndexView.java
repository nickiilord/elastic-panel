package com.elasticpanel.ui.view;

import com.elasticpanel.core.json.JsonUtil;
import com.elasticpanel.core.model.DataSourceConfig;
import com.elasticpanel.core.model.IndexInfo;
import com.elasticpanel.core.model.QueryEndpoint;
import com.elasticpanel.core.model.QueryResponse;
import com.elasticpanel.core.model.SearchHit;
import com.elasticpanel.core.model.SearchRequest;
import com.elasticpanel.core.model.SearchResult;
import com.elasticpanel.core.model.SortDirection;
import com.elasticpanel.core.model.TimeRange;
import com.elasticpanel.ui.component.DocumentRow;
import com.elasticpanel.ui.component.FilterBar;
import com.elasticpanel.ui.component.JsonViewer;
import com.elasticpanel.ui.component.Toast;
import com.elasticpanel.ui.support.Animations;
import com.elasticpanel.ui.support.AppContext;
import com.elasticpanel.ui.support.Formatters;
import com.elasticpanel.ui.support.Icons;
import com.elasticpanel.ui.support.JsonExporter;
import com.elasticpanel.ui.support.LatestTask;
import com.elasticpanel.ui.support.Page;
import com.elasticpanel.ui.support.UiNodes;
import javafx.collections.FXCollections;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.OverrunStyle;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.text.TextAlignment;
import javafx.stage.Window;
import javafx.util.StringConverter;
import tools.jackson.databind.JsonNode;

import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 索引浏览页：左侧选择索引，右侧按行展示 JSON 文档，支持筛选、展开、复制与分页。
 */
public final class IndexView extends BorderPane {

    private final AppContext context;
    private final LatestTask indicesTask;
    private final LatestTask searchTask;
    private final LatestTask mappingTask;

    private final ComboBox<DataSourceConfig> dataSourceCombo = new ComboBox<>();
    private final TextField indexSearchField = UiNodes.input("搜索索引…");
    private final VBox indexListBox = new VBox(4);
    private final Label indexCountLabel = UiNodes.label("", "muted");

    private final VBox dataPanel = new VBox(12);
    private final VBox browserBox = new VBox(12);
    private final StackPane placeholderBox = new StackPane();

    private final VBox dataHeader = new VBox(4);
    private final HBox dataHeaderTop = new HBox(8);
    private final Label dataHeaderMeta = UiNodes.label("", "muted");

    private final FilterBar filterBar = new FilterBar();
    private final ComboBox<String> sortFieldCombo = new ComboBox<>();
    private final ComboBox<SortDirection> sortDirectionCombo = new ComboBox<>();
    private final ComboBox<String> timeFieldCombo = new ComboBox<>();
    private final ComboBox<TimeRange> timeRangeCombo = new ComboBox<>();
    private final Button documentsTab = new Button("文档");
    private final Button mappingTab = new Button("Mapping");
    private final VBox documentsPane = new VBox(12);
    private final StackPane mappingArea = new StackPane();
    private final ScrollPane mappingScroll = new ScrollPane();
    private final HBox metaRow = new HBox(8);
    private final HBox paginationBox = new HBox(6);
    private final StackPane tableArea = new StackPane();
    private final VBox tableBox = new VBox();
    private final ScrollPane tableScroll = new ScrollPane(tableBox);

    private final ComboBox<Integer> pageSizeCombo = new ComboBox<>();
    private final Label resultMeta = UiNodes.label("", "result-meta");

    private final Set<String> expandedIds = new HashSet<>();
    private final LinkedHashSet<String> fieldNames = new LinkedHashSet<>();

    private List<IndexInfo> indices = List.of();
    private DataSourceConfig currentDataSource;
    private String currentIndex;
    private SearchResult currentResult;
    private int currentPage;
    private int pageSize = 20;
    private boolean updatingDataSourceCombo;
    private boolean updatingQueryOptions;
    private String currentMappingJson;
    private String mappingError = "";
    private boolean mappingLoading;

    public IndexView(AppContext context) {
        this.context = context;
        this.indicesTask = new LatestTask(context.executor());
        this.searchTask = new LatestTask(context.executor());
        this.mappingTask = new LatestTask(context.executor());
        getStyleClass().add("page");
        buildLayout();
        refresh();
    }

    /**
     * Ctrl+K 聚焦当前页的全字段搜索框。
     */
    public void focusSearch() {
        filterBar.focusKeyword();
    }

    /**
     * 页面显示时调用，重新加载当前数据源的索引列表。
     */
    public void refresh() {
        updatingDataSourceCombo = true;
        dataSourceCombo.setItems(FXCollections.observableArrayList(context.dataSources()));
        DataSourceConfig selected = context.selectedDataSource();
        dataSourceCombo.setValue(selected);
        updatingDataSourceCombo = false;

        if (selected == null) {
            indicesTask.cancel();
            searchTask.cancel();
            mappingTask.cancel();
            currentDataSource = null;
            currentIndex = null;
            indices = List.of();
            renderIndexList();
            showPlaceholder("database", "还没有数据源",
                    "先在“数据源”页面添加一个 Elasticsearch 连接，再回来浏览索引。",
                    "去添加数据源", () -> context.navigate(Page.DATASOURCES));
            return;
        }
        loadIndices(selected);
    }

    private void buildLayout() {
        dataSourceCombo.setPromptText("选择数据源");
        dataSourceCombo.setPrefWidth(260);
        dataSourceCombo.setMaxWidth(260);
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
            if (currentDataSource != null && Objects.equals(currentDataSource.getId(), selected.getId())) {
                return;
            }
            context.selectDataSource(selected.getId());
            context.selectIndex(null);
            loadIndices(selected);
        });
        Button refreshIndicesButton = UiNodes.iconButton("refresh", "刷新索引列表");
        refreshIndicesButton.setOnAction(_ -> {
            if (currentDataSource != null) {
                loadIndices(currentDataSource);
            } else {
                refresh();
            }
        });
        HBox topBar = new HBox(10,
                UiNodes.label("索引浏览", "page-title", "compact-title"),
                dataSourceCombo,
                refreshIndicesButton,
                UiNodes.spacer(),
                indexCountLabel);
        topBar.getStyleClass().add("index-top-bar");
        topBar.setAlignment(Pos.CENTER_LEFT);

        indexSearchField.setPrefWidth(240);
        indexSearchField.textProperty().addListener((_, _, _) -> renderIndexList());
        indexListBox.setFillWidth(true);
        ScrollPane indexScroll = new ScrollPane(indexListBox);
        indexScroll.setFitToWidth(true);
        indexScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        indexScroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        indexScroll.setMinHeight(180);
        indexScroll.setMaxHeight(Double.MAX_VALUE);
        VBox.setVgrow(indexScroll, Priority.ALWAYS);
        VBox indexSidebar = new VBox(10, indexSearchField, indexScroll);
        indexSidebar.getStyleClass().add("index-sidebar");
        indexSidebar.setMaxHeight(Double.MAX_VALUE);

        dataHeader.getChildren().addAll(dataHeaderTop, dataHeaderMeta);
        dataHeaderTop.setAlignment(Pos.CENTER_LEFT);

        filterBar.setOnChange(() -> loadDocuments(0));
        filterBar.setOnClear(this::resetSortAndTime);

        sortFieldCombo.setEditable(true);
        sortFieldCombo.getStyleClass().add("field-combo");
        sortFieldCombo.setPromptText("排序字段");
        sortFieldCombo.setPrefWidth(150);
        sortFieldCombo.setMinWidth(150);
        sortFieldCombo.setMaxWidth(150);
        sortFieldCombo.setItems(FXCollections.observableArrayList());
        sortFieldCombo.setOnAction(_ -> {
            if (!updatingQueryOptions) {
                loadDocuments(0);
            }
        });
        sortDirectionCombo.setItems(FXCollections.observableArrayList(SortDirection.values()));
        sortDirectionCombo.setValue(SortDirection.ASC);
        UiNodes.configureEnumCombo(sortDirectionCombo, SortDirection::getLabel);
        sortDirectionCombo.setPrefWidth(80);
        sortDirectionCombo.setMinWidth(80);
        sortDirectionCombo.setMaxWidth(80);
        sortDirectionCombo.valueProperty().addListener((_, _, _) -> {
            if (!updatingQueryOptions) {
                loadDocuments(0);
            }
        });
        timeFieldCombo.setEditable(true);
        timeFieldCombo.getStyleClass().add("field-combo");
        timeFieldCombo.setPromptText("时间字段");
        timeFieldCombo.setPrefWidth(140);
        timeFieldCombo.setMinWidth(140);
        timeFieldCombo.setMaxWidth(140);
        timeFieldCombo.setItems(FXCollections.observableArrayList());
        timeFieldCombo.setOnAction(_ -> {
            if (!updatingQueryOptions) {
                loadDocuments(0);
            }
        });
        timeRangeCombo.setItems(FXCollections.observableArrayList(TimeRange.values()));
        timeRangeCombo.setValue(TimeRange.ALL);
        UiNodes.configureEnumCombo(timeRangeCombo, TimeRange::getLabel);
        timeRangeCombo.setPrefWidth(110);
        timeRangeCombo.setMinWidth(110);
        timeRangeCombo.setMaxWidth(110);
        timeRangeCombo.valueProperty().addListener((_, _, _) -> {
            if (!updatingQueryOptions) {
                loadDocuments(0);
            }
        });
        Label sortLabel = UiNodes.label("排序", "muted");
        sortLabel.setMinWidth(Region.USE_PREF_SIZE);
        Label timeLabel = UiNodes.label("时间", "muted");
        timeLabel.setMinWidth(Region.USE_PREF_SIZE);
        HBox queryOptionsRow = new HBox(8,
                sortLabel,
                sortFieldCombo,
                sortDirectionCombo,
                timeLabel,
                timeFieldCombo,
                timeRangeCombo);
        queryOptionsRow.getStyleClass().add("filter-row");
        queryOptionsRow.setAlignment(Pos.CENTER_LEFT);
        filterBar.addRow(queryOptionsRow);

        resultMeta.setMinWidth(0);
        resultMeta.setMaxWidth(Double.MAX_VALUE);
        resultMeta.setTextOverrun(OverrunStyle.ELLIPSIS);
        HBox.setHgrow(resultMeta, Priority.ALWAYS);
        pageSizeCombo.setItems(FXCollections.observableArrayList(20, 50, 100));
        pageSizeCombo.setValue(20);
        pageSizeCombo.setPrefWidth(100);
        pageSizeCombo.setMaxWidth(100);
        pageSizeCombo.setConverter(new StringConverter<>() {
            @Override
            public String toString(Integer value) {
                return value == null ? "" : value + " 条/页";
            }

            @Override
            public Integer fromString(String text) {
                return null;
            }
        });
        pageSizeCombo.valueProperty().addListener((_, _, value) -> {
            if (value == null) {
                return;
            }
            pageSize = value;
            loadDocuments(0);
        });
        metaRow.setAlignment(Pos.CENTER_LEFT);
        metaRow.getChildren().addAll(resultMeta, pageSizeCombo);
        paginationBox.setAlignment(Pos.CENTER_LEFT);

        tableBox.setSpacing(0);
        tableBox.setFillWidth(true);
        tableBox.setMinWidth(0);
        tableScroll.setFitToWidth(true);
        tableScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        tableScroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        tableScroll.setMinHeight(160);
        tableScroll.setMinWidth(0);
        tableScroll.setMaxHeight(Double.MAX_VALUE);
        tableBox.setMaxHeight(Double.MAX_VALUE);
        tableArea.setMinHeight(160);
        tableArea.setMinWidth(0);
        tableArea.setMaxHeight(Double.MAX_VALUE);
        tableArea.getChildren().add(tableScroll);
        VBox.setVgrow(tableArea, Priority.ALWAYS);

        documentsPane.getChildren().addAll(filterBar, metaRow, tableArea, paginationBox);
        documentsPane.setFillWidth(true);
        documentsPane.setMinWidth(0);
        documentsPane.setMaxHeight(Double.MAX_VALUE);
        VBox.setVgrow(tableArea, Priority.ALWAYS);

        mappingScroll.setFitToWidth(true);
        mappingScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        mappingScroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        mappingScroll.setMinHeight(160);
        mappingScroll.setMaxHeight(Double.MAX_VALUE);
        mappingScroll.getStyleClass().add("mapping-scroll");
        mappingArea.getStyleClass().add("mapping-area");
        mappingArea.setMinHeight(160);
        mappingArea.setMinWidth(0);
        mappingArea.setMaxHeight(Double.MAX_VALUE);
        mappingArea.getChildren().add(mappingScroll);
        VBox.setVgrow(mappingArea, Priority.ALWAYS);

        documentsTab.getStyleClass().addAll("tab-button", "tab-button-active");
        mappingTab.getStyleClass().add("tab-button");
        documentsTab.setOnAction(_ -> showDocumentsTab());
        mappingTab.setOnAction(_ -> showMappingTab());
        HBox dataTabs = new HBox(4, documentsTab, mappingTab);
        dataTabs.setAlignment(Pos.CENTER_LEFT);

        browserBox.setFillWidth(true);
        browserBox.setMinWidth(0);
        browserBox.setMaxHeight(Double.MAX_VALUE);
        browserBox.getChildren().addAll(dataHeader, dataTabs, documentsPane, mappingArea);
        VBox.setVgrow(documentsPane, Priority.ALWAYS);
        VBox.setVgrow(mappingArea, Priority.ALWAYS);

        placeholderBox.setAlignment(Pos.CENTER);
        placeholderBox.setMinHeight(260);
        placeholderBox.setMaxHeight(Double.MAX_VALUE);
        VBox.setVgrow(placeholderBox, Priority.ALWAYS);

        dataPanel.getStyleClass().add("data-panel");
        dataPanel.setFillWidth(true);
        dataPanel.setMinWidth(0);
        dataPanel.setMaxHeight(Double.MAX_VALUE);
        dataPanel.getChildren().addAll(browserBox, placeholderBox);
        VBox.setVgrow(browserBox, Priority.ALWAYS);
        VBox.setVgrow(placeholderBox, Priority.ALWAYS);

        SplitPane split = new SplitPane(indexSidebar, dataPanel);
        split.getStyleClass().add("index-split");
        split.setDividerPositions(0.27);
        SplitPane.setResizableWithParent(indexSidebar, false);
        split.setMinWidth(0);
        split.setMaxHeight(Double.MAX_VALUE);
        VBox.setVgrow(split, Priority.ALWAYS);

        VBox rootBox = new VBox(12, topBar, split);
        rootBox.setFillWidth(true);
        rootBox.setMinWidth(0);
        rootBox.setMaxHeight(Double.MAX_VALUE);
        VBox.setVgrow(split, Priority.ALWAYS);
        setCenter(rootBox);

        showDocumentsTab();
        showPlaceholder("database", "请选择数据源", "从上方选择一个数据源，然后点击左侧索引查看文档。", null, null);
    }

    private void loadIndices(DataSourceConfig dataSource) {
        boolean sameSource = currentDataSource != null
                && Objects.equals(currentDataSource.getId(), dataSource.getId());
        List<IndexInfo> previousIndices = sameSource ? indices : List.of();
        String previousIndex = sameSource ? currentIndex : null;
        currentDataSource = dataSource;
        context.selectDataSource(dataSource.getId());
        if (!sameSource) {
            searchTask.cancel();
            mappingTask.cancel();
            currentIndex = null;
            indices = List.of();
            renderIndexList();
            showPlaceholderLoading("正在加载索引…");
        } else if (indices.isEmpty()) {
            showPlaceholderLoading("正在加载索引…");
        }

        indicesTask.run(
                () -> context.client().listIndices(dataSource),
                result -> {
                    indices = result == null ? List.of() : result;
                    renderIndexList();
                    if (indices.isEmpty()) {
                        showPlaceholder("database", "没有索引", "该数据源下暂时没有可浏览的索引。", "刷新",
                                () -> loadIndices(dataSource));
                        return;
                    }
                    String wanted = context.selectedIndex();
                    String chosen = indices.stream().anyMatch(info -> info.name().equals(wanted))
                            ? wanted : indices.getFirst().name();
                    selectIndex(chosen);
                },
                error -> {
                    String message = Formatters.errorMessage(error);
                    if (!previousIndices.isEmpty()) {
                        // 刷新失败时保留上次成功加载的索引与当前文档，避免用户失去可用内容。
                        indices = previousIndices;
                        currentIndex = previousIndex;
                        renderIndexList();
                        if (currentIndex != null) {
                            showBrowser();
                            renderHeader();
                        } else {
                            showPlaceholder("alert", "加载索引失败", message, "重试", () -> loadIndices(dataSource));
                        }
                        toast("刷新索引失败，继续显示上次结果：" + Formatters.truncate(message, 80));
                    } else {
                        showPlaceholder("alert", "加载索引失败", message, "重试", () -> loadIndices(dataSource));
                        toast("加载索引失败：" + Formatters.truncate(message, 80));
                    }
                });
    }

    private void selectIndex(String index) {
        currentIndex = index;
        context.selectIndex(index);
        expandedIds.clear();
        fieldNames.clear();
        filterBar.reset();
        filterBar.setFields(fieldNames);
        resetQueryOptions();
        currentMappingJson = null;
        mappingError = "";
        mappingLoading = false;
        mappingScroll.setContent(null);
        showDocumentsTab();
        // 切换索引时先清空上一个索引的结果，避免新标题下短暂显示旧表格与旧统计。
        currentResult = null;
        tableBox.getChildren().clear();
        tableScroll.setVvalue(0);
        resultMeta.setText("");
        paginationBox.getChildren().clear();
        renderIndexList();
        showBrowser();
        renderHeader();
        loadMapping();
        loadDocuments(0);
    }

    private void loadMapping() {
        if (currentDataSource == null || currentIndex == null) {
            return;
        }
        DataSourceConfig dataSource = currentDataSource;
        String index = currentIndex;
        mappingLoading = true;
        mappingError = "";
        currentMappingJson = null;
        renderMapping();
        mappingTask.run(() -> {
            QueryResponse response = context.client().executeQuery(dataSource, index, QueryEndpoint.MAPPING, "");
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                return null;
            }
            try {
                JsonNode root = JsonUtil.parseObject(response.body());
                Set<String> names = new LinkedHashSet<>();
                Set<String> dateFields = new LinkedHashSet<>();
                for (Map.Entry<String, JsonNode> entry : root.properties()) {
                    JsonNode mappings = entry.getValue().get("mappings");
                    if (mappings != null) {
                        collectFields(mappings.get("properties"), "", names, dateFields);
                    }
                }
                return new MappingData(names, dateFields, response.body());
            } catch (RuntimeException _) {
                // 映射解析失败不影响数据浏览，字段下拉仍允许手动输入。
                return null;
            }
        }, data -> {
            mappingLoading = false;
            if (data == null) {
                mappingError = "Mapping 请求失败";
                renderMapping();
                return;
            }
            fieldNames.clear();
            fieldNames.addAll(data.fields());
            filterBar.setFields(fieldNames);
            sortFieldCombo.setItems(FXCollections.observableArrayList(fieldNames));
            timeFieldCombo.setItems(FXCollections.observableArrayList(data.dateFields()));
            String currentTimeField = currentTimeField();
            String chosenTimeField = data.dateFields().contains("@timestamp")
                    ? "@timestamp"
                    : data.dateFields().isEmpty() ? null : data.dateFields().iterator().next();
            if (currentTimeField.isEmpty() || !data.dateFields().contains(currentTimeField)) {
                updatingQueryOptions = true;
                timeFieldCombo.setValue(chosenTimeField);
                timeFieldCombo.getEditor().setText(chosenTimeField == null ? "" : chosenTimeField);
                updatingQueryOptions = false;
            }
            currentMappingJson = data.body();
            mappingError = "";
            renderMapping();
        }, error -> {
            mappingLoading = false;
            mappingError = Formatters.errorMessage(error);
            renderMapping();
        });
    }

    private record MappingData(Set<String> fields, Set<String> dateFields, String body) {
    }

    /**
     * 递归收集 mapping 中的字段名，嵌套字段用点号连接。
     */
    private void collectFields(JsonNode properties, String prefix, Set<String> output, Set<String> dateFields) {
        if (properties == null || !properties.isObject()) {
            return;
        }
        for (Map.Entry<String, JsonNode> entry : properties.properties()) {
            String name = prefix.isEmpty() ? entry.getKey() : prefix + "." + entry.getKey();
            output.add(name);
            JsonNode child = entry.getValue();
            if (child != null) {
                if (child.has("type") && "date".equals(child.get("type").asString(""))) {
                    dateFields.add(name);
                }
                if (child.has("properties")) {
                    collectFields(child.get("properties"), name, output, dateFields);
                }
            }
        }
    }

    private void loadDocuments(int page) {
        if (currentDataSource == null || currentIndex == null) {
            searchTask.cancel();
            return;
        }
        currentPage = Math.max(0, page);
        DataSourceConfig dataSource = currentDataSource;
        String index = currentIndex;
        String keyword = filterBar.keyword();
        String sortField = currentSortField();
        SortDirection direction = sortDirectionCombo.getValue() == null
                ? SortDirection.ASC : sortDirectionCombo.getValue();
        TimeRange timeRange = timeRangeCombo.getValue() == null
                ? TimeRange.ALL : timeRangeCombo.getValue();
        String timeField = currentTimeField();
        if (timeRange.isActive() && timeField.isEmpty()) {
            toast("请填写时间字段");
            updatingQueryOptions = true;
            timeRangeCombo.setValue(TimeRange.ALL);
            updatingQueryOptions = false;
            loadDocuments(0);
            return;
        }
        SearchRequest request = new SearchRequest(index, keyword.isEmpty() ? null : keyword,
                filterBar.filters(), currentPage, pageSize,
                sortField.isEmpty() ? null : sortField, direction == SortDirection.DESC,
                timeField.isEmpty() ? null : timeField, timeRange);
        showLoadingOverlay(true);

        searchTask.run(
                () -> context.client().search(dataSource, request),
                result -> {
                    showLoadingOverlay(false);
                    long total = result.total();
                    int lastPage = (int) Math.max(0, Math.ceil(total / (double) pageSize) - 1);
                    if (currentPage > lastPage) {
                        // 文档被删除或索引重建后，原页码可能越界；回到最后一个有效页重新查询。
                        loadDocuments(lastPage);
                        return;
                    }
                    currentResult = result;
                    renderTable();
                    renderMeta();
                    tableScroll.setVvalue(0);
                    Animations.animateFade(tableBox);
                },
                error -> {
                    showLoadingOverlay(false);
                    currentResult = null;
                    String message = Formatters.errorMessage(error);
                    showTableError(message);
                    toast("查询失败：" + Formatters.truncate(message, 80));
                });
    }

    private void renderIndexList() {
        indexListBox.getChildren().clear();
        indexCountLabel.setText(indices.isEmpty() ? "" : "共 " + indices.size() + " 个索引");
        if (indices.isEmpty()) {
            indexListBox.getChildren().add(UiNodes.label("暂无索引", "muted"));
            return;
        }
        String query = indexSearchField.getText() == null
                ? "" : indexSearchField.getText().trim().toLowerCase(Locale.ROOT);
        List<IndexInfo> visible = indices.stream()
                .filter(info -> query.isEmpty() || info.name().toLowerCase(Locale.ROOT).contains(query))
                .toList();
        if (visible.isEmpty()) {
            indexListBox.getChildren().add(UiNodes.label("没有匹配的索引", "muted"));
            return;
        }
        for (IndexInfo info : visible) {
            HBox item = new HBox(8);
            item.getStyleClass().add("index-item");
            item.setAlignment(Pos.CENTER_LEFT);
            item.setMaxWidth(Double.MAX_VALUE);
            item.setMinWidth(0);
            UiNodes.toggleStyleClass(item, "index-item-active", info.name().equals(currentIndex));
            Region dot = UiNodes.statusDot(healthDotClass(info.health()));
            Label name = UiNodes.label(info.name(), "index-name");
            name.setMaxWidth(Double.MAX_VALUE);
            name.setMinWidth(0);
            name.setTextOverrun(OverrunStyle.ELLIPSIS);
            Label meta = UiNodes.label(Formatters.formatCount(info.docsCount()) + " 条 · " + info.storeSize(), "index-meta");
            VBox textBox = new VBox(2, name, meta);
            textBox.setMinWidth(0);
            HBox.setHgrow(textBox, Priority.ALWAYS);
            item.getChildren().addAll(dot, textBox);
            item.setOnMouseClicked(_ -> {
                if (!info.name().equals(currentIndex)) {
                    selectIndex(info.name());
                }
            });
            indexListBox.getChildren().add(item);
        }
    }

    private void renderHeader() {
        dataHeaderTop.getChildren().clear();
        if (currentIndex == null) {
            dataHeaderMeta.setText("");
            return;
        }
        IndexInfo info = findIndex(currentIndex);
        Label title = UiNodes.label(currentIndex, "data-title");
        title.setMaxWidth(Double.MAX_VALUE);
        title.setMinWidth(0);
        title.setTextOverrun(OverrunStyle.ELLIPSIS);
        HBox.setHgrow(title, Priority.ALWAYS);
        dataHeaderTop.getChildren().add(title);
        if (info != null) {
            Label healthBadge = UiNodes.badge(healthLabel(info.health()), healthBadgeClass(info.health()));
            healthBadge.setMinWidth(Region.USE_PREF_SIZE);
            Label statusBadge = UiNodes.badge(statusLabel(info.status()), "badge-gray");
            statusBadge.setMinWidth(Region.USE_PREF_SIZE);
            dataHeaderTop.getChildren().addAll(healthBadge, statusBadge);
        }
        Button refreshButton = UiNodes.button("刷新数据", "refresh", "btn-sm");
        refreshButton.setMinWidth(Region.USE_PREF_SIZE);
        refreshButton.setOnAction(_ -> loadDocuments(currentPage));
        Button exportButton = UiNodes.button("导出 JSON", "download", "btn-sm");
        exportButton.setMinWidth(Region.USE_PREF_SIZE);
        exportButton.setOnAction(_ -> exportCurrentPage());
        Button queryButton = UiNodes.button("查询控制台", "terminal", "btn-sm");
        queryButton.setMinWidth(Region.USE_PREF_SIZE);
        queryButton.setOnAction(_ -> {
            if (currentDataSource != null) {
                context.openQuery(currentDataSource.getId(), currentIndex);
            }
        });
        dataHeaderTop.getChildren().addAll(exportButton, refreshButton, queryButton);
        dataHeaderMeta.setText(info == null ? ""
                : Formatters.formatCount(info.docsCount()) + " 条文档 · " + info.storeSize());
    }

    private void renderTable() {
        tableBox.getChildren().clear();
        tableBox.getChildren().add(buildTableHeader());
        if (currentResult == null || currentResult.hits().isEmpty()) {
            tableBox.getChildren().add(buildEmptyState("search", "没有匹配的文档",
                    "调整关键词或筛选条件后重试。", null, null));
            return;
        }
        int offset = currentPage * pageSize;
        List<SearchHit> hits = currentResult.hits();
        for (int i = 0; i < hits.size(); i++) {
            SearchHit hit = hits.get(i);
            String key = hit.index() + "|" + hit.id();
            boolean expanded = expandedIds.contains(key);
            DocumentRow row = new DocumentRow(hit, offset + i + 1, expanded, this::toast);
            row.setOnExpandedChange(expandedNow -> {
                if (expandedNow) {
                    expandedIds.add(key);
                } else {
                    expandedIds.remove(key);
                }
                // 只切换当前行的详情节点，其他已展开行不会重建或重复播放动画。
                double scrollPosition = tableScroll.getVvalue();
                Platform.runLater(() -> tableScroll.setVvalue(scrollPosition));
            });
            tableBox.getChildren().add(row);
        }
    }

    private HBox buildTableHeader() {
        HBox header = new HBox(10);
        header.getStyleClass().add("table-header");
        header.setAlignment(Pos.CENTER_LEFT);
        header.setMinWidth(0);
        Region expandSpacer = new Region();
        expandSpacer.setMinWidth(26);
        expandSpacer.setPrefWidth(26);
        expandSpacer.setMaxWidth(26);
        Label number = UiNodes.label("#");
        fixedWidth(number, 36);
        number.setAlignment(Pos.CENTER_RIGHT);
        Label id = UiNodes.label("_id");
        fixedWidth(id, 150);
        Label json = UiNodes.label("_source JSON（单行）");
        json.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(json, Priority.ALWAYS);
        Label actions = UiNodes.label("操作");
        fixedWidth(actions, 112);
        actions.setAlignment(Pos.CENTER_RIGHT);
        header.getChildren().addAll(expandSpacer, number, id, json, actions);
        return header;
    }

    private void renderMeta() {
        if (currentResult == null) {
            return;
        }
        long total = currentResult.total();
        long from = total == 0 ? 0 : (long) currentPage * pageSize + 1;
        long to = Math.min(total, (long) (currentPage + 1) * pageSize);
        StringBuilder text = new StringBuilder("共 ").append(Formatters.formatCount(total))
                .append(" 条 · 第 ").append(Formatters.formatCount(from)).append("–").append(Formatters.formatCount(to))
                .append(" 条 · 耗时 ").append(Formatters.formatDuration(currentResult.tookMs()));
        if (currentResult.timedOut()) {
            text.append(" · 查询超时");
        }
        if (total > 10000) {
            text.append(" · 最多浏览前 10,000 条");
        }
        resultMeta.setText(text.toString());
        resultMeta.setTooltip(new Tooltip(text.toString()));
        renderPagination(total);
    }

    private void renderPagination(long total) {
        paginationBox.getChildren().clear();
        int totalPages = (int) Math.max(1, Math.ceil(total / (double) pageSize));
        int cappedPages = (int) Math.max(1, Math.ceil(Math.min(total, 10000) / (double) pageSize));
        int pages = Math.min(totalPages, cappedPages);

        Button previous = new Button();
        previous.setGraphic(Icons.icon("chevron-left", 14, "#475569"));
        previous.getStyleClass().add("page-button");
        previous.setDisable(currentPage <= 0);
        previous.setOnAction(_ -> loadDocuments(currentPage - 1));
        paginationBox.getChildren().add(previous);

        int start = Math.max(0, currentPage - 2);
        int end = Math.min(pages - 1, start + 4);
        start = Math.max(0, end - 4);
        for (int page = start; page <= end; page++) {
            Button pageButton = new Button(String.valueOf(page + 1));
            pageButton.getStyleClass().add("page-button");
            UiNodes.toggleStyleClass(pageButton, "page-button-active", page == currentPage);
            int target = page;
            pageButton.setOnAction(_ -> loadDocuments(target));
            paginationBox.getChildren().add(pageButton);
        }

        Button next = new Button();
        next.setGraphic(Icons.icon("chevron-right", 14, "#475569"));
        next.getStyleClass().add("page-button");
        next.setDisable(currentPage >= pages - 1);
        next.setOnAction(_ -> loadDocuments(currentPage + 1));
        paginationBox.getChildren().add(next);
    }

    private void resetQueryOptions() {
        updatingQueryOptions = true;
        sortFieldCombo.setItems(FXCollections.observableArrayList());
        sortFieldCombo.setValue(null);
        sortFieldCombo.getEditor().clear();
        sortDirectionCombo.setValue(SortDirection.ASC);
        timeFieldCombo.setItems(FXCollections.observableArrayList());
        timeFieldCombo.setValue(null);
        timeFieldCombo.getEditor().clear();
        timeRangeCombo.setValue(TimeRange.ALL);
        updatingQueryOptions = false;
    }

    private void resetSortAndTime() {
        updatingQueryOptions = true;
        sortFieldCombo.setValue(null);
        sortFieldCombo.getEditor().clear();
        sortDirectionCombo.setValue(SortDirection.ASC);
        timeRangeCombo.setValue(TimeRange.ALL);
        updatingQueryOptions = false;
    }

    private String currentSortField() {
        if (sortFieldCombo.isEditable()) {
            String typed = sortFieldCombo.getEditor().getText();
            if (typed != null && !typed.isBlank()) {
                return typed.trim();
            }
        }
        String value = sortFieldCombo.getValue();
        return value == null ? "" : value.trim();
    }

    private String currentTimeField() {
        if (timeFieldCombo.isEditable()) {
            String typed = timeFieldCombo.getEditor().getText();
            if (typed != null && !typed.isBlank()) {
                return typed.trim();
            }
        }
        String value = timeFieldCombo.getValue();
        return value == null ? "" : value.trim();
    }

    private void showDocumentsTab() {
        UiNodes.setVisibleManaged(documentsPane, true);
        UiNodes.setVisibleManaged(mappingArea, false);
        UiNodes.toggleStyleClass(documentsTab, "tab-button-active", true);
        UiNodes.toggleStyleClass(mappingTab, "tab-button-active", false);
    }

    private void showMappingTab() {
        UiNodes.setVisibleManaged(documentsPane, false);
        UiNodes.setVisibleManaged(mappingArea, true);
        UiNodes.toggleStyleClass(documentsTab, "tab-button-active", false);
        UiNodes.toggleStyleClass(mappingTab, "tab-button-active", true);
        renderMapping();
    }

    private void renderMapping() {
        if (mappingLoading) {
            mappingScroll.setContent(buildMappingPlaceholder("正在加载 Mapping…", ""));
            return;
        }
        if (currentMappingJson != null && !currentMappingJson.isBlank()) {
            mappingScroll.setContent(new JsonViewer(currentMappingJson, this::toast));
            return;
        }
        String title = mappingError.isBlank() ? "暂无 Mapping" : "Mapping 加载失败";
        String text = mappingError.isBlank() ? "选择索引后会自动加载 Mapping。" : mappingError;
        mappingScroll.setContent(buildMappingPlaceholder(title, text));
    }

    private VBox buildMappingPlaceholder(String title, String text) {
        VBox box = new VBox(10);
        box.getStyleClass().add("empty-state");
        box.setAlignment(Pos.CENTER);
        box.setMaxWidth(520);
        Label titleLabel = UiNodes.label(title, "empty-title");
        Label textLabel = UiNodes.label(text, "empty-text");
        textLabel.setMaxWidth(460);
        textLabel.setWrapText(true);
        textLabel.setTextAlignment(TextAlignment.CENTER);
        box.getChildren().addAll(Icons.icon("layers", 38, "#94A3B8"), titleLabel);
        if (!text.isBlank()) {
            box.getChildren().add(textLabel);
        }
        return box;
    }

    private void exportCurrentPage() {
        SearchResult result = currentResult;
        if (result == null || result.hits().isEmpty()) {
            toast("当前页没有可导出的文档");
            return;
        }
        String safeIndex = currentIndex == null
                ? "documents" : currentIndex.replaceAll("[^a-zA-Z0-9._-]", "_");
        int page = currentPage;
        JsonExporter.exportJson(window(), context.executor(), "导出当前页文档",
                "elastic-panel-" + safeIndex + "-page-" + (page + 1) + ".json",
                () -> {
                    var array = JsonUtil.mapper().createArrayNode();
                    for (SearchHit hit : result.hits()) {
                        var item = array.addObject();
                        item.put("_index", hit.index());
                        item.put("_id", hit.id());
                        item.set("_source", hit.source());
                    }
                    return JsonUtil.pretty(array);
                },
                _ -> toast("已导出当前页文档"),
                message -> toast("导出失败：" + message));
    }

    private Window window() {
        return getScene() == null ? null : getScene().getWindow();
    }

    private void showLoadingOverlay(boolean show) {
        tableArea.getChildren().removeIf(node -> node.getStyleClass().contains("loading-overlay"));
        if (!show) {
            return;
        }
        ProgressIndicator indicator = new ProgressIndicator();
        indicator.setPrefSize(28, 28);
        VBox overlay = new VBox(8, indicator, UiNodes.label("正在查询…", "muted"));
        overlay.getStyleClass().add("loading-overlay");
        overlay.setAlignment(Pos.CENTER);
        overlay.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
        tableArea.getChildren().add(overlay);
        Animations.animateFade(overlay);
    }

    private void showTableError(String message) {
        tableBox.getChildren().setAll(buildTableHeader(),
                buildEmptyState("alert", "查询失败", message, "重试", () -> loadDocuments(currentPage)));
        resultMeta.setText("查询失败");
        paginationBox.getChildren().clear();
    }

    private void showBrowser() {
        UiNodes.setVisibleManaged(browserBox, true);
        UiNodes.setVisibleManaged(placeholderBox, false);
    }

    private void showPlaceholder(String iconName, String title, String text, String actionText, Runnable action) {
        UiNodes.setVisibleManaged(browserBox, false);
        UiNodes.setVisibleManaged(placeholderBox, true);
        placeholderBox.setAlignment(Pos.CENTER);
        placeholderBox.getChildren().setAll(buildEmptyState(iconName, title, text, actionText, action));
        Animations.animateFade(placeholderBox);
    }

    private void showPlaceholderLoading(String text) {
        UiNodes.setVisibleManaged(browserBox, false);
        UiNodes.setVisibleManaged(placeholderBox, true);
        placeholderBox.setAlignment(Pos.CENTER);
        ProgressIndicator indicator = new ProgressIndicator();
        indicator.setPrefSize(32, 32);
        VBox box = new VBox(10, indicator, UiNodes.label(text, "muted"));
        box.setAlignment(Pos.CENTER);
        placeholderBox.getChildren().setAll(box);
        Animations.animateFade(placeholderBox);
    }

    private VBox buildEmptyState(String iconName, String title, String text, String actionText, Runnable action) {
        VBox box = new VBox(10);
        box.getStyleClass().add("empty-state");
        box.setAlignment(Pos.CENTER);
        box.setMaxWidth(520);
        Label titleLabel = UiNodes.label(title, "empty-title");
        Label textLabel = UiNodes.label(text, "empty-text");
        textLabel.setMaxWidth(460);
        textLabel.setTextAlignment(TextAlignment.CENTER);
        box.getChildren().addAll(Icons.icon(iconName, 38, "#94A3B8"), titleLabel, textLabel);
        if (actionText != null && action != null) {
            Button actionButton = UiNodes.button(actionText, null, "btn-primary", "btn-sm");
            actionButton.setOnAction(_ -> action.run());
            box.getChildren().add(actionButton);
        }
        return box;
    }

    private IndexInfo findIndex(String name) {
        for (IndexInfo info : indices) {
            if (info.name().equals(name)) {
                return info;
            }
        }
        return null;
    }

    private void fixedWidth(Region region, double width) {
        region.setMinWidth(width);
        region.setPrefWidth(width);
        region.setMaxWidth(width);
    }

    private String healthDotClass(String health) {
        if (health == null) {
            return "status-health-gray";
        }
        return switch (health.toLowerCase(Locale.ROOT)) {
            case "green" -> "status-health-green";
            case "yellow" -> "status-health-yellow";
            case "red" -> "status-health-red";
            default -> "status-health-gray";
        };
    }

    private String healthLabel(String health) {
        return health == null || health.isBlank() ? "未知" : health;
    }

    private String statusLabel(String status) {
        return status == null || status.isBlank() ? "未知" : status;
    }

    private String healthBadgeClass(String health) {
        if (health == null) {
            return "badge-gray";
        }
        return switch (health.toLowerCase(Locale.ROOT)) {
            case "green" -> "badge-green";
            case "yellow" -> "badge-amber";
            case "red" -> "badge-red";
            default -> "badge-gray";
        };
    }

    private void toast(String message) {
        if (getScene() != null && getScene().getWindow() != null) {
            Toast.show(getScene().getWindow(), message);
        }
    }
}
