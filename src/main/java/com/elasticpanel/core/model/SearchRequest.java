package com.elasticpanel.core.model;

import java.util.List;

/**
 * 搜索请求。
 *
 * @param index     索引表达式，可以是单个索引、逗号分隔的多个索引或通配符
 * @param keyword   全文关键词，可为 null 或空字符串
 * @param filters   过滤条件列表，可为 null（按空列表处理）
 * @param page      页码，从 0 开始
 * @param pageSize  每页条数，范围 1 到 200
 * @param sortField 可选排序字段；为 null 或空白时不排序
 * @param sortDesc  是否降序；仅在 sortField 非空时生效
 * @param timeField 可选时间字段；时间范围启用时必须提供
 * @param timeRange 时间范围快捷筛选；null 按 {@link TimeRange#ALL} 处理
 */
public record SearchRequest(String index, String keyword, List<SearchFilter> filters, int page, int pageSize,
                            String sortField, boolean sortDesc, String timeField, TimeRange timeRange) {

    public static final int MIN_PAGE_SIZE = 1;
    public static final int MAX_PAGE_SIZE = 200;

    public SearchRequest {
        if (index == null || index.isBlank()) {
            throw new IllegalArgumentException("索引不能为空");
        }
        if (filters == null) {
            filters = List.of();
        } else {
            List<SearchFilter> copy = new java.util.ArrayList<>(filters.size());
            for (SearchFilter filter : filters) {
                if (filter == null) {
                    throw new IllegalArgumentException("过滤条件不能为空");
                }
                copy.add(filter);
            }
            filters = List.copyOf(copy);
        }
        if (page < 0) {
            throw new IllegalArgumentException("页码不能小于 0");
        }
        if (pageSize < MIN_PAGE_SIZE || pageSize > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("每页条数必须在 " + MIN_PAGE_SIZE + " 到 " + MAX_PAGE_SIZE + " 之间");
        }
        sortField = sortField == null || sortField.isBlank() ? null : sortField.trim();
        timeField = timeField == null || timeField.isBlank() ? null : timeField.trim();
        timeRange = timeRange == null ? TimeRange.ALL : timeRange;
        if (timeRange.isActive() && timeField == null) {
            throw new IllegalArgumentException("时间范围过滤需要指定时间字段");
        }
    }

    /**
     * 兼容原有调用：不带排序和时间范围。
     */
    public SearchRequest(String index, String keyword, List<SearchFilter> filters, int page, int pageSize) {
        this(index, keyword, filters, page, pageSize, null, false, null, TimeRange.ALL);
    }

    /**
     * 指定索引、关键词与分页的快捷构造器，不带过滤条件。
     */
    public SearchRequest(String index, String keyword, int page, int pageSize) {
        this(index, keyword, List.of(), page, pageSize);
    }

    /**
     * 第一页搜索的便捷构造器。
     */
    public SearchRequest(String index, String keyword, List<SearchFilter> filters, int pageSize) {
        this(index, keyword, filters, 0, pageSize);
    }
}
