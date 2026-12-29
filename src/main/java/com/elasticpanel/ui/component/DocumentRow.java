package com.elasticpanel.ui.component;

import com.elasticpanel.core.model.SearchHit;
import com.elasticpanel.ui.support.Formatters;
import com.elasticpanel.ui.support.Icons;
import com.elasticpanel.ui.support.UiNodes;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.OverrunStyle;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.function.Consumer;

/**
 * 文档表格中的单行：单行 JSON 摘要、复制按钮，以及可原地展开的详情容器。
 */
public final class DocumentRow extends VBox {

    private final SearchHit hit;
    private final String key;
    private final Consumer<String> notifier;
    private final HBox row;
    private final Button expandButton;
    private final VBox detailHolder;
    private boolean expanded;
    private Consumer<Boolean> onExpandedChange = _ -> { };

    public DocumentRow(SearchHit hit, int displayNumber, boolean expanded, Consumer<String> notifier) {
        this.hit = hit;
        this.key = hit.index() + "|" + hit.id();
        this.notifier = notifier;
        this.expanded = expanded;
        setFillWidth(true);
        setMinWidth(0);

        row = new HBox(10);
        row.getStyleClass().add("table-row");
        UiNodes.toggleStyleClass(row, "table-row-expanded", expanded);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setMinWidth(0);

        expandButton = UiNodes.iconButton(expanded ? "chevron-down" : "chevron-right",
                expanded ? "收起 JSON" : "展开 JSON");
        expandButton.setMinSize(26, 26);
        expandButton.setPrefSize(26, 26);
        expandButton.setMaxSize(26, 26);
        expandButton.setOnAction(_ -> toggle());

        var number = UiNodes.label(String.valueOf(displayNumber), "row-number");
        fixedWidth(number, 36);
        number.setAlignment(Pos.CENTER_RIGHT);

        var id = UiNodes.label(hit.id(), "row-id");
        id.setMinWidth(0);
        fixedWidth(id, 150);
        id.setTextOverrun(OverrunStyle.ELLIPSIS);
        Tooltip.install(id, new Tooltip(hit.id()));

        var json = UiNodes.label(hit.sourceJson(), "json-line");
        json.setMinWidth(0);
        json.setMaxWidth(Double.MAX_VALUE);
        json.setTextOverrun(OverrunStyle.ELLIPSIS);
        HBox.setHgrow(json, Priority.ALWAYS);
        Tooltip.install(json, new Tooltip(Formatters.truncate(hit.sourceJson(), 1500)));

        var actions = new HBox(6);
        actions.setAlignment(Pos.CENTER_RIGHT);
        fixedWidth(actions, 112);
        var copyButton = UiNodes.button("复制 JSON", "copy", "btn-sm");
        copyButton.setOnAction(_ -> {
            if (UiNodes.copy(hit.sourceJson())) {
                notifier.accept("已复制 JSON");
            } else {
                notifier.accept("复制失败，请检查剪贴板权限");
            }
        });
        actions.getChildren().add(copyButton);

        row.getChildren().addAll(expandButton, number, id, json, actions);
        row.setOnMouseClicked(event -> {
            if (event.getClickCount() == 2 && !UiNodes.isInsideButton(event.getTarget())) {
                toggle();
            }
        });

        detailHolder = new VBox();
        detailHolder.setFillWidth(true);
        detailHolder.setMinWidth(0);
        if (expanded) {
            detailHolder.getChildren().add(new JsonViewer(hit.sourceJson(), notifier));
        }
        getChildren().addAll(row, detailHolder);
    }

    public String key() {
        return key;
    }

    public SearchHit hit() {
        return hit;
    }

    public boolean isExpanded() {
        return expanded;
    }

    public void toggle() {
        setExpanded(!expanded);
    }

    /**
     * 展开状态变化时回调，用于同步外部的展开集合与滚动位置。
     */
    public void setOnExpandedChange(Consumer<Boolean> listener) {
        this.onExpandedChange = listener == null ? _ -> { } : listener;
    }

    /**
     * 原地切换当前行的展开状态，只创建或移除当前行的详情节点。
     */
    public void setExpanded(boolean expanded) {
        if (this.expanded == expanded) {
            return;
        }
        this.expanded = expanded;
        UiNodes.toggleStyleClass(row, "table-row-expanded", expanded);
        expandButton.setGraphic(Icons.icon(expanded ? "chevron-down" : "chevron-right", 16, "#475569"));
        String tooltip = expanded ? "收起 JSON" : "展开 JSON";
        expandButton.setTooltip(new Tooltip(tooltip));
        expandButton.setAccessibleText(tooltip);
        if (expanded) {
            detailHolder.getChildren().setAll(new JsonViewer(hit.sourceJson(), notifier));
        } else {
            detailHolder.getChildren().clear();
        }
        onExpandedChange.accept(expanded);
    }

    private static void fixedWidth(Region region, double width) {
        region.setMinWidth(width);
        region.setPrefWidth(width);
        region.setMaxWidth(width);
    }

}
