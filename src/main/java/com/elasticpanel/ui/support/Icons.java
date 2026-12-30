package com.elasticpanel.ui.support;

import javafx.scene.Group;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.scene.shape.SVGPath;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.shape.StrokeLineJoin;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 线性 SVG 图标与品牌标识。图标路径使用 24x24 坐标系。
 */
public final class Icons {

    private static final Map<String, String> PATHS = new LinkedHashMap<>();

    static {
        PATHS.put("database", "M21 5c0 1.66-4.03 3-9 3S3 6.66 3 5s4.03-3 9-3 9 1.34 9 3z M21 12c0 1.66-4.03 3-9 3s-9-1.34-9-3 M3 5v14c0 1.66 4.03 3 9 3s9-1.34 9-3V5");
        PATHS.put("search", "M11 19a8 8 0 1 0 0-16 8 8 0 0 0 0 16z M21 21l-4.35-4.35");
        PATHS.put("terminal", "M4 17l6-6-6-6 M12 19h8");
        PATHS.put("plus", "M12 5v14 M5 12h14");
        PATHS.put("refresh", "M23 4v6h-6 M1 20v-6h6 M3.51 9a9 9 0 0 1 14.85-3.36L23 10 M1 14l4.64 4.36A9 9 0 0 0 20.49 15");
        PATHS.put("copy", "M20 9h-9a2 2 0 0 0-2 2v9a2 2 0 0 0 2 2h9a2 2 0 0 0 2-2v-9a2 2 0 0 0-2-2z M5 15H4a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2h9a2 2 0 0 1 2 2v1");
        PATHS.put("chevron-down", "M6 9l6 6 6-6");
        PATHS.put("chevron-right", "M9 18l6-6-6-6");
        PATHS.put("chevron-up", "M18 15l-6-6-6 6");
        PATHS.put("chevron-left", "M15 18l-6-6 6-6");
        PATHS.put("edit", "M11 4H4a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h14a2 2 0 0 0 2-2v-7 M18.5 2.5a2.121 2.121 0 0 1 3 3L12 15l-4 1 1-4 9.5-9.5z");
        PATHS.put("trash", "M3 6h18 M19 6v14a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V6m3 0V4a2 2 0 0 1 2-2h4a2 2 0 0 1 2 2v2 M10 11v6 M14 11v6");
        PATHS.put("x", "M18 6L6 18 M6 6l12 12");
        PATHS.put("check", "M20 6L9 17l-5-5");
        PATHS.put("alert", "M10.29 3.86L1.82 18a2 2 0 0 0 1.71 3h16.94a2 2 0 0 0 1.71-3L13.71 3.86a2 2 0 0 0-3.42 0z M12 9v4 M12 17h.01");
        PATHS.put("lock", "M5 11h14a2 2 0 0 1 2 2v7a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-7a2 2 0 0 1 2-2z M7 11V7a5 5 0 0 1 10 0v4");
        PATHS.put("play", "M6 4l14 8-14 8V4z");
        PATHS.put("code", "M16 18l6-6-6-6 M8 6l-6 6 6 6");
        PATHS.put("filter", "M4 21v-7 M4 10V3 M12 21v-9 M12 8V3 M20 21v-5 M20 12V3 M1 14h6 M9 8h6 M17 16h6");
        PATHS.put("server", "M4 4h16a1 1 0 0 1 1 1v4a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1V5a1 1 0 0 1 1-1z M4 14h16a1 1 0 0 1 1 1v4a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1v-4a1 1 0 0 1 1-1z M7 7h.01 M7 17h.01");
        PATHS.put("layers", "M12 2L2 7l10 5 10-5-10-5z M2 17l10 5 10-5 M2 12l10 5 10-5");
        PATHS.put("file", "M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8z M14 2v6h6 M16 13H8 M16 17H8 M10 9H8");
        PATHS.put("info", "M12 22a10 10 0 1 0 0-20 10 10 0 0 0 0 20z M12 16v-4 M12 8h.01");
        PATHS.put("clock", "M12 22a10 10 0 1 0 0-20 10 10 0 0 0 0 20z M12 6v6l4 2");
        PATHS.put("zap", "M13 2L3 14h9l-1 8 10-12h-9l1-8z");
        PATHS.put("shield", "M12 22s8-4 8-10V5l-8-3-8 3v7c0 6 8 10 8 10z");
        PATHS.put("circle", "M12 22a10 10 0 1 0 0-20 10 10 0 0 0 0 20z");
        PATHS.put("more", "M12 13a1 1 0 1 0 0-2 1 1 0 0 0 0 2z M19 13a1 1 0 1 0 0-2 1 1 0 0 0 0 2z M5 13a1 1 0 1 0 0-2 1 1 0 0 0 0 2z");
        PATHS.put("external", "M18 13v6a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V8a2 2 0 0 1 2-2h6 M15 3h6v6 M10 14L21 3");
        PATHS.put("braces", "M8 3H7a2 2 0 0 0-2 2v5a2 2 0 0 1-2 2 2 2 0 0 1 2 2v5a2 2 0 0 0 2 2h1 M16 3h1a2 2 0 0 1 2 2v5a2 2 0 0 0 2 2 2 2 0 0 0-2 2v5a2 2 0 0 1-2 2h-1");
        PATHS.put("eye", "M1 12s4-8 11-8 11 8 11 8-4 8-11 8-11-8-11-8z M12 15a3 3 0 1 0 0-6 3 3 0 0 0 0 6z");
        PATHS.put("eye-off", "M17.94 17.94A10.07 10.07 0 0 1 12 20c-7 0-11-8-11-8a18.45 18.45 0 0 1 5.06-5.94 M9.9 4.24A9.12 9.12 0 0 1 12 4c7 0 11 8 11 8a18.5 18.5 0 0 1-2.16 3.19 M14.12 14.12a3 3 0 1 1-4.24-4.24 M1 1l22 22");
        PATHS.put("star", "M12 2l3.09 6.26L22 9.27l-5 4.87 1.18 6.88L12 17.77l-6.18 3.25L7 14.14 2 9.27l6.91-1.01L12 2z");
        PATHS.put("download", "M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4 M7 10l5 5 5-5 M12 15V3");
    }

    private Icons() {
    }

    public static StackPane icon(String name, double size, String color) {
        var path = new SVGPath();
        path.setContent(PATHS.getOrDefault(name, PATHS.get("circle")));
        path.setFill(Color.TRANSPARENT);
        path.setStroke(Color.web(color));
        path.setStrokeWidth(2.0);
        path.setStrokeLineCap(StrokeLineCap.ROUND);
        path.setStrokeLineJoin(StrokeLineJoin.ROUND);
        var group = new Group(path);
        var scale = size / 24.0;
        group.setScaleX(scale);
        group.setScaleY(scale);
        var holder = new StackPane(group);
        holder.setMinSize(size, size);
        holder.setPrefSize(size, size);
        holder.setMaxSize(size, size);
        holder.setMouseTransparent(true);
        return holder;
    }

    public static StackPane brandMark(double size) {
        var mark = new StackPane(icon("layers", size * 0.56, "#FFFFFF"));
        mark.setMinSize(size, size);
        mark.setPrefSize(size, size);
        mark.setMaxSize(size, size);
        mark.getStyleClass().add(size <= 28 ? "brand-mark-small" : "brand-mark");
        return mark;
    }

    public static List<String> names() {
        return List.copyOf(PATHS.keySet());
    }
}
