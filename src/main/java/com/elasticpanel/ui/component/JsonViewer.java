package com.elasticpanel.ui.component;

import com.elasticpanel.core.json.JsonUtil;
import com.elasticpanel.ui.support.Animations;
import com.elasticpanel.ui.support.Icons;
import com.elasticpanel.ui.support.JsonHighlighter;
import com.elasticpanel.ui.support.UiNodes;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.TextArea;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.scene.text.TextFlow;

import java.util.function.Consumer;

/**
 * 单条文档的 JSON 详情视图：支持语法着色、纯文本选择与复制格式化 JSON。
 */
public final class JsonViewer extends VBox {

    public JsonViewer(String json, Consumer<String> notifier) {
        getStyleClass().add("json-detail");
        setMinWidth(0);

        String prettyText;
        try {
            prettyText = JsonUtil.pretty(json);
        } catch (RuntimeException _) {
            prettyText = json;
        }
        final String prettyCopy = prettyText;

        var caption = UiNodes.label("格式化 JSON", "muted", "json-detail-caption");
        TextFlow flow = JsonHighlighter.highlight(json);
        flow.setMaxWidth(Double.MAX_VALUE);

        var plainArea = new TextArea(prettyText);
        plainArea.getStyleClass().add("json-detail-text");
        plainArea.setEditable(false);
        plainArea.setWrapText(false);
        plainArea.setPrefRowCount(10);
        plainArea.setMinHeight(120);
        plainArea.setMaxHeight(260);
        UiNodes.setVisibleManaged(plainArea, false);

        var togglePlain = UiNodes.button("纯文本", "file", "btn-sm", "btn-ghost");
        togglePlain.setOnAction(_ -> {
            boolean showPlain = !plainArea.isVisible();
            UiNodes.setVisibleManaged(plainArea, showPlain);
            UiNodes.setVisibleManaged(flow, !showPlain);
            togglePlain.setText(showPlain ? "高亮" : "纯文本");
            togglePlain.setGraphic(Icons.icon(showPlain ? "braces" : "file", 15, "#475569"));
        });

        var copyPretty = UiNodes.button("复制格式化 JSON", "copy", "btn-sm", "btn-ghost");
        copyPretty.setOnAction(_ -> {
            if (UiNodes.copy(prettyCopy)) {
                notifier.accept("已复制格式化 JSON");
            } else {
                notifier.accept("复制失败，请检查剪贴板权限");
            }
        });

        var header = new HBox(8, caption, UiNodes.spacer(), togglePlain, copyPretty);
        header.setAlignment(Pos.CENTER_LEFT);
        getChildren().addAll(header, flow, plainArea);
        Platform.runLater(() -> Animations.animateReveal(this));
    }
}
