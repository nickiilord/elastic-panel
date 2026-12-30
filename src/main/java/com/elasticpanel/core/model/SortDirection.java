package com.elasticpanel.core.model;

/**
 * 索引浏览页的排序方向。
 */
public enum SortDirection {
    ASC("升序", "asc"),
    DESC("降序", "desc");

    private final String label;
    private final String order;

    SortDirection(String label, String order) {
        this.label = label;
        this.order = order;
    }

    public String getLabel() {
        return label;
    }

    public String getOrder() {
        return order;
    }
}
