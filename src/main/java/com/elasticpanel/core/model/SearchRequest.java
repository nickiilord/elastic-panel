package com.elasticpanel.core.model;

import java.util.List;

/**
 * 搜索请求。
 *
 * @param index    索引表达式，可以是单个索引、逗号分隔的多个索引或通配符
 * @param keyword  全文关键词，可为 null 或空字符串
 * @param filters  过滤条件列表，可为 null（按空列表处理）
 * @param page     页码，从 0 开始
 * @param pageSize 每页条数，范围 1 到 200
 */
public record SearchRequest(String index, String keyword, List<SearchFilter> filters, int page, int pageSize) {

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
