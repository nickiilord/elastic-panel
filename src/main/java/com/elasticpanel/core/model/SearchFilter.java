package com.elasticpanel.core.model;

/**
 * 单个搜索过滤条件。
 *
 * @param field    字段名
 * @param operator 操作符
 * @param value    比较值；EXISTS 操作符允许为 null 或空字符串
 */
public record SearchFilter(String field, FilterOperator operator, String value) {

    public SearchFilter {
        if (field == null || field.isBlank()) {
            throw new IllegalArgumentException("过滤字段不能为空");
        }
        if (operator == null) {
            throw new IllegalArgumentException("过滤操作符不能为空");
        }
        if (operator != FilterOperator.EXISTS && (value == null || value.isEmpty())) {
            throw new IllegalArgumentException("过滤条件 " + operator.name() + " 的值不能为空");
        }
    }

    /**
     * EXISTS 操作符的便捷构造器，不需要提供值。
     */
    public SearchFilter(String field) {
        this(field, FilterOperator.EXISTS, null);
    }
}
