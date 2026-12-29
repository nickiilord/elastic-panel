package com.elasticpanel.ui.support;

/**
 * 主窗口页面路由与导航元数据。
 */
public enum Page {
    DATASOURCES("数据源", "database", "1"),
    INDICES("索引浏览", "layers", "2"),
    QUERY("查询控制台", "terminal", "3");

    private final String title;
    private final String iconName;
    private final String shortcut;

    Page(String title, String iconName, String shortcut) {
        this.title = title;
        this.iconName = iconName;
        this.shortcut = shortcut;
    }

    public String title() {
        return title;
    }

    public String iconName() {
        return iconName;
    }

    public String shortcut() {
        return shortcut;
    }

    public String tooltip() {
        return title + "（Ctrl+" + shortcut + "）";
    }
}
