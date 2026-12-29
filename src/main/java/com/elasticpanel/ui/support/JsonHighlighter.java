package com.elasticpanel.ui.support;

import com.elasticpanel.core.json.JsonUtil;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 把 JSON 文本转换为带语法着色的 TextFlow。
 */
public final class JsonHighlighter {

    private static final Pattern TOKEN = Pattern.compile(
            "(\"(?:\\\\.|[^\"\\\\])*\")(\\s*:)?|(-?\\d+(?:\\.\\d+)?(?:[eE][+-]?\\d+)?)|\\b(true|false|null)\\b|([{}\\[\\],:])");

    private JsonHighlighter() {
    }

    public static TextFlow highlight(String json) {
        String pretty;
        try {
            pretty = JsonUtil.pretty(json);
        } catch (RuntimeException _) {
            pretty = json == null ? "" : json;
        }
        var flow = new TextFlow();
        flow.setLineSpacing(3);
        Matcher matcher = TOKEN.matcher(pretty);
        int last = 0;
        while (matcher.find()) {
            if (matcher.start() > last) {
                append(flow, pretty.substring(last, matcher.start()), "json-punct");
            }
            if (matcher.group(1) != null) {
                if (matcher.group(2) != null) {
                    append(flow, matcher.group(1), "json-key");
                    append(flow, matcher.group(2), "json-punct");
                } else {
                    append(flow, matcher.group(1), "json-string");
                }
            } else if (matcher.group(3) != null) {
                append(flow, matcher.group(3), "json-number");
            } else if (matcher.group(4) != null) {
                append(flow, matcher.group(4), "json-boolean");
            } else if (matcher.group(5) != null) {
                append(flow, matcher.group(5), "json-punct");
            }
            last = matcher.end();
        }
        if (last < pretty.length()) {
            append(flow, pretty.substring(last), "json-punct");
        }
        return flow;
    }

    private static void append(TextFlow flow, String text, String styleClass) {
        if (text == null || text.isEmpty()) {
            return;
        }
        var node = new Text(text);
        node.getStyleClass().add(styleClass);
        flow.getChildren().add(node);
    }
}
