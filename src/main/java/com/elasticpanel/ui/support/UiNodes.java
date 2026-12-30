package com.elasticpanel.ui.support;

import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputDialog;
import javafx.scene.control.Tooltip;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.text.Font;
import javafx.stage.Window;
import javafx.util.StringConverter;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Stream;

/**
 * JavaFX 节点构造与样式工具。
 */
public final class UiNodes {

    private static final List<String> FONT_FILES = List.of(
            "HarmonyOS_SansSC_Regular.ttf",
            "HarmonyOS_SansSC_Medium.ttf",
            "HarmonyOS_SansSC_Semibold.ttf",
            "HarmonyOS_SansSC_Bold.ttf");
    private static String cachedCss;

    private UiNodes() {
    }

    /**
     * 加载随应用打包的 HarmonyOS Sans SC 字体。字体缺失时回退到系统字体。
     */
    public static void loadFonts() {
        for (String fileName : FONT_FILES) {
            try (InputStream input = UiNodes.class.getResourceAsStream("/com/elasticpanel/ui/fonts/" + fileName)) {
                if (input != null) {
                    Font.loadFont(input, 13);
                }
            } catch (IOException _) {
                // 字体加载失败不影响功能，CSS 中的字体回退列表会接管显示。
            }
        }
    }

    public static String css() {
        if (cachedCss == null) {
            URL url = UiNodes.class.getResource("/com/elasticpanel/ui/app.css");
            cachedCss = Objects.requireNonNull(url, "缺少 app.css").toExternalForm();
        }
        return cachedCss;
    }

    public static void applyStyles(Scene scene) {
        scene.getStylesheets().add(css());
    }

    public static void styleDialog(Dialog<?> dialog, Window owner, String title) {
        if (owner != null) {
            dialog.initOwner(owner);
        }
        dialog.setTitle(title);
        DialogPane pane = dialog.getDialogPane();
        pane.getStylesheets().add(css());
        pane.getStyleClass().add("dialog-pane");
    }

    public static Button button(String text, String iconName, String... styleClasses) {
        var button = new Button(text);
        button.getStyleClass().add("btn");
        button.getStyleClass().addAll(styleClasses);
        if (iconName != null) {
            button.setGraphic(Icons.icon(iconName, 15, iconColorFor(styleClasses)));
            button.setGraphicTextGap(7);
        }
        return button;
    }

    public static Button iconButton(String iconName, String tooltip, String... styleClasses) {
        var button = new Button();
        button.getStyleClass().add("btn-icon");
        button.getStyleClass().addAll(styleClasses);
        button.setGraphic(Icons.icon(iconName, 16, iconColorFor(styleClasses)));
        if (tooltip != null && !tooltip.isBlank()) {
            button.setTooltip(new Tooltip(tooltip));
            button.setAccessibleText(tooltip);
        } else {
            button.setAccessibleText(iconName);
        }
        return button;
    }

    private static String iconColorFor(String[] styleClasses) {
        if (Stream.of(styleClasses).anyMatch("btn-primary"::equals)) {
            return "#FFFFFF";
        }
        if (Stream.of(styleClasses).anyMatch("btn-danger"::equals)) {
            return "#DC2626";
        }
        return "#475569";
    }

    public static Label label(String text, String... styleClasses) {
        var label = new Label(text);
        label.getStyleClass().addAll(styleClasses);
        return label;
    }

    public static Label badge(String text, String styleClass) {
        var label = new Label(text);
        label.getStyleClass().add("badge");
        if (styleClass != null && !styleClass.isBlank()) {
            label.getStyleClass().add(styleClass);
        }
        return label;
    }

    /**
     * 状态圆点。颜色由传入的 CSS 状态类决定，例如 status-online、status-offline。
     */
    public static Region statusDot(String styleClass) {
        var dot = new Region();
        dot.setMinSize(9, 9);
        dot.setPrefSize(9, 9);
        dot.setMaxSize(9, 9);
        dot.getStyleClass().add("status-dot");
        if (styleClass != null && !styleClass.isBlank()) {
            dot.getStyleClass().add(styleClass);
        }
        return dot;
    }

    public static Region spacer() {
        var spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        return spacer;
    }

