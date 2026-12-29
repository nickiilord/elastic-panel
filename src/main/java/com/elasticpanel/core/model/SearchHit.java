package com.elasticpanel.core.model;

import tools.jackson.databind.JsonNode;

/**
 * 一条搜索命中。
 *
 * @param id         文档 _id
 * @param index      文档所属索引
 * @param source     文档 _source，缺失时为空对象
 * @param sourceJson 紧凑单行 JSON 文本
 */
public record SearchHit(String id, String index, JsonNode source, String sourceJson) {
}
