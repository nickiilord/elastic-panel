package com.elasticpanel.core.model;

/**
 * 搜索过滤条件的操作符。
 */
public enum FilterOperator {
    /** 字段值等于指定值。 */
    TERM("等于"),
    /** 字段值匹配指定文本。 */
    MATCH("包含"),
    /** 字段值以指定文本开头。 */
    PREFIX("前缀"),
    /** 字段值匹配通配符表达式。 */
    WILDCARD("通配符"),
    /** 字段存在且非空。 */
    EXISTS("存在");

    private final String label;

    FilterOperator(String label) {
        this.label = label;
    }

    /** 返回用于界面展示的中文名称。 */
    public String getLabel() {
        return label;
    }
}