    public static HBox hbox(double spacing, Node... nodes) {
        var box = new HBox(spacing, nodes);
        box.setAlignment(Pos.CENTER_LEFT);
        return box;
    }

    public static VBox vbox(double spacing, Node... nodes) {
        var box = new VBox(spacing, nodes);
        box.setAlignment(Pos.TOP_LEFT);
        return box;
    }

    public static TextField input(String prompt) {
        var field = new TextField();
        field.setPromptText(prompt);
        field.getStyleClass().add("input");
        field.setPrefHeight(36);
        return field;
    }

    public static Label formLabel(String text) {
        return label(text, "form-label");
    }

    public static Label hint(String text) {
        var label = label(text, "form-hint");
        label.setWrapText(true);
        return label;
    }

    public static void setVisibleManaged(Node node, boolean visible) {
        node.setVisible(visible);
        node.setManaged(visible);
    }

    /**
     * 切换样式类，替代手写的 remove + if add。
     */
    public static void toggleStyleClass(Node node, String styleClass, boolean active) {
        node.getStyleClass().remove(styleClass);
        if (active) {
            node.getStyleClass().add(styleClass);
        }
    }

    /**
     * 判断事件目标是否位于按钮内部，用于区分卡片/行点击与按钮点击。
     */
    public static boolean isInsideButton(Object target) {
        if (!(target instanceof Node node)) {
            return false;
        }
        Node current = node;
        while (current != null) {
            if (current instanceof Button) {
                return true;
            }
            current = current.getParent();
        }
        return false;
    }

    public static boolean copy(String text) {
        var content = new ClipboardContent();
        content.putString(text);
        return Clipboard.getSystemClipboard().setContent(content);
    }

    /**
     * 为枚举下拉框配置统一的中文标签渲染，避免基于下标的映射。
     */
    public static <T> void configureEnumCombo(ComboBox<T> combo, Function<T, String> labeler) {
        combo.setConverter(new StringConverter<>() {
            @Override
            public String toString(T item) {
                return item == null ? "" : labeler.apply(item);
            }

            @Override
            public T fromString(String text) {
                return null;
            }
        });
        combo.setCellFactory(_ -> new ListCell<>() {
            @Override
            protected void updateItem(T item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : labeler.apply(item));
            }
        });
    }

    public static boolean confirm(Window owner, String title, String message) {
        var alert = new Alert(Alert.AlertType.CONFIRMATION);
        styleDialog(alert, owner, title);
        Animations.animateDialog(alert);
        alert.setHeaderText(title);
        alert.setContentText(message);
        var ok = new ButtonType("确认", ButtonBar.ButtonData.OK_DONE);
        var cancel = new ButtonType("取消", ButtonBar.ButtonData.CANCEL_CLOSE);
        alert.getButtonTypes().setAll(cancel, ok);
        Optional<ButtonType> result = alert.showAndWait();
        return result.isPresent() && result.get() == ok;
    }

    public static void info(Window owner, String title, String message) {
        var alert = new Alert(Alert.AlertType.INFORMATION);
        styleDialog(alert, owner, title);
        Animations.animateDialog(alert);
        alert.setHeaderText(title);
        alert.setContentText(message);
        alert.getButtonTypes().setAll(new ButtonType("知道了", ButtonBar.ButtonData.OK_DONE));
        alert.showAndWait();
    }

    public static void error(Window owner, String title, String message) {
        var alert = new Alert(Alert.AlertType.ERROR);
        styleDialog(alert, owner, title);
        Animations.animateDialog(alert);
        alert.setHeaderText(title);
        alert.setContentText(message);
        alert.getButtonTypes().setAll(new ButtonType("知道了", ButtonBar.ButtonData.OK_DONE));
        alert.showAndWait();
    }

    /**
     * 统一的单行文本输入弹窗，用于收藏命名等轻量输入。
     */
    public static Optional<String> promptText(Window owner, String title, String header, String initial) {
        var dialog = new TextInputDialog(initial);
        styleDialog(dialog, owner, title);
        Animations.animateDialog(dialog);
        dialog.setHeaderText(header);
        dialog.setContentText("名称");
        dialog.getEditor().getStyleClass().add("input");
        dialog.getEditor().setPrefWidth(320);
        return dialog.showAndWait();
    }
}
