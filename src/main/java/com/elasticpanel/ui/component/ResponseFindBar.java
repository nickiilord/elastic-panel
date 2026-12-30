package com.elasticpanel.ui.component;

import com.elasticpanel.ui.support.UiNodes;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

/**
 * 响应区查找条：不区分大小写，支持 Enter 下一个、Shift+Enter 上一个、Esc 关闭。
 */
public final class ResponseFindBar extends HBox {

    private final Supplier<TextArea> targetSupplier;
    private final TextField findField = UiNodes.input("查找响应内容…");
    private final Label status = UiNodes.label("", "muted", "find-status");
    private final Button previousButton = UiNodes.iconButton("chevron-up", "上一个匹配");
    private final Button nextButton = UiNodes.iconButton("chevron-down", "下一个匹配");
    private final Button closeButton = UiNodes.iconButton("x", "关闭查找");
    private String lastQuery;

    public ResponseFindBar(Supplier<TextArea> targetSupplier) {
        super(6);
        this.targetSupplier = targetSupplier;
        getStyleClass().add("find-bar");
        setAlignment(Pos.CENTER_LEFT);
        findField.setPrefWidth(180);
        status.setMinWidth(Region.USE_PREF_SIZE);
        previousButton.setOnAction(_ -> findPrevious());
        nextButton.setOnAction(_ -> findNext());
        closeButton.setOnAction(_ -> close());
        findField.textProperty().addListener((_, _, _) -> {
            lastQuery = null;
            status.setText("");
        });
        findField.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ENTER) {
                if (event.isShiftDown()) {
                    findPrevious();
                } else {
                    findNext();
                }
                event.consume();
            } else if (event.getCode() == KeyCode.ESCAPE) {
                close();
                event.consume();
            }
        });
        getChildren().addAll(findField, previousButton, nextButton, status, UiNodes.spacer(), closeButton);
        UiNodes.setVisibleManaged(this, false);
    }

    public void open() {
        UiNodes.setVisibleManaged(this, true);
        findField.requestFocus();
        findField.selectAll();
    }

    public void close() {
        UiNodes.setVisibleManaged(this, false);
        status.setText("");
        lastQuery = null;
    }

    public boolean isOpen() {
        return isVisible();
    }

    public void findNext() {
        find(true);
    }

    public void findPrevious() {
        find(false);
    }

    private void find(boolean forward) {
        TextArea area = targetSupplier.get();
        if (area == null) {
            return;
        }
        String query = findField.getText();
        if (query == null || query.isEmpty()) {
            status.setText("");
            return;
        }
        String text = area.getText() == null ? "" : area.getText();
        String lowerText = text.toLowerCase(Locale.ROOT);
        String lowerQuery = query.toLowerCase(Locale.ROOT);
        List<Integer> matches = new ArrayList<>();
        int from = 0;
        while (true) {
            int index = lowerText.indexOf(lowerQuery, from);
            if (index < 0) {
                break;
            }
            matches.add(index);
            from = index + Math.max(1, lowerQuery.length());
        }
        if (matches.isEmpty()) {
            status.setText("未找到");
            area.deselect();
            return;
        }
        if (!query.equals(lastQuery)) {
            area.selectRange(0, 0);
            lastQuery = query;
        }
        int selectionStart = area.getSelection().getStart();
        int selectionEnd = area.getSelection().getEnd();
        int targetIndex;
        if (forward) {
            targetIndex = 0;
            for (int i = 0; i < matches.size(); i++) {
                if (matches.get(i) >= selectionEnd) {
                    targetIndex = i;
                    break;
                }
            }
        } else {
            targetIndex = matches.size() - 1;
            for (int i = matches.size() - 1; i >= 0; i--) {
                if (matches.get(i) < selectionStart) {
                    targetIndex = i;
                    break;
                }
            }
        }
        int start = matches.get(targetIndex);
        area.selectRange(start, start + query.length());
        status.setText("第 " + (targetIndex + 1) + " / " + matches.size() + " 处");
    }
}
