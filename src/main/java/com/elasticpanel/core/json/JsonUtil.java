package com.elasticpanel.core.json;

import com.elasticpanel.core.JsonFormatException;
import tools.jackson.core.JacksonException;
import tools.jackson.core.util.DefaultIndenter;
import tools.jackson.core.util.DefaultPrettyPrinter;
import tools.jackson.core.util.Separators;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.ObjectWriter;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * JSON 解析与格式化工具。
 *
 * <p>解析时拒绝尾随内容（例如 {@code {}{}}），格式化和紧凑输出都不转义非 ASCII 字符。</p>
 *
 * <p>基于 Jackson 3（tools.jackson 坐标）。Jackson 3 的 ObjectMapper 构建后不可再改配置，
 * 且不再提供 copy()，因此这里把构建配置集中在一个私有方法里，每次调用 mapper() 都创建一个
 * 独立实例。内部的 MAPPER 与 PRETTY_WRITER 构建后不再修改，可被多个线程共享使用。</p>
 */
public final class JsonUtil {

    /** 共享的只读 ObjectMapper，供本工具类内部解析与紧凑输出使用。 */
    private static final ObjectMapper MAPPER = newMapper();

    /**
     * 漂亮打印输出器：对象和数组都用两个空格缩进，换行统一为 LF，
     * 不随操作系统变化（Windows 上默认的换行是 CRLF）。
     * 对象成员使用标准的 {@code "key": value} 分隔，冒号前不留空格。
     */
    private static final ObjectWriter PRETTY_WRITER = MAPPER.writer().with(
            new DefaultPrettyPrinter(Separators.createDefaultInstance()
                    .withObjectNameValueSpacing(Separators.Spacing.AFTER))
                    .withObjectIndenter(new DefaultIndenter("  ", "\n"))
                    .withArrayIndenter(new DefaultIndenter("  ", "\n")));

    private JsonUtil() {
    }

    /**
     * 返回一个新的独立 ObjectMapper，调用方可自由配置而不影响工具类内部状态。
     */
    public static ObjectMapper mapper() {
        return newMapper();
    }

    /**
     * 按统一配置创建 ObjectMapper：拒绝尾随内容，其余保持默认。
     */
    private static ObjectMapper newMapper() {
        return JsonMapper.builder()
                .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                .build();
    }

    /**
     * 解析 JSON 文本。空、空白或非法 JSON 抛出 {@link JsonFormatException}。
     *
     * @param json JSON 文本，可为对象、数组、字符串、数字、布尔值或 null 字面量
     * @return 解析结果，不会返回 null
     */
    public static JsonNode parse(String json) {
        if (json == null) {
            throw new JsonFormatException("JSON 不能为空");
        }
        if (json.isBlank()) {
            throw new JsonFormatException("JSON 不能为空或只有空白字符");
        }
        try {
            JsonNode node = MAPPER.readTree(json);
            if (node == null || node.isMissingNode()) {
                throw new JsonFormatException("JSON 内容为空");
            }
            return node;
        } catch (JacksonException e) {
            throw new JsonFormatException("JSON 格式不合法: " + e.getOriginalMessage(), e);
        }
    }

    /**
     * 解析并要求顶层是 JSON 对象。顶层不是对象时抛出
     * {@link JsonFormatException}，消息为“请求体必须是 JSON 对象”。
     */
    public static ObjectNode parseObject(String json) {
        JsonNode node = parse(json);
        if (!node.isObject()) {
            throw new JsonFormatException("请求体必须是 JSON 对象");
        }
        return (ObjectNode) node;
    }

    /**
     * 解析后漂亮打印输出，对象层级缩进两个空格、换行使用 LF。非法 JSON 抛出 {@link JsonFormatException}。
     */
    public static String pretty(String json) {
        return pretty(parse(json));
    }

    /**
     * 漂亮打印节点，对象层级缩进两个空格、换行使用 LF。
     */
    public static String pretty(JsonNode node) {
        if (node == null) {
            throw new JsonFormatException("要格式化的 JSON 节点不能为空");
        }
        try {
            return PRETTY_WRITER.writeValueAsString(node);
        } catch (JacksonException e) {
            throw new JsonFormatException("JSON 格式化失败: " + e.getOriginalMessage(), e);
        }
    }

    /**
     * 将节点输出为紧凑单行 JSON，不转义中文。
     */
    public static String compact(JsonNode node) {
        if (node == null) {
            throw new JsonFormatException("要压缩的 JSON 节点不能为空");
        }
        try {
            return MAPPER.writeValueAsString(node);
        } catch (JacksonException e) {
            throw new JsonFormatException("JSON 序列化失败: " + e.getOriginalMessage(), e);
        }
    }

    /**
     * 解析后输出为紧凑单行 JSON。非法 JSON 抛出 {@link JsonFormatException}。
     */
    public static String compact(String json) {
        return compact(parse(json));
    }

    /**
     * 判断文本是否为合法 JSON。空或空白文本返回 false。
     */
    public static boolean isValidJson(String json) {
        if (json == null || json.isBlank()) {
            return false;
        }
        try {
            parse(json);
            return true;
        } catch (JsonFormatException e) {
            return false;
        }
    }
}
