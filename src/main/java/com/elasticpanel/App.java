package com.elasticpanel;

import com.elasticpanel.core.store.DataSourceStore;
import com.elasticpanel.ui.dialog.AboutDialog;
import com.elasticpanel.ui.support.Animations;
import com.elasticpanel.ui.support.AppContext;
import com.elasticpanel.ui.support.Icons;
import com.elasticpanel.ui.support.Page;
import com.elasticpanel.ui.support.UiNodes;
import com.elasticpanel.ui.view.DataSourceView;
import com.elasticpanel.ui.view.IndexView;
import com.elasticpanel.ui.view.QueryView;
import javafx.application.Application;
import javafx.geometry.Pos;
import javafx.geometry.Rectangle2D;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.image.Image;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Screen;
import javafx.stage.Stage;

import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;

/**
 * elastic-panel 主窗口：左侧导航与右侧内容区。
 */
public class App extends Application {

    private final Map<Page, Button> navButtons = new EnumMap<>(Page.class);

    private AppContext context;
    private StackPane content;
    private DataSourceView dataSourceView;
    private IndexView indexView;
    private QueryView queryView;
    private Page currentPage;
    private VBox sidebar;
    private HBox brandRow;
    private VBox brandTextBox;
    private Label navSectionLabel;
    private HBox collapseRow;
    private Button collapseButton;
    private Region sidebarDivider;
    private VBox sidebarFooter;
    private boolean sidebarCollapsed;

