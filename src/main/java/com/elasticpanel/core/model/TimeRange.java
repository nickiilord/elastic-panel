package com.elasticpanel.core.model;

/**
 * 索引浏览页的时间范围快捷筛选。
 */
public enum TimeRange {
    ALL("全部", null),
    LAST_15_MINUTES("最近 15 分钟", "now-15m"),
    LAST_HOUR("最近 1 小时", "now-1h"),
    LAST_24_HOURS("最近 24 小时", "now-24h"),
    LAST_7_DAYS("最近 7 天", "now-7d");

    private final String label;
    private final String gte;

    TimeRange(String label, String gte) {
        this.label = label;
        this.gte = gte;
    }

    public String getLabel() {
        return label;
    }

    /**
     * 返回 Elasticsearch range 查询的起始表达式；ALL 返回 null。
     */
    public String getGte() {
        return gte;
    }

    public boolean isActive() {
        return gte != null;
    }
}
