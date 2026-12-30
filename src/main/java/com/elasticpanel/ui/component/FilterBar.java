package com.elasticpanel.ui.component;

import com.elasticpanel.core.model.FilterOperator;
import com.elasticpanel.core.model.SearchFilter;
import com.elasticpanel.ui.support.UiNodes;
import javafx.collections.FXCollections;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * 索引浏览页的筛选栏：全文搜索、强类型字段条件构造器和条件标签。
 */
public final class FilterBar extends VBox {

    private final TextField keywordField = UiNodes.input("搜索全部字段（如 error）");
    private final ComboBox<String> fieldCombo = new ComboBox<>();
    private final ComboBox<FilterOperator> operatorCombo = new ComboBox<>();
    private final TextField valueField = UiNodes.input("值");
    private final FlowPane chipsPane = new FlowPane(8, 6);
    private final List<SearchFilter> filters = new ArrayList<>();
    private Runnable onChange = () -> { };
    private Runnable onClear = () -> { };

    public FilterBar() {
        super(8);
        getStyleClass().add("filter-bar");

        keywordField.setPrefWidth(240);
        keywordField.setMinWidth(240);
        keywordField.setMaxWidth(240);
        keywordField.setOnAction(_ -> notifyChange());

        fieldCombo.setEditable(true);
        fieldCombo.getStyleClass().add("field-combo");
        fieldCombo.setPromptText("字段（如 level）");
        fieldCombo.setPrefWidth(130);
        fieldCombo.setMinWidth(130);
        fieldCombo.setMaxWidth(130);
        fieldCombo.setItems(FXCollections.observableArrayList());

        operatorCombo.setItems(FXCollections.observableArrayList(FilterOperator.values()));
        operatorCombo.setValue(FilterOperator.TERM);
        UiNodes.configureEnumCombo(operatorCombo, FilterOperator::getLabel);
        operatorCombo.setPrefWidth(120);
        operatorCombo.setMinWidth(120);
        operatorCombo.setMaxWidth(120);
        operatorCombo.valueProperty().addListener((_, _, _) -> updateValueFieldState());

        valueField.setPrefWidth(130);
        valueField.setMinWidth(130);
        valueField.setMaxWidth(130);
        valueField.setOnAction(_ -> addFilter());

        var addButton = UiNodes.button("添加条件", "plus", "btn-sm");
        addButton.setMinWidth(Region.USE_PREF_SIZE);
        addButton.setOnAction(_ -> addFilter());
        var searchButton = UiNodes.button("搜索", "search", "btn-sm", "btn-primary");
        searchButton.setMinWidth(Region.USE_PREF_SIZE);
        searchButton.setOnAction(_ -> notifyChange());
        var clearButton = UiNodes.button("清除筛选", "x", "btn-sm", "btn-ghost");
        clearButton.setMinWidth(Region.USE_PREF_SIZE);
        clearButton.setOnAction(_ -> clearFilters());

        var keywordRow = new HBox(8,
                UiNodes.label("全文搜索", "filter-label"),
                keywordField,
                searchButton,
                clearButton);
        keywordRow.getStyleClass().add("filter-row");
        keywordRow.setAlignment(Pos.CENTER_LEFT);

        var conditionRow = new HBox(8,
                UiNodes.label("字段条件", "filter-label"),
                fieldCombo,
                operatorCombo,
                valueField,
                addButton);
        conditionRow.getStyleClass().add("filter-row");
        conditionRow.setAlignment(Pos.CENTER_LEFT);

        chipsPane.setAlignment(Pos.CENTER_LEFT);
        UiNodes.setVisibleManaged(chipsPane, false);
        getChildren().addAll(keywordRow, conditionRow, chipsPane);
    }

    public void setOnChange(Runnable onChange) {
        this.onChange = onChange == null ? () -> { } : onChange;
    }

    public void setOnClear(Runnable onClear) {
        this.onClear = onClear == null ? () -> { } : onClear;
    }

    /**
     * 在条件标签之前插入一行附加筛选控件，保持它们位于同一张筛选卡片内。
     */
    public void addRow(javafx.scene.Node row) {
        getChildren().add(getChildren().size() - 1, row);
    }

    public String keyword() {
        return keywordField.getText() == null ? "" : keywordField.getText().trim();
    }

    public List<SearchFilter> filters() {
        return List.copyOf(filters);
    }

    public void setFields(Collection<String> fields) {
        fieldCombo.setItems(FXCollections.observableArrayList(fields));
    }

    /**
     * 清空筛选状态，不触发查询回调，由调用方决定何时重新加载。
     */
    public void reset() {
        keywordField.clear();
        filters.clear();
        valueField.clear();
        fieldCombo.getEditor().clear();
        fieldCombo.setValue(null);
        renderChips();
    }

    public void focusKeyword() {
        keywordField.requestFocus();
        keywordField.selectAll();
    }

    private void addFilter() {
        String field = currentField();
        if (field.isEmpty()) {
            toast("请先填写字段名");
            return;
        }
        FilterOperator operator = operatorCombo.getValue() == null ? FilterOperator.TERM : operatorCombo.getValue();
        String value = valueField.getText() == null ? "" : valueField.getText().trim();
        if (operator != FilterOperator.EXISTS && value.isEmpty()) {
            toast("请填写筛选值");
            return;
        }
        filters.add(new SearchFilter(field, operator, operator == FilterOperator.EXISTS ? "" : value));
        valueField.clear();
        renderChips();
        notifyChange();
    }

    private void clearFilters() {
        keywordField.clear();
        filters.clear();
        valueField.clear();
        renderChips();
        onClear.run();
        notifyChange();
    }

    private String currentField() {
        if (fieldCombo.isEditable()) {
            String typed = fieldCombo.getEditor().getText();
            if (typed != null && !typed.isBlank()) {
                return typed.trim();
            }
        }
        String value = fieldCombo.getValue();
        return value == null ? "" : value.trim();
    }

    private void updateValueFieldState() {
        boolean exists = operatorCombo.getValue() == FilterOperator.EXISTS;
        valueField.setDisable(exists);
        valueField.setPromptText(exists ? "无需填写" : "值");
        if (exists) {
            valueField.clear();
        }
    }

    private void renderChips() {
        chipsPane.getChildren().clear();
        for (SearchFilter filter : filters) {
            var chip = new HBox(4);
            chip.getStyleClass().add("filter-chip");
            chip.setAlignment(Pos.CENTER_LEFT);
            String text = filter.field() + " " + filter.operator().getLabel()
                    + (filter.operator() == FilterOperator.EXISTS ? "" : " " + filter.value());
            var label = new Label(text);
            label.getStyleClass().add("filter-chip-label");
            var close = new Button("×");
            close.getStyleClass().add("filter-chip-close");
            close.setOnAction(_ -> {
                filters.remove(filter);
                renderChips();
                notifyChange();
            });
            chip.getChildren().addAll(label, close);
            chipsPane.getChildren().add(chip);
        }
        UiNodes.setVisibleManaged(chipsPane, !filters.isEmpty());
    }

    private void notifyChange() {
        onChange.run();
    }

    private void toast(String message) {
        if (getScene() != null && getScene().getWindow() != null) {
            Toast.show(getScene().getWindow(), message);
        }
    }
}