    @Override
    public void start(Stage stage) {
        UiNodes.loadFonts();
        context = new AppContext(DataSourceStore.defaultStore());
        context.setNavigator(this::showPage);
        String loadError = null;
        try {
            context.load();
        } catch (RuntimeException e) {
            loadError = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            context.markLoadFailed(loadError);
        }

        BorderPane root = new BorderPane();
        root.setLeft(buildSidebar());
        content = new StackPane();
        content.getStyleClass().add("content-area");
        root.setCenter(content);

        Scene scene = new Scene(root, 1440, 900);
        UiNodes.applyStyles(scene);
        scene.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (!(event.isControlDown() || event.isMetaDown()) || event.isAltDown()) {
                return;
            }
            if (event.getCode() == KeyCode.K) {
                focusCurrentSearch();
                event.consume();
                return;
            }
            Page target = switch (event.getCode()) {
                case DIGIT1 -> Page.DATASOURCES;
                case DIGIT2 -> Page.INDICES;
                case DIGIT3 -> Page.QUERY;
                default -> null;
            };
            if (target != null) {
                showPage(target);
                event.consume();
            }
        });
        stage.setTitle("elastic-panel");
        stage.setScene(scene);
        stage.setMinWidth(1100);
        stage.setMinHeight(600);
        // 按当前屏幕可用区域计算初始大小，而不是写死某一档分辨率。
        Rectangle2D visual = Screen.getPrimary().getVisualBounds();
        double initialWidth = Math.min(1600, Math.max(1100, visual.getWidth() * 0.8));
        double initialHeight = Math.min(1000, Math.max(600, visual.getHeight() * 0.8));
        stage.setWidth(initialWidth);
        stage.setHeight(initialHeight);
        stage.getIcons().add(new Image(Objects.requireNonNull(
                App.class.getResource("/com/elasticpanel/ui/app-icon.png")).toExternalForm()));
        stage.centerOnScreen();
        // 关闭请求发出后立即拒绝唤起，避免第二个实例误以为窗口还能显示。
        stage.setOnCloseRequest(_ -> SingleInstance.clearActivation());
        stage.show();
        // 第二个进程再次启动时，由当前实例把窗口带到前台。
        SingleInstance.onActivate(() -> activateWindow(stage));

        showPage(Page.DATASOURCES);
        if (loadError != null) {
            UiNodes.error(stage, "加载数据源失败", loadError);
        }
    }

    /**
     * 唤起已存在的主窗口：取消最小化、显示并置于前台。
     */
    private static void activateWindow(Stage stage) {
        // 窗口已关闭时忽略请求，避免退出过程中重新显示窗口。
        if (!stage.isShowing()) {
            return;
        }
        if (stage.isIconified()) {
            stage.setIconified(false);
        }
        stage.show();
        stage.toFront();
        stage.requestFocus();
    }

    @Override
    public void stop() {
        SingleInstance.clearActivation();
        if (context != null) {
            context.close();
        }
    }

    private VBox buildSidebar() {
        brandTextBox = new VBox(2, UiNodes.label("elastic-panel", "brand-title"),
                UiNodes.label("Elasticsearch 工作台", "brand-subtitle"));
        brandRow = new HBox(11, Icons.brandMark(38), brandTextBox);
        brandRow.getStyleClass().add("brand");
        brandRow.setAlignment(Pos.CENTER_LEFT);

        collapseButton = new Button();
        collapseButton.getStyleClass().addAll("btn-icon", "sidebar-collapse-button");
        collapseButton.setGraphic(Icons.icon("chevron-left", 16, "#A7B8C9"));
        collapseButton.setTooltip(new Tooltip("收起侧边栏"));
        collapseButton.setAccessibleText("收起侧边栏");
        collapseButton.setMinSize(32, 32);
        collapseButton.setPrefSize(32, 32);
        collapseButton.setMaxSize(32, 32);
        collapseButton.setFocusTraversable(false);
        collapseButton.setOnAction(_ -> toggleSidebar());
        collapseRow = new HBox(collapseButton);
        collapseRow.setAlignment(Pos.CENTER_RIGHT);

        navSectionLabel = UiNodes.label("工作台", "nav-section-label");
        sidebar = new VBox(6, brandRow, collapseRow, navSectionLabel);
        sidebar.getStyleClass().add("sidebar");
        sidebar.setPrefWidth(232);
        sidebar.setMinWidth(232);
        sidebar.setMaxWidth(232);

        for (Page page : Page.values()) {
            sidebar.getChildren().add(navButton(page));
        }

        Region spacer = new Region();
        VBox.setVgrow(spacer, Priority.ALWAYS);
        sidebarDivider = new Region();
        sidebarDivider.getStyleClass().add("sidebar-divider");
        sidebarDivider.setMaxWidth(Double.MAX_VALUE);
        var versionButton = new Button("v" + AppVersion.VERSION);
        versionButton.getStyleClass().add("sidebar-version-button");
        versionButton.setOnAction(_ -> openAboutDialog());
        sidebarFooter = new VBox(versionButton);
        sidebarFooter.getStyleClass().add("sidebar-footer");
        sidebar.getChildren().addAll(spacer, sidebarDivider, sidebarFooter);
        return sidebar;
    }

    private Button navButton(Page page) {
        Button button = new Button(page.title());
        button.getStyleClass().add("nav-button");
        button.setGraphic(Icons.icon(page.iconName(), 18, "#A7B8C9"));
        button.setGraphicTextGap(11);
        button.setAlignment(Pos.CENTER_LEFT);
        button.setMaxWidth(Double.MAX_VALUE);
        button.setTooltip(new Tooltip(page.tooltip()));
        button.setOnAction(_ -> showPage(page));
        navButtons.put(page, button);
        return button;
    }

    private void openAboutDialog() {
        var dialog = new AboutDialog(sidebar.getScene() == null ? null : sidebar.getScene().getWindow(),
                context, getHostServices());
        Animations.animateDialog(dialog);
        dialog.showAndWait();
    }

    /**
     * 收起或展开左侧导航栏。收起时只保留图标，宽度约 64px。
     */
    private void toggleSidebar() {
        sidebarCollapsed = !sidebarCollapsed;
        double width = sidebarCollapsed ? 64 : 232;
        sidebar.setPrefWidth(width);
        sidebar.setMinWidth(width);
        sidebar.setMaxWidth(width);
        UiNodes.toggleStyleClass(sidebar, "sidebar-collapsed", sidebarCollapsed);
        UiNodes.setVisibleManaged(brandTextBox, !sidebarCollapsed);
        UiNodes.setVisibleManaged(navSectionLabel, !sidebarCollapsed);
        UiNodes.setVisibleManaged(sidebarDivider, !sidebarCollapsed);
        UiNodes.setVisibleManaged(sidebarFooter, !sidebarCollapsed);
        brandRow.setAlignment(sidebarCollapsed ? Pos.CENTER : Pos.CENTER_LEFT);
        collapseRow.setAlignment(sidebarCollapsed ? Pos.CENTER : Pos.CENTER_RIGHT);
        String tooltip = sidebarCollapsed ? "展开侧边栏" : "收起侧边栏";
        collapseButton.setGraphic(Icons.icon(sidebarCollapsed ? "chevron-right" : "chevron-left", 16, "#A7B8C9"));
        collapseButton.setTooltip(new Tooltip(tooltip));
        collapseButton.setAccessibleText(tooltip);
        for (Map.Entry<Page, Button> entry : navButtons.entrySet()) {
            Button button = entry.getValue();
            button.setText(sidebarCollapsed ? "" : entry.getKey().title());
            button.setAlignment(sidebarCollapsed ? Pos.CENTER : Pos.CENTER_LEFT);
            button.setGraphicTextGap(sidebarCollapsed ? 0 : 11);
        }
    }

    /**
     * 切换页面。首次进入时创建视图，之后进入时刷新数据。
     */
    private void showPage(Page page) {
        Page target = page == null ? Page.DATASOURCES : page;
        boolean firstVisit = false;
        switch (target) {
            case DATASOURCES -> {
                if (dataSourceView == null) {
                    dataSourceView = new DataSourceView(context);
                    firstVisit = true;
                }
                content.getChildren().setAll(dataSourceView);
            }
            case INDICES -> {
                if (indexView == null) {
                    indexView = new IndexView(context);
                    firstVisit = true;
                }
                content.getChildren().setAll(indexView);
            }
            case QUERY -> {
                if (queryView == null) {
                    queryView = new QueryView(context);
                    firstVisit = true;
                }
                content.getChildren().setAll(queryView);
            }
        }
        Animations.animatePage(content.getChildren().getFirst());
        currentPage = target;
        updateNavigation(target);
        if (!firstVisit) {
            refresh(target);
        }
    }

    private void refresh(Page page) {
        switch (page) {
            case DATASOURCES -> dataSourceView.refresh();
            case INDICES -> indexView.refresh();
            case QUERY -> queryView.refresh();
        }
    }

    private void updateNavigation(Page activePage) {
        for (Map.Entry<Page, Button> entry : navButtons.entrySet()) {
            Button button = entry.getValue();
            boolean active = entry.getKey() == activePage;
            UiNodes.toggleStyleClass(button, "nav-button-active", active);
            button.setGraphic(Icons.icon(entry.getKey().iconName(), 18, active ? "#5EEAD4" : "#A7B8C9"));
        }
    }

    /**
     * Ctrl+K 聚焦当前页面的主要搜索或输入区域。
     */
    private void focusCurrentSearch() {
        if (currentPage == null) {
            return;
        }
        switch (currentPage) {
            case DATASOURCES -> {
                if (dataSourceView != null) {
                    dataSourceView.focusSearch();
                }
            }
            case INDICES -> {
                if (indexView != null) {
                    indexView.focusSearch();
                }
            }
            case QUERY -> {
                if (queryView != null) {
                    queryView.focusSearch();
                }
            }
        }
    }

    public static void main(String[] args) {
        // 直接运行 App.main 也走与 Launcher 相同的单实例检查。
        Launcher.main(args);
    }
}
